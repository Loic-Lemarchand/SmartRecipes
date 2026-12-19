// functions/verify-purchase/google.ts
// Appels à l'API Google Play Developer avec le compte de service du propriétaire (secret
// PLAY_SERVICE_ACCOUNT_JSON, saisi par lui ; offre-payante.md §4). Jeton OAuth obtenu par un JWT
// signé RS256 (WebCrypto), sans dépendance.

const SCOPE = "https://www.googleapis.com/auth/androidpublisher";
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications";

export interface ServiceAccount {
  client_email: string;
  private_key: string;
  token_uri?: string;
}

export type FetchLike = (input: string, init?: RequestInit) => Promise<Response>;

export class GoogleApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message);
  }
}

function base64url(bytes: Uint8Array | string): string {
  const raw = typeof bytes === "string" ? new TextEncoder().encode(bytes) : bytes;
  let bin = "";
  for (const b of raw) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function pemToDer(pem: string): Uint8Array<ArrayBuffer> {
  const body = pem.replace(/-----(BEGIN|END) PRIVATE KEY-----/g, "").replace(/\s+/g, "");
  const bin = atob(body);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

/** JWT d'assertion signé (RFC 7523) pour l'échange contre un jeton d'accès. */
export async function signedAssertion(sa: ServiceAccount, nowSeconds: number): Promise<string> {
  const header = base64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = base64url(JSON.stringify({
    iss: sa.client_email,
    scope: SCOPE,
    aud: sa.token_uri ?? TOKEN_URL,
    iat: nowSeconds,
    exp: nowSeconds + 3600,
  }));
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToDer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${header}.${claims}`));
  return `${header}.${claims}.${base64url(new Uint8Array(signature))}`;
}

export async function accessToken(sa: ServiceAccount, fetcher: FetchLike = fetch): Promise<string> {
  const assertion = await signedAssertion(sa, Math.floor(Date.now() / 1000));
  const res = await fetcher(sa.token_uri ?? TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion }).toString(),
  });
  if (!res.ok) throw new GoogleApiError(res.status, "token");
  const json = await res.json() as { access_token?: string };
  if (!json.access_token) throw new GoogleApiError(502, "token");
  return json.access_token;
}

/** Client minimal : lecture d'un abonnement et accusé de réception. */
export interface PlayApi {
  getSubscription(token: string): Promise<unknown>;
  acknowledge(productId: string, token: string): Promise<void>;
}

export function playApi(packageName: string, bearer: () => Promise<string>, fetcher: FetchLike = fetch): PlayApi {
  const base = `${API}/${encodeURIComponent(packageName)}/purchases`;
  return {
    async getSubscription(token) {
      const res = await fetcher(`${base}/subscriptionsv2/tokens/${encodeURIComponent(token)}`, {
        headers: { Authorization: `Bearer ${await bearer()}` },
      });
      if (!res.ok) throw new GoogleApiError(res.status, "subscriptionsv2.get");
      return await res.json();
    },
    async acknowledge(productId, token) {
      const url = `${base}/subscriptions/${encodeURIComponent(productId)}/tokens/${encodeURIComponent(token)}:acknowledge`;
      const res = await fetcher(url, {
        method: "POST",
        headers: { Authorization: `Bearer ${await bearer()}`, "Content-Type": "application/json" },
        body: "{}",
      });
      if (!res.ok) throw new GoogleApiError(res.status, "acknowledge");
    },
  };
}
