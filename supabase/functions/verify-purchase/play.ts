// functions/verify-purchase/play.ts
// Logique pure de la vérification d'un abonnement Google Play (offre-payante.md §3) : lecture de la
// réponse `purchases.subscriptionsv2.get`, traduction en ligne de `play_purchases`, contrôles.

/** Extrait utile de SubscriptionPurchaseV2 (API Google Play Developer v3). */
export interface SubscriptionPurchaseV2 {
  subscriptionState?: string;
  acknowledgementState?: string;
  linkedPurchaseToken?: string;
  testPurchase?: Record<string, never>;
  externalAccountIdentifiers?: { obfuscatedExternalAccountId?: string };
  lineItems?: Array<{
    productId?: string;
    expiryTime?: string;
    autoRenewingPlan?: { autoRenewEnabled?: boolean };
    prepaidPlan?: Record<string, unknown>;
  }>;
}

export type PurchaseState =
  | "active"
  | "grace"
  | "on_hold"
  | "paused"
  | "canceled"
  | "expired"
  | "pending"
  | "revoked";

/** Ligne écrite dans `play_purchases` (sans user_id ni horodatages). */
export interface PurchaseRow {
  product_id: string;
  state: PurchaseState;
  expires_at: string | null;
  auto_renewing: boolean;
  acknowledged: boolean;
  test_purchase: boolean;
  linked_purchase_token: string | null;
}

const STATES: Record<string, PurchaseState> = {
  SUBSCRIPTION_STATE_ACTIVE: "active",
  SUBSCRIPTION_STATE_IN_GRACE_PERIOD: "grace",
  SUBSCRIPTION_STATE_ON_HOLD: "on_hold",
  SUBSCRIPTION_STATE_PAUSED: "paused",
  SUBSCRIPTION_STATE_CANCELED: "canceled",
  SUBSCRIPTION_STATE_EXPIRED: "expired",
  SUBSCRIPTION_STATE_PENDING: "pending",
  SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED: "expired",
};

/** État Google → état stocké. Inconnu : « pending » (aucun droit tant qu'on ne sait pas). */
export function stateOf(googleState: string | undefined): PurchaseState {
  return (googleState && STATES[googleState]) || "pending";
}

/** Identifiant de compte envoyé à Google à l'achat : SHA-256 hexadécimal de l'id Supabase (64 car.). */
export async function obfuscatedAccountId(userId: string): Promise<string> {
  const bytes = new TextEncoder().encode(userId);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export type CheckFailure = "unknown_product" | "other_account";

/**
 * Traduit la réponse de Google. Refuse un produit hors de [allowedProducts] et un achat rattaché à un
 * autre compte Faitout (identifiant obfusqué différent de [expectedAccount]). Un achat sans identifiant
 * (ancien, ou fait hors de l'application) est accepté : le jeton reste lié au premier compte qui
 * le présente (contrôle fait en base par l'appelant).
 */
export function toRow(
  purchase: SubscriptionPurchaseV2,
  allowedProducts: ReadonlySet<string>,
  expectedAccount: string,
): PurchaseRow | CheckFailure {
  const items = purchase.lineItems ?? [];
  const item = items.find((i) => i.productId && allowedProducts.has(i.productId));
  if (!item?.productId) return "unknown_product";
  const account = purchase.externalAccountIdentifiers?.obfuscatedExternalAccountId;
  if (account && account !== expectedAccount) return "other_account";
  // Plusieurs lignes possibles : la plus lointaine échéance fait foi.
  const expiry = items
    .map((i) => i.expiryTime)
    .filter((t): t is string => typeof t === "string" && !Number.isNaN(Date.parse(t)))
    .sort((a, b) => Date.parse(b) - Date.parse(a))[0] ?? null;
  return {
    product_id: item.productId,
    state: stateOf(purchase.subscriptionState),
    expires_at: expiry ? new Date(expiry).toISOString() : null,
    auto_renewing: item.autoRenewingPlan?.autoRenewEnabled === true,
    acknowledged: purchase.acknowledgementState === "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
    test_purchase: purchase.testPurchase !== undefined,
    linked_purchase_token: purchase.linkedPurchaseToken ?? null,
  };
}

/** Le droit est-il ouvert pour cette ligne, à l'instant [now] ? (miroir de `public.has_premium`). */
export function grantsPremium(row: Pick<PurchaseRow, "state" | "expires_at">, now = Date.now()): boolean {
  if (row.state !== "active" && row.state !== "grace" && row.state !== "canceled") return false;
  return row.expires_at !== null && Date.parse(row.expires_at) > now;
}

/**
 * À accuser réception ? Google rembourse un achat non confirmé sous 3 jours. On ne confirme qu'un
 * achat payé (actif ou en grâce), jamais un achat en attente de paiement.
 */
export function needsAcknowledge(row: PurchaseRow): boolean {
  return !row.acknowledged && (row.state === "active" || row.state === "grace");
}

/** Produits vendus : secret PLAY_PRODUCT_IDS (liste séparée par des virgules), défaut « faitout_premium ». */
export function allowedProducts(raw: string | undefined): Set<string> {
  const ids = (raw ?? "").split(",").map((s) => s.trim()).filter(Boolean);
  return new Set(ids.length ? ids : ["faitout_premium"]);
}
