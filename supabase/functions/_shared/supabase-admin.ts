// functions/_shared/supabase-admin.ts
// Client admin (service_role) pour les appels serveur et la vérification de JWT (design §6.1).
// SUPABASE_SERVICE_ROLE_KEY est injectée automatiquement par Supabase dans les fonctions.

import { createClient, type SupabaseClient } from "@supabase/supabase-js";

export function supabaseAdmin(): SupabaseClient {
  const url = Deno.env.get("SUPABASE_URL")!;
  const serviceRole = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
  return createClient(url, serviceRole, {
    auth: { autoRefreshToken: false, persistSession: false },
  });
}
