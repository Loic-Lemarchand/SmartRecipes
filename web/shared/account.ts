// Règles du compte reprises de l'application (W17) : moyens de connexion (SignInMethods,
// GoogleLinkError), pseudo public (community_set_pseudo, PseudoDialog), « Mes prix par rapport à la
// moyenne » (PriceAdjust). Mêmes cas de test que SignInMethodsTest et GoogleLinkTest.

/** Ce que le site lit d'un utilisateur d'Auth (sous-ensemble de `User` de supabase-js). */
export interface AuthUserLike {
  identities?: { provider: string; identity_data?: Record<string, unknown> | null }[] | null;
  user_metadata?: Record<string, unknown> | null;
}

/**
 * Le compte peut se connecter par mot de passe : identité « email », ou `has_password` dans les
 * métadonnées (un compte créé avec Google n'a pas d'identité « email » même avec un mot de passe).
 */
export function hasPassword(user: AuthUserLike): boolean {
  return (user.identities ?? []).some((i) => i.provider === "email") || user.user_metadata?.has_password === true;
}

/** Adresse du compte Google lié, `""` si lié sans adresse connue, null si aucun. */
export function linkedGoogleEmail(user: AuthUserLike): string | null {
  const google = (user.identities ?? []).find((i) => i.provider === "google");
  if (!google) return null;
  const email = google.identity_data?.email;
  return typeof email === "string" ? email : "";
}

export type GoogleLinkError = "ALREADY_USED" | "UNAVAILABLE" | "FAILED";

/** Code d'erreur d'Auth (`error_code`) → message, comme GoogleLinkError.of. */
export function googleLinkError(code: string | null | undefined): GoogleLinkError {
  if (code === "identity_already_exists" || code === "email_exists") return "ALREADY_USED";
  if (code === "manual_linking_disabled") return "UNAVAILABLE";
  return "FAILED";
}

/**
 * Retour d'Auth après « Lier un compte Google » : l'erreur arrive dans l'adresse
 * (`?error=…&error_code=…` ou `#error=…`). Null si l'adresse n'en porte pas.
 */
export function googleLinkReturn(search: string, hash: string): GoogleLinkError | null {
  const query = new URLSearchParams(search.replace(/^\?/, ""));
  const fragment = new URLSearchParams(hash.replace(/^#/, ""));
  const error = query.get("error") ?? fragment.get("error");
  const code = query.get("error_code") ?? fragment.get("error_code");
  if (!error && !code) return null;
  return googleLinkError(code);
}

export type PasswordError = "TOO_SHORT" | "TOO_LONG" | "MISMATCH" | "WEAK" | "REAUTH" | "FAILED";

/** Refus d'Auth à l'enregistrement d'un mot de passe (SignInMethods.setPassword). */
export function passwordSaveError(code: string | null | undefined): PasswordError {
  if (code === "weak_password") return "WEAK";
  if (code === "reauthentication_needed" || code === "reauthentication_not_valid") return "REAUTH";
  return "FAILED";
}

// Pseudo public : 3 à 24 caractères (PSEUDO_MIN, PSEUDO_MAX), lettres accentuées comprises,
// chiffres, « _ », « . », « - », au moins une lettre (vérification du serveur).
export const PSEUDO_MIN = 3;
export const PSEUDO_MAX = 24;
const PSEUDO_CHARS = /^[A-Za-z0-9À-ÖØ-öø-ÿ_.-]{3,24}$/;
const PSEUDO_LETTER = /[A-Za-zÀ-ÖØ-öø-ÿ]/;

/** Le bouton s'active dès 3 à 24 caractères, comme l'application ; le serveur dit le reste. */
export function pseudoLengthOk(value: string): boolean {
  const n = value.trim().length;
  return n >= PSEUDO_MIN && n <= PSEUDO_MAX;
}

/** Même règle que le serveur, pour répondre sans aller-retour. */
export function pseudoValid(value: string): boolean {
  const v = value.trim();
  return PSEUDO_CHARS.test(v) && PSEUDO_LETTER.test(v);
}

export type PseudoError = "INVALID" | "RESERVED" | "TAKEN" | "ACCOUNT_REQUIRED" | "UNKNOWN";

/** Message d'erreur Postgres de `community_set_pseudo` → erreur affichée. */
export function pseudoError(message: string): PseudoError {
  if (message.includes("pseudo_invalid")) return "INVALID";
  if (message.includes("pseudo_reserved")) return "RESERVED";
  if (message.includes("pseudo_taken")) return "TAKEN";
  if (message.includes("not_authenticated")) return "ACCOUNT_REQUIRED";
  return "UNKNOWN";
}
