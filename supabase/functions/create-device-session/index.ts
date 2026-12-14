// functions/create-device-session/index.ts
// Appelée par le téléphone (JWT requis). Génère un code opaque à usage unique (60 s), stocke son
// SHA-256, limité en fréquence (design §6.3, H3). Le code n'apparaît dans aucun log.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { logWarn } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { checkDeviceCodeRate } from "../_shared/rate-limit.ts";

const CODE_TTL_SECONDS = 60;

/** base64url de 32 octets aléatoires (43 caractères). */
export function generateCode(random: (n: number) => Uint8Array = randomBytes): string {
  const bytes = random(32);
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function randomBytes(n: number): Uint8Array {
  const b = new Uint8Array(n);
  crypto.getRandomValues(b);
  return b;
}

/** SHA-256 hex d'une chaîne. */
export async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export interface CreateResult {
  code: string;
  expiresIn: number;
}

/** Coeur testable : vérifie la fréquence, génère et stocke le hash, renvoie le code. */
export async function handleCreate(
  admin: SupabaseClient,
  userId: string,
  targetNodeId: string | null,
): Promise<CreateResult> {
  const rate = await checkDeviceCodeRate(admin, userId);
  if (!rate.allowed) throw new AppError("RATE_LIMITED", { retryAfterS: rate.retryAfterS });

  const code = generateCode();
  const codeHash = await sha256Hex(code);
  const expiresAt = new Date(Date.now() + CODE_TTL_SECONDS * 1000).toISOString();

  const { error } = await admin.from("device_link_codes").insert({
    user_id: userId,
    code_hash: codeHash,
    target_node_id: targetNodeId,
    expires_at: expiresAt,
  });
  if (error) throw new AppError("AUTH_UNAVAILABLE", { retryAfterS: 30 });

  return { code, expiresIn: CODE_TTL_SECONDS };
}

if (import.meta.main) {
  Deno.serve(async (req: Request) => {
    try {
      const user = await requireUser(req);
      // La montre (synchronisation entre appareils) exige un compte.
      if (user.anonymous) throw new AppError("ACCOUNT_REQUIRED");
      const body = await req.json().catch(() => ({}));
      const targetNodeId = typeof body?.target_node_id === "string" && body.target_node_id.length <= 64
        ? body.target_node_id
        : null;
      if (body?.target_node_id !== undefined && targetNodeId === null) {
        throw new AppError("INVALID_INPUT");
      }

      const admin = supabaseAdmin();
      const result = await handleCreate(admin, user.id, targetNodeId);
      // Le code est renvoyé au client mais JAMAIS journalisé.
      return jsonResponse({ code: result.code, expires_in: result.expiresIn });
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "create-device-session", event: "create_error", code: e.code });
        return errorResponse(e.code, e.extras);
      }
      logWarn({ fn: "create-device-session", event: "create_error", code: "UNEXPECTED" });
      return errorResponse("AUTH_UNAVAILABLE", { retryAfterS: 30 });
    }
  });
}
