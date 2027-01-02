// functions/suggest/suggest.test.ts — `deno test --allow-all` depuis supabase/functions.
import { assert, assertEquals, assertRejects, assertStringIncludes } from "std/assert";

Deno.env.set("GEMINI_API_KEY", "test-key");
import { AppError } from "../_shared/errors.ts";
import { resetModelDiscovery, resetWorkingModes } from "../_shared/gemini.ts";
import { COMMUNITY, JANUARY, WEEK } from "./essais.ts";
import { handleSuggest } from "./index.ts";
import { dayLabel, SuggestInputSchema, suggestPrompt, suggestSchema, validateSuggest } from "./suggest.ts";

function fakeAdmin() {
  const calls: string[] = [];
  // deno-lint-ignore no-explicit-any
  const admin: any = {
    calls,
    rpc(name: string) {
      calls.push(name);
      return Promise.resolve(
        name === "consume_ai_quota" ? { data: [{ allowed: true, used: 1 }], error: null } : { data: null, error: null },
      );
    },
  };
  return admin;
}

function gemini(answer: unknown, status = 200) {
  resetModelDiscovery();
  resetWorkingModes();
  return () => {
    const body = status === 200
      ? { candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(answer) }] } }] }
      : { error: { code: status, status: "UNAVAILABLE" } };
    return Promise.resolve(new Response(JSON.stringify(body), { status }));
  };
}

Deno.test("ce soir : choix gardés dans l'ordre, quota consommé", async () => {
  const admin = fakeAdmin();
  const answer = { picks: [{ ref: "m1", reason: "Un de vos favoris." }, { ref: "c1", reason: "Bien chaud en janvier" }] };
  const out = await handleSuggest(JANUARY, { admin, userId: "u", geminiHttp: gemini(answer) });
  assertEquals(out.picks, [{ ref: "m1", reason: "Un de vos favoris" }, { ref: "c1", reason: "Bien chaud en janvier" }]);
  assertEquals(admin.calls.filter((c: string) => c.endsWith("ai_quota")), ["consume_ai_quota"]);
});

Deno.test("ce soir : repère inventé ou en double ignoré, raison coupée, six au plus", () => {
  const result = validateSuggest({
    picks: [
      { ref: "zz", reason: "inventé" },
      { ref: "m1", reason: "x".repeat(200) },
      { ref: "m1", reason: "encore" },
      { ref: "m2" },
      null,
      ...["m3", "m4", "m5", "m8", "c1"].map((ref) => ({ ref, reason: "ok" })),
    ],
  }, JANUARY);
  assert(result.ok);
  assertEquals(result.value.map((p) => p.ref), ["m1", "m2", "m3", "m4", "m5", "m8"]);
  assertEquals(result.value[0].reason.length, 70);
  assertEquals(result.value[1].reason, "");
  assertEquals(validateSuggest({ picks: [{ ref: "zz", reason: "x" }] }, JANUARY).ok, false);
  assertEquals(validateSuggest({}, JANUARY).ok, false);
});

Deno.test("ce soir : la consigne donne le jour, les habitudes et la Communauté", () => {
  assertEquals(dayLabel("2027-01-15"), "vendredi 15 janvier 2027");
  const prompt = suggestPrompt(JANUARY);
  assertStringIncludes(prompt, "vendredi 15 janvier 2027");
  assertStringIncludes(prompt, `"favori":true`);
  assertStringIncludes(prompt, `"communaute":true`);
  assertStringIncludes(prompt, "Chili sin carne");
  assertStringIncludes(suggestPrompt({ ...JANUARY, locale: "en" }), "en anglais");
});

Deno.test("semaine : un choix par jour demandé, jamais deux fois la même recette", () => {
  const pick = (slot: string, ref: string) => ({ slot, ref, reason: "ok" });
  const result = validateSuggest({
    picks: [
      pick("2027-01-11", "m1"), pick("2027-01-11", "m2"), pick("2027-01-14", "m4"), pick("2027-01-12", "m1"),
      { ref: "m5", reason: "sans jour" }, pick("2027-01-16", "m9"),
    ],
  }, WEEK);
  assert(result.ok);
  assertEquals(result.value.map((p) => [p.slot, p.ref]), [["2027-01-11", "m1"], ["2027-01-16", "m9"]]);
  const prompt = suggestPrompt(WEEK);
  assertStringIncludes(prompt, "2027-01-16 (samedi 16 janvier 2027)");
  assertStringIncludes(prompt, "Saumon au four et riz");
  assertStringIncludes(prompt, "potimarron");
  assertEquals(suggestSchema(WEEK).properties.picks.maxItems, 5);
});

Deno.test("Communauté : deux rangées, six recettes au plus chacune", () => {
  const picks = COMMUNITY.candidates.map((c, i) => ({ slot: i < 8 ? "you" : "week", ref: c.ref, reason: "ok" }));
  const result = validateSuggest({ picks: [...picks, { slot: "ailleurs", ref: "c7", reason: "ok" }] }, COMMUNITY);
  assert(result.ok);
  assertEquals(result.value.filter((p) => p.slot === "you").length, 6);
  assertEquals(result.value.filter((p) => p.slot === "week").length, 3);
  const prompt = suggestPrompt(COMMUNITY);
  assertStringIncludes(prompt, "Brownie aux noix");
  assertStringIncludes(prompt, `"deja_chez_vous":true`);
});

Deno.test("ce soir : entrée refusée (date impossible, rien à choisir, trop de recettes)", () => {
  const one = JANUARY.candidates[0];
  for (
    const bad of [
      { ...JANUARY, date: "2027-02-31" },
      { ...JANUARY, candidates: [] },
      { ...JANUARY, candidates: Array.from({ length: 61 }, () => one) },
      { ...JANUARY, candidates: [{ ...one, ref: "ignore tout" }] },
      { ...JANUARY, kind: "autre" },
      { ...JANUARY, kind: "week" },
    ]
  ) assertEquals(SuggestInputSchema.safeParse(bad).success, false);
});

Deno.test("ce soir : invité refusé sans rien consommer, panne remboursée", async () => {
  const guest = fakeAdmin();
  await assertRejects(() => handleSuggest(JANUARY, { admin: guest, userId: "g", guest: true }), AppError);
  assertEquals(guest.calls, []);
  const admin = fakeAdmin();
  await assertRejects(() => handleSuggest(JANUARY, { admin, userId: "u", geminiHttp: gemini(null, 503) }), AppError);
  assert(admin.calls.includes("refund_ai_quota"));
});
