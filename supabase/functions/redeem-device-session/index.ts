// functions/redeem-device-session/index.ts
// Appelée par la MONTRE avec la clé anon (verify_jwt=false, design §6.4, D-2). Vérifie le code via
// notre table (60 s, usage unique) puis crée un token_hash magiclink consommé aussitôt par la montre.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { logWarn } from "../_shared/log.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { sha256Hex } from "../create-device-session/index.ts";

export interface RedeemResult {
  tokenHash: string;
  type: string;
}

/** Coeur testable : redeem atomique du code, génération d'un magiclink (token_hash). */
export async function handleRedeem(
  admin: SupabaseClient,
  code: string,
  nodeId: string,
): Promise<RedeemResult> {
  if (code.length !== 43 || nodeId.length === 0 || nodeId.length > 64) {
    throw new AppError("INVALID_INPUT");
  }
  const codeHash = await sha256Hex(code);

  // 1) redeem atomique : renvoie user_id ou null (inconnu/expiré/déjà utilisé/mauvaise montre).
  const { data: userId, error: redeemError } = await admin.rpc("redeem_device_link_code", {
    p_code_hash: codeHash,
    p_node_id: nodeId,
  });
  if (redeemError) throw new AppError("AUTH_UNAVAILABLE", { retryAfterS: 30 });
  if (!userId) throw new AppError("CODE_INVALID");

  // 2) e-mail de l'utilisateur.
  const { data: userData, error: userError } = await admin.auth.admin.getUserById(userId as string);
  if (userError || !userData?.user?.email) throw new AppError("CODE_INVALID");

  // 3) generateLink magiclink → hashed_token (aucun e-mail envoyé).
  const { data: linkData, error: linkError } = await admin.auth.admin.generateLink({
    type: "magiclink",
    email: userData.user.email,
  });
  const tokenHash = (linkData as { properties?: { hashed_token?: string } })?.properties?.hashed_token;
  if (linkError || !tokenHash) throw new AppError("AUTH_UNAVAILABLE", { retryAfterS: 30 });

  return { tokenHash, type: "email" };
}

if (import.meta.main) {
  Deno.serve(async (req: Request) => {
    try {
      const body = await req.json().catch(() => ({}));
      const code = typeof body?.code === "string" ? body.code : "";
      const nodeId = typeof body?.node_id === "string" ? body.node_id : "";

      const admin = supabaseAdmin();
      const result = await handleRedeem(admin, code, nodeId);
      // token_hash renvoyé à la montre mais JAMAIS journalisé.
      return jsonResponse({ token_hash: result.tokenHash, type: result.type });
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "redeem-device-session", event: "redeem_error", code: e.code });
        return errorResponse(e.code, e.extras);
      }
      logWarn({ fn: "redeem-device-session", event: "redeem_error", code: "UNEXPECTED" });
      return errorResponse("AUTH_UNAVAILABLE", { retryAfterS: 30 });
    }
  });
}
