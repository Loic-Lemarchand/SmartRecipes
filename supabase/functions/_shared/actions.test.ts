import { assert, assertEquals } from "std/assert";
import { AcceptsSchema, ACTION_TYPES, actionsPrompt, actionsSchema, validateActions } from "./actions.ts";

const CTX = { ingredientCount: 4, stepCount: 5 };

Deno.test("accepts : types connus sans doublon, absent = aucun, inconnu refusé", () => {
  assertEquals(AcceptsSchema.parse(["timer", "step", "timer"]), ["timer", "step"]);
  assertEquals(AcceptsSchema.parse(undefined), []);
  assert(!AcceptsSchema.safeParse(["teleport"]).success);
});

Deno.test("schéma : un type = objet direct, plusieurs = anyOf, aucun = liste vide imposée", () => {
  // deno-lint-ignore no-explicit-any
  const one = actionsSchema(["timer"]) as any;
  assertEquals(one.items.properties.type.enum, ["timer"]);
  assertEquals(one.items.required, ["type", "seconds", "label"]);
  // deno-lint-ignore no-explicit-any
  const all = actionsSchema(ACTION_TYPES) as any;
  assertEquals(all.items.anyOf.length, ACTION_TYPES.length);
  assertEquals(all.maxItems, 3);
  // deno-lint-ignore no-explicit-any
  assertEquals((actionsSchema([]) as any).maxItems, 0);
});

Deno.test("consigne : seulement les types acceptés", () => {
  const prompt = actionsPrompt(["shopping", "oven"], "français");
  assert(prompt.includes(`"shopping"`) && prompt.includes(`"oven"`));
  assert(!prompt.includes(`"timer" —`) && !prompt.includes(`"substitute" —`));
});

Deno.test("validation : chaque type nettoyé, numéros hors recette refusés", () => {
  const raw = [
    { type: "substitute", ingredient: 2, replacement: "  80 g   d'huile neutre " },
    { type: "substitute", ingredient: 9, replacement: "hors liste" },
    { type: "shopping", item: "20 cl de crème fraîche" },
    { type: "step", step: 6 },
  ];
  assertEquals(validateActions(raw, ACTION_TYPES, CTX), [
    { type: "substitute", ingredient: 2, replacement: "80 g d'huile neutre", steps: [] },
    { type: "shopping", item: "20 cl de crème fraîche" },
  ]);
  assertEquals(
    validateActions(
      [{ type: "step", step: 5 }, { type: "servings", servings: 6 }, { type: "oven", temperature_c: 180 }],
      ACTION_TYPES,
      CTX,
    ),
    [{ type: "step", step: 5 }, { type: "servings", servings: 6 }, {
      type: "oven",
      temperature_c: 180,
      preheat_seconds: 600,
    }],
  );
  assertEquals(validateActions([{ type: "oven", temperature_c: 900, preheat_seconds: 600 }], ACTION_TYPES, CTX), []);
  assertEquals(validateActions([{ type: "servings", servings: 0 }], ACTION_TYPES, CTX), []);
});

Deno.test("validation : doublons, types non acceptés, 3 au plus", () => {
  const raw = [
    { type: "timer", seconds: 300, label: "Repos" },
    { type: "timer", seconds: 300, label: "Doublon" },
    { type: "timer", seconds: 0, label: "Nul" },
    { type: "shopping", item: "beurre" },
    { type: "timer", seconds: 59.6, label: "x".repeat(60) },
    { type: "timer", seconds: 120, label: "Troisième" },
    { type: "timer", seconds: 180, label: "Au-delà" },
    "pas un objet",
  ];
  const out = validateActions(raw, ["timer"], CTX);
  assertEquals(out.map((a) => a.type === "timer" && a.seconds), [300, 60, 120]);
  assertEquals(out[1].type === "timer" && out[1].label.length, 40);
  assertEquals(validateActions("rien", ["timer"], CTX), []);
});

Deno.test("substitute : étapes réécrites valides, triées, une fois chacune", () => {
  const raw = [{
    type: "substitute",
    ingredient: 1,
    replacement: "80 g d'huile neutre",
    steps: [
      { step: 3, text: "Versez  l'huile sur la farine." },
      { step: 1, text: "Faites chauffer l'huile." },
      { step: 3, text: "Doublon" },
      { step: 6, text: "Hors recette" },
      { step: 2, text: " " },
      "pas un objet",
    ],
  }];
  assertEquals(validateActions(raw, ["substitute"], CTX), [{
    type: "substitute",
    ingredient: 1,
    replacement: "80 g d'huile neutre",
    steps: [{ step: 1, text: "Faites chauffer l'huile." }, { step: 3, text: "Versez l'huile sur la farine." }],
  }]);
  // deno-lint-ignore no-explicit-any
  const schema = actionsSchema(["substitute"]) as any;
  assertEquals(schema.items.required, ["type", "ingredient", "replacement", "steps"]);
});
