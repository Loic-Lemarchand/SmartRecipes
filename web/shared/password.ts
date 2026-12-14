// Règles du nouveau mot de passe, communes au site (`/app/reset`) et à l'application
// (`CredentialValidator` : 8 à 72 caractères, limite de bcrypt).

export const MIN_PASSWORD = 8;
export const MAX_PASSWORD = 72;

export type PasswordProblem = "short" | "long" | "mismatch";

/** Premier problème du formulaire, ou null s'il peut être envoyé. */
export function passwordProblem(password: string, confirm: string): PasswordProblem | null {
  if (password.length < MIN_PASSWORD) return "short";
  if (password.length > MAX_PASSWORD) return "long";
  if (password !== confirm) return "mismatch";
  return null;
}

/**
 * Erreur renvoyée par Supabase dans l'adresse du lien (`#error=…&error_code=otp_expired`) :
 * « expired » pour un lien trop ancien ou déjà utilisé, « invalid » pour le reste.
 */
export function recoveryLinkError(hash: string, search = ""): "expired" | "invalid" | null {
  const params = new URLSearchParams(hash.replace(/^#/, ""));
  const query = new URLSearchParams(search.replace(/^\?/, ""));
  const code = params.get("error_code") ?? query.get("error_code");
  const error = params.get("error") ?? query.get("error");
  if (!code && !error) return null;
  return code === "otp_expired" ? "expired" : "invalid";
}

/**
 * État du lien de validation d'un nouveau compte : erreur de Supabase (lien expiré ou déjà servi),
 * session reçue (adresse confirmée) ou page ouverte sans lien.
 */
export function confirmationLinkState(hash: string, search = ""): "confirmed" | "expired" | "invalid" {
  const error = recoveryLinkError(hash, search);
  if (error) return error;
  const params = new URLSearchParams(hash.replace(/^#/, ""));
  return params.get("access_token") ? "confirmed" : "invalid";
}
