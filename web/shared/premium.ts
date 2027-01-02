// Offre payante « Faitout Premium » sur le site (offre-payante.md) : le site montre l'état de
// l'abonnement, l'achat et la gestion restent dans l'application Android (Google Play).
// Mêmes règles que PremiumRepository / PremiumScreen de l'application.

/**
 * Même valeur que `FeatureFlags.PREMIUM_BILLING` de l'application : tant que l'offre n'est pas
 * vendue, le site ne parle d'abonnement qu'à un compte qui en a déjà un.
 */
export const PREMIUM_BILLING = false;

/** Produit Google Play et paquet de l'application (PremiumPlans.PRODUCT_ID, applicationId). */
export const PREMIUM_PRODUCT_ID = "faitout_premium";
export const APP_PACKAGE = "io.github.loic_lemarchand.faitout";

/** Page Google Play « Abonnements » de l'offre (même adresse que le bouton « Gérer » de l'application). */
export const PLAY_MANAGE_URL =
  `https://play.google.com/store/account/subscriptions?sku=${PREMIUM_PRODUCT_ID}&package=${APP_PACKAGE}`;

/** Page de l'application sur Google Play, pour s'abonner depuis le téléphone. */
export const PLAY_APP_URL = `https://play.google.com/store/apps/details?id=${APP_PACKAGE}`;

/** Droit du compte connecté, tel que le serveur le voit (`my_premium`). */
export interface PremiumStatus {
  premium: boolean;
  /** État Google de l'abonnement le plus récent ; `null` sans abonnement (ou administrateur). */
  state: string | null;
  expiresAt: Date | null;
  autoRenewing: boolean;
}

export const NO_PREMIUM: PremiumStatus = { premium: false, state: null, expiresAt: null, autoRenewing: false };

/** Lit la réponse de `my_premium()` (une ligne, ou aucune). */
export function parseMyPremium(data: unknown): PremiumStatus {
  const row = Array.isArray(data) ? data[0] : data;
  if (!row || typeof row !== "object") return NO_PREMIUM;
  const r = row as Record<string, unknown>;
  const expires = typeof r.expires_at === "string" ? new Date(r.expires_at) : null;
  return {
    premium: r.premium === true,
    state: typeof r.state === "string" ? r.state : null,
    expiresAt: expires && !Number.isNaN(expires.getTime()) ? expires : null,
    autoRenewing: r.auto_renewing === true,
  };
}

/** Ce que la ligne « Faitout Premium » du compte affiche. */
export type PremiumView =
  /** Rien : offre pas encore vendue et aucun abonnement connu. */
  | { kind: "hidden" }
  /** Abonné : renouvellement ou fin d'accès ; `manage` si un abonnement Google existe (pas un administrateur). */
  | { kind: "active"; renews: boolean; date: Date | null; manage: boolean }
  /** Paiement en attente chez Google. */
  | { kind: "pending" }
  /** Abonnement suspendu (paiement en échec après la période de grâce, ou pause) : à régler dans Google Play. */
  | { kind: "onHold" }
  /** Pas (ou plus) abonné : l'offre se prend dans l'application. */
  | { kind: "offer"; ended: boolean };

export function premiumView(status: PremiumStatus, billing: boolean = PREMIUM_BILLING): PremiumView {
  if (status.premium) {
    return { kind: "active", renews: status.autoRenewing, date: status.expiresAt, manage: status.state !== null };
  }
  if (status.state === "pending") return { kind: "pending" };
  if (status.state === "on_hold" || status.state === "paused") return { kind: "onHold" };
  if (!billing && status.state === null) return { kind: "hidden" };
  return { kind: "offer", ended: status.state !== null };
}

/** Code d'erreur de `recipe-ai` quand l'IA avancée est réservée aux abonnés (`hint: advanced_ai_premium`). */
export const PREMIUM_REQUIRED = "PREMIUM_REQUIRED";

export function functionErrorCode(error: string | undefined, hint: string | undefined, status: number): string {
  if (error === "ACCOUNT_REQUIRED" && hint === "advanced_ai_premium") return PREMIUM_REQUIRED;
  return error ?? `HTTP_${status}`;
}
