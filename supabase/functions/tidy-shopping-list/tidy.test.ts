// functions/tidy-shopping-list/tidy.test.ts — `deno test --allow-all` depuis supabase/functions.

import { assert, assertEquals, assertRejects } from "std/assert";

Deno.env.set("GEMINI_API_KEY", "test-key");
import { handleTidy } from "./index.ts";
import { tidyPrompt, TidyInputSchema, validateTidy } from "./tidy.ts";
import { AppError } from "../_shared/errors.ts";
import { resetModelDiscovery, resetWorkingModes } from "../_shared/gemini.ts";

const INPUT = TidyInputSchema.parse({
  items: [
    { id: "a", name: "d'ail écrasées et grossièrement hachées", quantity: 4, unit: "CLOVE", aisle: "PRODUCE" },
    { id: "b", name: "gingembre (pelé et émincé)", quantity: 14, unit: "G", aisle: "PRODUCE" },
    { id: "c", name: "gingembre frais (pelé et finement râpé)", quantity: 14, unit: "G", aisle: "PRODUCE" },
    { id: "d", name: "oeufs", quantity: 3, unit: null, aisle: "DAIRY" },
  ],
});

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
  return (url: string) => {
    if (url.includes("/models?")) return Promise.resolve(new Response(JSON.stringify({ models: [] }), { status: 200 }));
    const body = status === 200
      ? { candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(answer) }] } }] }
      : { error: { code: status, status: "UNAVAILABLE" } };
    return Promise.resolve(new Response(JSON.stringify(body), { status }));
  };
}

Deno.test("doublons regroupés, noms nettoyés, rien de perdu", async () => {
  const answer = {
    items: [
      { ids: ["a"], name: "ail", quantity: 4, unit: "clove", aisle: "PRODUCE", note: null },
      { ids: ["b", "c"], name: "gingembre frais", quantity: 28, unit: "G", aisle: "PRODUCE", note: null },
      // « d » oublié par le modèle : il doit revenir tel quel.
    ],
  };
  const admin = fakeAdmin();
  const out = await handleTidy(INPUT, { admin, userId: "u1", geminiHttp: gemini(answer) });
  assertEquals(out.groups.map((g) => [g.ids, g.name, g.quantity, g.unit]), [
    [["a"], "Ail", 4, "CLOVE"],
    [["b", "c"], "Gingembre frais", 28, "G"],
    [["d"], "Oeufs", 3, null],
  ]);
  assert(admin.calls.includes("consume_ai_quota"));
  assert(!admin.calls.includes("refund_ai_quota"));
});

Deno.test("id inconnus ou en double ignorés, rayon invalide remplacé", () => {
  const result = validateTidy({
    items: [
      { ids: ["a", "zzz"], name: "Ail", quantity: "4", unit: "CLOVE", aisle: "LEGUMES" },
      { ids: ["a", "b", "c", "d"], name: "Reste", quantity: null, unit: null, aisle: "OTHER" },
    ],
  }, INPUT);
  assert(result.ok);
  if (!result.ok) return;
  assertEquals(result.value[0].ids, ["a"]);
  assertEquals(result.value[0].aisle, "PRODUCE", "rayon de l'article d'origine");
  assertEquals(result.value[1].ids, ["b", "c", "d"]);
});

Deno.test("réponse sans articles : refusée (le téléphone garde sa liste)", () => {
  assertEquals(validateTidy({ foo: 1 }, INPUT).ok, false);
  assertEquals(validateTidy({ items: [{ ids: ["zzz"], name: "x" }] }, INPUT).ok, false);
});

Deno.test("Gemini indisponible : quota remboursé", async () => {
  const admin = fakeAdmin();
  await assertRejects(() => handleTidy(INPUT, { admin, userId: "u1", geminiHttp: gemini(null, 503) }), AppError);
  assert(admin.calls.includes("refund_ai_quota"));
});

Deno.test("entrée invalide : aucun appel", async () => {
  const admin = fakeAdmin();
  await assertRejects(() => handleTidy({ items: [{ id: "a", name: "x" }] }, { admin, userId: "u1" }), AppError);
  assertEquals(admin.calls.length, 0);
});

Deno.test("le prompt liste chaque article avec son id", () => {
  const prompt = tidyPrompt(INPUT);
  for (const item of INPUT.items) assert(prompt.includes(`"id":"${item.id}"`));
});
