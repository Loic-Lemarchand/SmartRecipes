// Mêmes cas que PremiumRepository (lecture de my_premium) et PremiumScreen (abonné, administrateur).
import { deepStrictEqual as assertEquals } from "node:assert";
import { functionErrorCode, NO_PREMIUM, parseMyPremium, PREMIUM_REQUIRED, premiumView } from "./premium.ts";

Deno.test("my_premium : ligne lue, réponse vide ou illisible = pas d'abonnement", () => {
  const s = parseMyPremium([{ premium: true, product_id: "faitout_premium", state: "active", expires_at: "2027-01-14T06:00:00Z", auto_renewing: true }]);
  assertEquals(s.premium, true);
  assertEquals(s.state, "active");
  assertEquals(s.expiresAt?.toISOString(), "2027-01-14T06:00:00.000Z");
  assertEquals(s.autoRenewing, true);
  assertEquals(parseMyPremium([]), NO_PREMIUM);
  assertEquals(parseMyPremium(null), NO_PREMIUM);
  assertEquals(parseMyPremium([{ premium: false, state: null, expires_at: "pas une date" }]).expiresAt, null);
});

Deno.test("Abonné : renouvellement, résilié (accès jusqu'à la fin), administrateur sans abonnement", () => {
  const date = new Date("2027-01-14T06:00:00Z");
  assertEquals(premiumView({ premium: true, state: "active", expiresAt: date, autoRenewing: true }),
    { kind: "active", renews: true, date, manage: true });
  assertEquals(premiumView({ premium: true, state: "canceled", expiresAt: date, autoRenewing: false }),
    { kind: "active", renews: false, date, manage: true });
  assertEquals(premiumView({ premium: true, state: null, expiresAt: null, autoRenewing: false }),
    { kind: "active", renews: false, date: null, manage: false });
});

Deno.test("Offre coupée : rien sans abonnement ; un ancien abonnement reste visible", () => {
  assertEquals(premiumView(NO_PREMIUM, false), { kind: "hidden" });
  assertEquals(premiumView({ ...NO_PREMIUM, state: "expired" }, false), { kind: "offer", ended: true });
  assertEquals(premiumView(NO_PREMIUM, true), { kind: "offer", ended: false });
});

Deno.test("En attente et suspendu", () => {
  assertEquals(premiumView({ ...NO_PREMIUM, state: "pending" }, false), { kind: "pending" });
  assertEquals(premiumView({ ...NO_PREMIUM, state: "on_hold" }, true), { kind: "onHold" });
  assertEquals(premiumView({ ...NO_PREMIUM, state: "paused" }, true), { kind: "onHold" });
});

Deno.test("recipe-ai : refus « advanced_ai_premium » distingué du refus aux invités", () => {
  assertEquals(functionErrorCode("ACCOUNT_REQUIRED", "advanced_ai_premium", 403), PREMIUM_REQUIRED);
  assertEquals(functionErrorCode("ACCOUNT_REQUIRED", undefined, 403), "ACCOUNT_REQUIRED");
  assertEquals(functionErrorCode(undefined, undefined, 502), "HTTP_502");
});
