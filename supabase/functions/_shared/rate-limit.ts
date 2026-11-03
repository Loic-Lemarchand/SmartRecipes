// functions/_shared/rate-limit.ts
// Limitation de fréquence par utilisateur, calculée sur device_link_codes (design §6.3, H3) :
// au plus 3 codes / 60 s glissantes et 10 / 1 h. Aucune table supplémentaire.

import type { SupabaseClient } from "@supabase/supabase-js";

export interface RateLimitResult {
  allowed: boolean;
  retryAfterS?: number;
}

export async function checkDeviceCodeRate(
  admin: SupabaseClient,
  userId: string,
): Promise<RateLimitResult> {
  const now = Date.now();
  const oneMinAgo = new Date(now - 60_000).toISOString();
  const oneHourAgo = new Date(now - 3_600_000).toISOString();

  const { count: lastMinute } = await admin
    .from("device_link_codes")
    .select("id", { count: "exact", head: true })
    .eq("user_id", userId)
    .gte("created_at", oneMinAgo);

  if ((lastMinute ?? 0) >= 3) return { allowed: false, retryAfterS: 60 };

  const { count: lastHour } = await admin
    .from("device_link_codes")
    .select("id", { count: "exact", head: true })
    .eq("user_id", userId)
    .gte("created_at", oneHourAgo);

  if ((lastHour ?? 0) >= 10) return { allowed: false, retryAfterS: 3600 };

  return { allowed: true };
}
