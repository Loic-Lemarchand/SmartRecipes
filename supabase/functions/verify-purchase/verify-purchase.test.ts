// functions/verify-purchase/verify-purchase.test.ts
// Tests deno (`deno test --allow-all`) : traduction des réponses Google, contrôles de compte et de
// produit, accusé de réception, ancien abonnement remplacé, signature du JWT.

import { assert, assertEquals, assertRejects } from "std/assert";
import { AppError } from "../_shared/errors.ts";
import { GoogleApiError, type PlayApi, signedAssertion } from "./google.ts";
import { handleVerify, type PurchaseStore } from "./index.ts";
import {
  allowedProducts,
  grantsPremium,
  needsAcknowledge,
  obfuscatedAccountId,
  type PurchaseRow,
  stateOf,
  type SubscriptionPurchaseV2,
  toRow,
} from "./play.ts";

const PRODUCTS = allowedProducts(undefined);
const USER = "11111111-1111-4111-8111-111111111111";
const OTHER = "22222222-2222-4222-8222-222222222222";
const TOKEN = "jeton-achat-0123456789";
const FUTURE = "2099-01-01T00:00:00Z";

function sub(extra: Partial<SubscriptionPurchaseV2> = {}): SubscriptionPurchaseV2 {
  return {
    subscriptionState: "SUBSCRIPTION_STATE_ACTIVE",
    acknowledgementState: "ACKNOWLEDGEMENT_STATE_PENDING",
    lineItems: [{ productId: "faitout_premium", expiryTime: FUTURE, autoRenewingPlan: { autoRenewEnabled: true } }],
    ...extra,
  };
}

function fakePlay(response: unknown | Error): PlayApi & { acks: string[] } {
  const acks: string[] = [];
  return {
    acks,
    getSubscription() {
      return response instanceof Error ? Promise.reject(response) : Promise.resolve(response);
    },
    acknowledge(productId, token) {
      acks.push(`${productId}/${token}`);
      return Promise.resolve();
    },
  };
}

function fakeStore(owners: Record<string, string> = {}): PurchaseStore & {
  rows: Map<string, PurchaseRow & { user_id: string }>;
  replaced: string[];
} {
  const rows = new Map<string, PurchaseRow & { user_id: string }>();
  const replaced: string[] = [];
  return {
    rows,
    replaced,
    ownerOf: (t) => Promise.resolve(owners[t] ?? rows.get(t)?.user_id ?? null),
    save(t, u, r) {
      rows.set(t, { ...r, user_id: u });
      return Promise.resolve();
    },
    markReplaced(t) {
      replaced.push(t);
      return Promise.resolve();
    },
    hasPremium: (u) => Promise.resolve([...rows.values()].some((r) => r.user_id === u && grantsPremium(r))),
  };
}

Deno.test("stateOf traduit les états Google ; inconnu = pending", () => {
  assertEquals(stateOf("SUBSCRIPTION_STATE_ACTIVE"), "active");
  assertEquals(stateOf("SUBSCRIPTION_STATE_IN_GRACE_PERIOD"), "grace");
  assertEquals(stateOf("SUBSCRIPTION_STATE_CANCELED"), "canceled");
  assertEquals(stateOf("SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED"), "expired");
  assertEquals(stateOf("NOUVEL_ETAT"), "pending");
  assertEquals(stateOf(undefined), "pending");
});

Deno.test("grantsPremium : actif, grâce et résilié jusqu'à l'échéance ; jamais en attente ni suspendu", () => {
  const now = Date.parse("2027-01-01T00:00:00Z");
  assert(grantsPremium({ state: "active", expires_at: "2027-02-01T00:00:00Z" }, now));
  assert(grantsPremium({ state: "canceled", expires_at: "2027-01-02T00:00:00Z" }, now));
  assert(grantsPremium({ state: "grace", expires_at: "2027-01-02T00:00:00Z" }, now));
  assert(!grantsPremium({ state: "canceled", expires_at: "2026-12-31T00:00:00Z" }, now));
  assert(!grantsPremium({ state: "on_hold", expires_at: "2027-02-01T00:00:00Z" }, now));
  assert(!grantsPremium({ state: "pending", expires_at: "2027-02-01T00:00:00Z" }, now));
  assert(!grantsPremium({ state: "active", expires_at: null }, now));
});

Deno.test("toRow : produit inconnu, autre compte, échéance la plus lointaine", async () => {
  const me = await obfuscatedAccountId(USER);
  assertEquals(me.length, 64);
  assertEquals(toRow(sub({ lineItems: [{ productId: "autre" }] }), PRODUCTS, me), "unknown_product");
  const other = await obfuscatedAccountId(OTHER);
  assertEquals(
    toRow(sub({ externalAccountIdentifiers: { obfuscatedExternalAccountId: other } }), PRODUCTS, me),
    "other_account",
  );
  const row = toRow(
    sub({
      testPurchase: {},
      lineItems: [
        { productId: "faitout_premium", expiryTime: "2027-01-01T00:00:00Z" },
        { productId: "faitout_premium", expiryTime: "2027-06-01T00:00:00.5Z" },
      ],
    }),
    PRODUCTS,
    me,
  );
  assert(typeof row === "object");
  assertEquals(row.expires_at, "2027-06-01T00:00:00.500Z");
  assertEquals(row.test_purchase, true);
  assertEquals(row.auto_renewing, false);
});

Deno.test("needsAcknowledge : seulement un achat payé non confirmé", () => {
  const base = toRow(sub(), PRODUCTS, "x") as PurchaseRow;
  assert(needsAcknowledge(base));
  assert(!needsAcknowledge({ ...base, acknowledged: true }));
  assert(!needsAcknowledge({ ...base, state: "pending" }));
});

Deno.test("allowedProducts : secret vide = faitout_premium ; liste séparée par des virgules", () => {
  assertEquals([...allowedProducts("")], ["faitout_premium"]);
  assertEquals([...allowedProducts(" a , b ,")], ["a", "b"]);
});

Deno.test("achat actif : confirmé, enregistré, droit ouvert", async () => {
  const play = fakePlay(sub());
  const store = fakeStore();
  const res = await handleVerify({ productId: "faitout_premium", purchaseToken: TOKEN }, USER, {
    play,
    store,
    products: PRODUCTS,
  });
  assertEquals(res, { premium: true, state: "active", expiresAt: "2099-01-01T00:00:00.000Z" });
  assertEquals(play.acks, [`faitout_premium/${TOKEN}`]);
  assertEquals(store.rows.get(TOKEN)?.acknowledged, true);
  assertEquals(store.rows.get(TOKEN)?.user_id, USER);
});

Deno.test("achat en attente de paiement : enregistré sans droit ni accusé", async () => {
  const play = fakePlay(sub({ subscriptionState: "SUBSCRIPTION_STATE_PENDING" }));
  const store = fakeStore();
  const res = await handleVerify({ productId: "faitout_premium", purchaseToken: TOKEN }, USER, {
    play,
    store,
    products: PRODUCTS,
  });
  assertEquals(res.premium, false);
  assertEquals(play.acks, []);
});

Deno.test("jeton déjà rattaché à un autre compte : refusé sans appeler Google", async () => {
  let called = false;
  const play: PlayApi = {
    getSubscription() {
      called = true;
      return Promise.resolve(sub());
    },
    acknowledge: () => Promise.resolve(),
  };
  const err = await assertRejects(
    () =>
      handleVerify({ productId: "faitout_premium", purchaseToken: TOKEN }, USER, {
        play,
        store: fakeStore({ [TOKEN]: OTHER }),
        products: PRODUCTS,
      }),
    AppError,
  );
  assertEquals(err.code, "FORBIDDEN");
  assert(!called);
});

Deno.test("jeton inconnu de Google → PURCHASE_INVALID ; Google en panne → STORE_UNAVAILABLE", async () => {
  const input = { productId: "faitout_premium", purchaseToken: TOKEN };
  const e1 = await assertRejects(
    () => handleVerify(input, USER, { play: fakePlay(new GoogleApiError(410, "x")), store: fakeStore(), products: PRODUCTS }),
    AppError,
  );
  assertEquals(e1.code, "PURCHASE_INVALID");
  const e2 = await assertRejects(
    () => handleVerify(input, USER, { play: fakePlay(new GoogleApiError(503, "x")), store: fakeStore(), products: PRODUCTS }),
    AppError,
  );
  assertEquals(e2.code, "STORE_UNAVAILABLE");
});

Deno.test("entrée invalide et produit non vendu refusés", async () => {
  const deps = { play: fakePlay(sub()), store: fakeStore(), products: PRODUCTS };
  const e1 = await assertRejects(() => handleVerify({ productId: "faitout_premium" }, USER, deps), AppError);
  assertEquals(e1.code, "INVALID_INPUT");
  const e2 = await assertRejects(
    () => handleVerify({ productId: "pirate", purchaseToken: TOKEN }, USER, deps),
    AppError,
  );
  assertEquals(e2.code, "PURCHASE_INVALID");
});

Deno.test("changement de formule : l'ancien jeton est marqué remplacé", async () => {
  const store = fakeStore();
  await handleVerify({ productId: "faitout_premium", purchaseToken: TOKEN }, USER, {
    play: fakePlay(sub({ linkedPurchaseToken: "ancien-jeton-0000000" })),
    store,
    products: PRODUCTS,
  });
  assertEquals(store.replaced, ["ancien-jeton-0000000"]);
});

Deno.test("signedAssertion : JWT RS256 à trois parties, vérifiable avec la clé publique", async () => {
  const pair = await crypto.subtle.generateKey(
    { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
    true,
    ["sign", "verify"],
  );
  const pkcs8 = new Uint8Array(await crypto.subtle.exportKey("pkcs8", pair.privateKey));
  let bin = "";
  for (const b of pkcs8) bin += String.fromCharCode(b);
  const pem = `-----BEGIN PRIVATE KEY-----\n${btoa(bin).match(/.{1,64}/g)!.join("\n")}\n-----END PRIVATE KEY-----\n`;
  const jwt = await signedAssertion({ client_email: "sa@exemple.iam.gserviceaccount.com", private_key: pem }, 1000);
  const [h, c, s] = jwt.split(".");
  const decode = (x: string) => {
    const b = atob(x.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((x.length + 3) % 4));
    return Uint8Array.from(b, (ch) => ch.charCodeAt(0));
  };
  const claims = JSON.parse(new TextDecoder().decode(decode(c)));
  assertEquals(claims.exp, 4600);
  assertEquals(claims.scope, "https://www.googleapis.com/auth/androidpublisher");
  const ok = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5",
    pair.publicKey,
    decode(s),
    new TextEncoder().encode(`${h}.${c}`),
  );
  assert(ok);
});
