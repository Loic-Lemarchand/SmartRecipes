// functions/_shared/access.ts
// IA avancée : qui y a droit, vérifié côté serveur (recipe-ai, suggest).

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError } from "./errors.ts";

/**
 * Accès selon AI_ADVANCED_ACCESS : « accounts » (défaut, comptes connectés, jamais les invités),
 * « admins », « premium » (`has_premium`, administrateurs compris), « everyone ».
 */
export async function requireAdvancedAi(
  who: { admin: SupabaseClient; userId: string; guest?: boolean },
  policy = Deno.env.get("AI_ADVANCED_ACCESS") ?? "accounts",
): Promise<void> {
  if (policy === "everyone") return;
  if (who.guest) throw new AppError("ACCOUNT_REQUIRED", { hint: "advanced_ai" });
  if (policy === "premium") {
    const { data, error } = await who.admin.rpc("has_premium", { p_user: who.userId });
    // Erreur de lecture : refus (l'accès n'est jamais donné par défaut).
    if (error || data !== true) throw new AppError("ACCOUNT_REQUIRED", { hint: "advanced_ai_premium" });
    return;
  }
  if (policy !== "admins") return;
  const { data, error } = await who.admin.from("profiles").select("role").eq("id", who.userId).maybeSingle();
  // Erreur de lecture : refus (l'accès n'est jamais donné par défaut).
  if (error || data?.role !== "admin") throw new AppError("ACCOUNT_REQUIRED", { hint: "advanced_ai_admins" });
}
