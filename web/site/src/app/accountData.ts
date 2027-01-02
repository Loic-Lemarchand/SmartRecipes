// Compte (W17) : pseudo public, appareils connectés (montres), mot de passe et liaison Google, avec les
// mêmes fonctions du serveur et d'Auth que l'application (community_set_pseudo, device_sessions,
// revoke_device_session, updateUser, linkIdentity).
import { AuthApiError, type SupabaseClient } from "@supabase/supabase-js";
import { passwordProblem } from "@shared/password.ts";
import { type PasswordError, passwordSaveError, pseudoError, type PseudoError } from "@shared/account.ts";
import { parseMyPremium, type PremiumStatus } from "@shared/premium.ts";

/**
 * Abonnement Faitout Premium du compte (`my_premium`, offre-payante.md). `null` si le serveur ne
 * répond pas (fonction pas encore en production, réseau) : la ligne reste alors cachée.
 */
export async function myPremium(db: SupabaseClient): Promise<PremiumStatus | null> {
  try {
    const { data, error } = await db.rpc("my_premium");
    return error ? null : parseMyPremium(data);
  } catch {
    return null;
  }
}

export async function myPseudo(db: SupabaseClient, me: string): Promise<string> {
  const { data, error } = await db.from("profiles").select("pseudo").eq("id", me).maybeSingle();
  if (error) throw error;
  return (data?.pseudo as string | null) ?? "";
}

/** @return le pseudo enregistré, ou l'erreur à afficher. */
export async function savePseudo(db: SupabaseClient, value: string): Promise<{ pseudo: string } | { error: PseudoError }> {
  try {
    const { data, error } = await db.rpc("community_set_pseudo", { p_pseudo: value.trim() });
    if (error) return { error: pseudoError(`${error.message} ${error.details ?? ""}`) };
    return { pseudo: String(data ?? value.trim()) };
  } catch {
    return { error: "UNKNOWN" };
  }
}

export interface DeviceSession {
  id: string;
  device_name: string;
  last_seen_at: string | null;
}

/** Montres connectées à ce compte, la plus récemment vue d'abord. */
export async function deviceSessions(db: SupabaseClient): Promise<DeviceSession[]> {
  const { data, error } = await db.from("device_sessions").select("id,device_name,last_seen_at")
    .is("revoked_at", null).is("deleted_at", null).order("last_seen_at", { ascending: false, nullsFirst: false });
  if (error) throw error;
  return (data ?? []) as DeviceSession[];
}

/** Déconnecte une montre (sa session Auth est supprimée par le serveur). La montre le verra à son prochain appel. */
export async function revokeDevice(db: SupabaseClient, id: string): Promise<boolean> {
  try {
    const { error } = await db.rpc("revoke_device_session", { p_device_session_id: id });
    return !error;
  } catch {
    return false;
  }
}

/** Ajoute ou change le mot de passe ; `has_password` le retient pour un compte créé avec Google. */
export async function setPassword(db: SupabaseClient, password: string, confirm: string): Promise<PasswordError | null> {
  const problem = passwordProblem(password, confirm);
  if (problem === "short") return "TOO_SHORT";
  if (problem === "long") return "TOO_LONG";
  if (problem === "mismatch") return "MISMATCH";
  try {
    const { error } = await db.auth.updateUser({ password, data: { has_password: true } });
    if (!error) return null;
    return passwordSaveError(error instanceof AuthApiError ? error.code : undefined);
  } catch {
    return "FAILED";
  }
}

/**
 * Lier un compte Google (« manual linking » d'Auth) : la page part chez Google et revient sur
 * `/app/account`, avec l'erreur dans l'adresse en cas de refus.
 */
export async function linkGoogle(db: SupabaseClient): Promise<boolean> {
  try {
    const { error } = await db.auth.linkIdentity({
      provider: "google",
      options: { redirectTo: `${window.location.origin}/app/account?linked=google` },
    });
    return !error;
  } catch {
    return false;
  }
}
