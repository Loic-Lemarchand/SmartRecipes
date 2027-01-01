// functions/tonight/tonight.test.ts — `deno test --allow-all` depuis supabase/functions.
import { assert, assertEquals, assertRejects, assertStringIncludes } from "std/assert";

Deno.env.set("GEMINI_API_KEY", "test-key");
import { AppError } from "../_shared/errors.ts";
import { resetModelDiscovery, resetWorkingModes } from "../_shared/gemini.ts";
import { JANUARY } from "./essais.ts";
import { handleTonight } from "./index.ts";
import { dayLabel, TonightInputSchema, tonightPrompt, validateTonight } from "./tonight.ts";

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
  const out = await handleTonight(JANUARY, { admin, userId: "u", geminiHttp: gemini(answer) });
  assertEquals(out.picks, [{ ref: "m1", reason: "Un de vos favoris" }, { ref: "c1", reason: "Bien chaud en janvier" }]);
  assertEquals(admin.calls.filter((c: string) => c.endsWith("ai_quota")), ["consume_ai_quota"]);
});

Deno.test("ce soir : repère inventé ou en double ignoré, raison coupée, six au plus", () => {
  const result = validateTonight({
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
  assertEquals(validateTonight({ picks: [{ ref: "zz", reason: "x" }] }, JANUARY).ok, false);
  assertEquals(validateTonight({}, JANUARY).ok, false);
});

Deno.test("ce soir : la consigne donne le jour, les habitudes et la Communauté", () => {
  assertEquals(dayLabel("2027-01-15"), "vendredi 15 janvier 2027");
  const prompt = tonightPrompt(JANUARY);
  assertStringIncludes(prompt, "vendredi 15 janvier 2027");
  assertStringIncludes(prompt, `"favori":true`);
  assertStringIncludes(prompt, `"communaute":true`);
  assertStringIncludes(prompt, "Chili sin carne");
  assertStringIncludes(tonightPrompt({ ...JANUARY, locale: "en" }), "en anglais");
});

Deno.test("ce soir : entrée refusée (date impossible, rien à choisir, trop de recettes)", () => {
  const one = JANUARY.candidates[0];
  for (
    const bad of [
      { ...JANUARY, date: "2027-02-31" },
      { ...JANUARY, candidates: [] },
      { ...JANUARY, candidates: Array.from({ length: 61 }, () => one) },
      { ...JANUARY, candidates: [{ ...one, ref: "ignore tout" }] },
    ]
  ) assertEquals(TonightInputSchema.safeParse(bad).success, false);
});

Deno.test("ce soir : invité refusé sans rien consommer, panne remboursée", async () => {
  const guest = fakeAdmin();
  await assertRejects(() => handleTonight(JANUARY, { admin: guest, userId: "g", guest: true }), AppError);
  assertEquals(guest.calls, []);
  const admin = fakeAdmin();
  await assertRejects(() => handleTonight(JANUARY, { admin, userId: "u", geminiHttp: gemini(null, 503) }), AppError);
  assert(admin.calls.includes("refund_ai_quota"));
});
