// functions/verify-purchase/index.ts
// Vérifie un abonnement « Faitout Premium » auprès de Google Play et ouvre le droit (offre-payante.md §3).
// Entrée : { "productId": string, "purchaseToken": string } avec le jeton Supabase de l'utilisateur.
// Sortie : { "premium": bool, "state": string, "expiresAt": string|null }.
//
// L'application appelle cette fonction après chaque achat, et au démarrage pour chaque achat que
// Google Play lui rend (renouvellement, restauration sur un nouveau téléphone). Jamais de droit sans
// relecture de l'achat chez Google ; un jeton reste au premier compte qui l'a présenté.

import { z } from "zod";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { logWarn } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { accessToken, GoogleApiError, type PlayApi, playApi, type ServiceAccount } from "./google.ts";
import {
  allowedProducts,
  needsAcknowledge,
  obfuscatedAccountId,
  type PurchaseRow,
  type SubscriptionPurchaseV2,
  toRow,
} from "./play.ts";

const DEFAULT_PACKAGE = "io.github.loic_lemarchand.faitout";

const InputSchema = z.object({
  productId: z.string().min(1).max(100),
  purchaseToken: z.string().min(10).max(4096),
});

/** Accès à `play_purchases` (service_role), abstrait pour les tests. */
export interface PurchaseStore {
  ownerOf(token: string): Promise<string | null>;
  save(token: string, userId: string, row: PurchaseRow): Promise<void>;
  /** Ancien abonnement remplacé (changement de formule, réabonnement) : plus de droit par lui. */
  markReplaced(token: string, userId: string): Promise<void>;
  hasPremium(userId: string): Promise<boolean>;
}

export interface VerifyDeps {
  play: PlayApi;
  store: PurchaseStore;
  products: ReadonlySet<string>;
}

export interface VerifyResult {
  premium: boolean;
  state: string;
  expiresAt: string | null;
}

export async function handleVerify(body: unknown, userId: string, deps: VerifyDeps): Promise<VerifyResult> {
  const parsed = InputSchema.safeParse(body);
  if (!parsed.success) throw new AppError("INVALID_INPUT");
  const { productId, purchaseToken } = parsed.data;
  if (!deps.products.has(productId)) throw new AppError("PURCHASE_INVALID", { hint: "unknown_product" });

  // Jeton déjà rattaché à un autre compte : refus, avant même d'appeler Google.
  const owner = await deps.store.ownerOf(purchaseToken);
  if (owner && owner !== userId) throw new AppError("FORBIDDEN", { hint: "other_account" });

  let purchase: SubscriptionPurchaseV2;
  try {
    purchase = await deps.play.getSubscription(purchaseToken) as SubscriptionPurchaseV2;
  } catch (e) {
    // 400/404/410 : jeton inconnu de Google (faux, ou d'une autre application).
    if (e instanceof GoogleApiError && [400, 404, 410].includes(e.status)) {
      throw new AppError("PURCHASE_INVALID", { hint: "unknown_token" });
    }
    throw new AppError("STORE_UNAVAILABLE");
  }

  const row = toRow(purchase, deps.products, await obfuscatedAccountId(userId));
  if (row === "unknown_product") throw new AppError("PURCHASE_INVALID", { hint: "unknown_product" });
  if (row === "other_account") throw new AppError("FORBIDDEN", { hint: "other_account" });

  if (needsAcknowledge(row)) {
    try {
      await deps.play.acknowledge(row.product_id, purchaseToken);
      row.acknowledged = true;
    } catch {
      // Pas bloquant : l'application réessaiera au prochain démarrage (Google laisse 3 jours).
      logWarn({ fn: "verify-purchase", event: "ack_failed" });
    }
  }

  await deps.store.save(purchaseToken, userId, row);
  if (row.linked_purchase_token && row.linked_purchase_token !== purchaseToken) {
    await deps.store.markReplaced(row.linked_purchase_token, userId);
  }
  const premium = await deps.store.hasPremium(userId);
  return { premium, state: row.state, expiresAt: row.expires_at };
}

function storeFor(admin: ReturnType<typeof supabaseAdmin>): PurchaseStore {
  return {
    async ownerOf(token) {
      const { data, error } = await admin.from("play_purchases").select("user_id")
        .eq("purchase_token", token).maybeSingle();
      if (error) throw error;
      return (data as { user_id: string } | null)?.user_id ?? null;
    },
    async save(token, userId, row) {
      const { error } = await admin.from("play_purchases").upsert({
        purchase_token: token,
        user_id: userId,
        ...row,
        verified_at: new Date().toISOString(),
      });
      if (error) throw error;
    },
    async markReplaced(token, userId) {
      const { error } = await admin.from("play_purchases").update({ state: "replaced" })
        .eq("purchase_token", token).eq("user_id", userId);
      if (error) throw error;
    },
    async hasPremium(userId) {
      const { data, error } = await admin.rpc("has_premium", { p_user: userId });
      if (error) throw error;
      return data === true;
    },
  };
}

function serviceAccount(): ServiceAccount {
  const raw = Deno.env.get("PLAY_SERVICE_ACCOUNT_JSON");
  if (!raw) throw new AppError("STORE_UNAVAILABLE", { hint: "not_configured" });
  return JSON.parse(raw) as ServiceAccount;
}

if (import.meta.main) {
  Deno.serve(async (req: Request) => {
    if (req.method !== "POST") return errorResponse("INVALID_INPUT");
    try {
      const user = await requireUser(req);
      if (user.anonymous) throw new AppError("ACCOUNT_REQUIRED");
      const body = await req.json().catch(() => null);
      const sa = serviceAccount();
      let cached: string | null = null;
      const bearer = async () => cached ??= await accessToken(sa);
      const result = await handleVerify(body, user.id, {
        play: playApi(Deno.env.get("PLAY_PACKAGE_NAME") ?? DEFAULT_PACKAGE, bearer),
        store: storeFor(supabaseAdmin()),
        products: allowedProducts(Deno.env.get("PLAY_PRODUCT_IDS")),
      });
      return jsonResponse(result);
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "verify-purchase", event: "verify_error", code: e.code });
        return errorResponse(e.code, e.extras);
      }
      logWarn({ fn: "verify-purchase", event: "verify_error", code: "UNEXPECTED" });
      return errorResponse("STORE_UNAVAILABLE");
    }
  });
}
