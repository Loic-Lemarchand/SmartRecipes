// Client Supabase commun aux deux sites. Clé « anon » seulement : la sécurité est dans la base (RLS,
// fonctions security definer) et dans les Edge Functions (site-web.md §1).
import { createClient, type SupabaseClient } from "@supabase/supabase-js";

const url = import.meta.env.VITE_SUPABASE_URL as string | undefined;
const anonKey = import.meta.env.VITE_SUPABASE_ANON_KEY as string | undefined;

/** Vrai quand le site a été compilé sans ses variables (aperçu local sans .env.local). */
export const supabaseMissing = !url || !anonKey;

/**
 * Crée le client ; `storageKey` sépare les sessions du site et de l'administration. `flowType`
 * « implicit » seulement pour les liens envoyés par e-mail depuis le téléphone ou le serveur
 * (nouveau mot de passe) : le code PKCE n'y est pas utilisable, son secret reste ailleurs.
 */
export function makeClient(storageKey: string, flowType: "pkce" | "implicit" = "pkce"): SupabaseClient {
  if (!url || !anonKey) {
    throw new Error("VITE_SUPABASE_URL et VITE_SUPABASE_ANON_KEY manquent (web/.env.local ou Cloudflare).");
  }
  return createClient(url, anonKey, {
    auth: { storageKey, persistSession: true, autoRefreshToken: true, detectSessionInUrl: true, flowType },
  });
}

/** Adresse publique du site, pour les liens d'invitation et de partage. */
export const siteUrl = ((import.meta.env.VITE_SITE_URL as string | undefined) ?? window.location.origin).replace(/\/$/, "");
