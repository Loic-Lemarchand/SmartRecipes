// functions/parse-recipe/quota.ts
// Enveloppe des RPC de quota IA (design §6.2, §4.6) et liste des domaines réseaux sociaux.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError } from "../_shared/errors.ts";

const SOCIAL_DOMAINS = [
  "instagram.com", "tiktok.com", "facebook.com", "fb.watch", "pinterest.",
  "pin.it", "youtube.com", "youtu.be", "x.com", "twitter.com", "threads.net",
];

export function isSocialDomain(host: string): boolean {
  const h = host.replace(/^www\./, "");
  return SOCIAL_DOMAINS.some((d) => (d.endsWith(".") ? h.includes(d) : h === d || h.endsWith(`.${d}`)));
}

export interface QuotaState {
  used: number;
  limit: number;
}

/**
 * Réserve un appel IA ; lève AppError(QUOTA_EXCEEDED) si refusé. Invité (sans compte, 2026-11-07) :
 * quota réduit (AI_DAILY_LIMIT_PER_GUEST, 5 par défaut) ; créer un compte le relève.
 */
export async function consumeQuota(admin: SupabaseClient, userId: string, guest = false): Promise<QuotaState> {
  const userLimit = guest
    ? Number(Deno.env.get("AI_DAILY_LIMIT_PER_GUEST") ?? "5")
    : Number(Deno.env.get("AI_DAILY_LIMIT_PER_USER") ?? "20");
  const globalLimit = Number(Deno.env.get("AI_DAILY_LIMIT_GLOBAL") ?? "200");
  const { data, error } = await admin.rpc("consume_ai_quota", {
    p_user: userId,
    p_user_limit: userLimit,
    p_global_limit: globalLimit,
  });
  if (error) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60 });
  const row = Array.isArray(data) ? data[0] : data;
  if (!row?.allowed) {
    throw new AppError("QUOTA_EXCEEDED", { retryAfterS: secondsUntilMidnightUtc() });
  }
  return { used: row.used, limit: userLimit };
}

/** Rembourse un import dont l'appel IA a échoué (best-effort). */
export async function refundQuota(admin: SupabaseClient, userId: string): Promise<void> {
  // Le builder PostgREST est un thenable, pas une Promise : pas de `.catch()`.
  try {
    await admin.rpc("refund_ai_quota", { p_user: userId });
  } catch {
    // best-effort : un échec du remboursement ne change pas la réponse au client.
  }
}

function secondsUntilMidnightUtc(): number {
  const now = new Date();
  const midnight = Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate() + 1, 0, 0, 0);
  return Math.max(1, Math.floor((midnight - now.getTime()) / 1000));
}
