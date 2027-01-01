// Mêmes cas que les tests Kotlin (IngredientNameNormalizerTest, QuantityFormatterTest,
// IngredientDisplayTest, AisleClassifierTest, RecipeBounds) : le site et l'application doivent
// donner le même résultat.
import { deepStrictEqual, strictEqual as assertEquals } from "node:assert";
import aisles from "../../shared/src/main/resources/aisles_fr_en.json" with { type: "json" };
import { clampRecipe, type RecipeDraft } from "./bounds.ts";
import {
  formatQuantity, makeAisleClassifier, normalizeIngredientName, repairIngredientKey, resolveUnit,
} from "./ingredients.ts";

Deno.test("nom normalisé comme l'application", () => {
  const cases: [string, string][] = [
    ["Pommes de terre", "pomme de terre"], ["Oignons rouges", "oignon rouge"], ["Farine de blé", "farine de ble"],
    ["Les tomates", "tomate"], ["d'ail", "ail"], ["Œufs", "œuf"], ["Riz", "riz"], ["Noix", "noix"],
    ["Carottes", "carotte"], ["The green onions", "green onion"], ["Champignons de Paris", "champignon de paris"],
    ["Fromage frais", "fromage frais"], ["Piment doux", "piment doux"], ["Beurre sans sel", "beurre sans sel"],
    ["Gros sel", "gros sel"], ["Radis", "radis"], ["Maïs", "mais"], ["Couscous", "couscous"],
  ];
  for (const [input, expected] of cases) assertEquals(normalizeIngredientName(input), expected, input);
});

Deno.test("anciennes clés réparées", () => {
  const cases: [string, string][] = [
    ["champignon de pari", "champignon de paris"], ["fromage frai", "fromage frais"], ["piment dou", "piment doux"],
    ["foie gra", "foie gras"], ["carotte", "carotte"], ["", ""],
  ];
  for (const [stored, expected] of cases) {
    assertEquals(repairIngredientKey(stored), expected);
    assertEquals(normalizeIngredientName(stored), normalizeIngredientName(expected));
  }
});

Deno.test("quantités en français", () => {
  assertEquals(formatQuantity(1500, "G"), "1,5 kg");
  assertEquals(formatQuantity(2000, "ML"), "2 l");
  assertEquals(formatQuantity(45.3, "G"), "45 g");
  assertEquals(formatQuantity(203, "G"), "205 g");
  assertEquals(formatQuantity(2.5, "G"), "2,5 g");
  assertEquals(formatQuantity(100, "G", { recipeServings: 4, requestedServings: 6 }), "150 g");
  assertEquals(formatQuantity(2.4, "PIECE"), "2 ½");
  assertEquals(formatQuantity(1.5, "CUP", { system: "IMPERIAL" }), "1 ½ tasse");
  assertEquals(formatQuantity(2, "CUP", { system: "IMPERIAL" }), "2 tasses");
  assertEquals(formatQuantity(2, "CLOVE"), "2 gousses");
  assertEquals(formatQuantity(1, "CLOVE"), "1 gousse");
  assertEquals(formatQuantity(1.5, "CLOVE"), "1 ½ gousse");
  assertEquals(formatQuantity(2, "CLOVE", { recipeServings: 6, requestedServings: 1 }), "½ gousse");
  assertEquals(formatQuantity(1, "PINCH", { recipeServings: 6, requestedServings: 1 }), "¼ pincée");
  assertEquals(formatQuantity(3, "SLICE"), "3 tranches");
  assertEquals(formatQuantity(2, "CAN"), "2 boîtes");
  assertEquals(formatQuantity(1, "PIECE", { recipeServings: 8, requestedServings: 1 }), "¼");
  assertEquals(formatQuantity(null, "G"), "");
});

Deno.test("unités libres accordées", () => {
  assertEquals(formatQuantity(3, null, { customUnit: "pots" }), "3 pots");
  assertEquals(formatQuantity(1, null, { customUnit: "pots" }), "1 pot");
  assertEquals(formatQuantity(0.5, null, { customUnit: "pot" }), "½ pot");
  assertEquals(formatQuantity(1, null, { recipeServings: 3, requestedServings: 6, customUnit: "pot" }), "2 pots");
  assertEquals(formatQuantity(2, null, { customUnit: "morceau" }), "2 morceaux");
  assertEquals(formatQuantity(1, null, { customUnit: "bocaux" }), "1 bocal");
});

Deno.test("quantités en anglais", () => {
  const en = { lang: "en" as const };
  assertEquals(formatQuantity(1500, "G", en), "1.5 kg");
  assertEquals(formatQuantity(2, "TBSP", en), "2 tbsp");
  assertEquals(formatQuantity(2, "CLOVE", en), "2 cloves");
  assertEquals(formatQuantity(1, "PINCH", en), "1 pinch");
  assertEquals(formatQuantity(3, null, { ...en, customUnit: "jar" }), "3 jars");
});

Deno.test("unités écrites reconnues", () => {
  assertEquals(resolveUnit("c. à s."), "TBSP");
  assertEquals(resolveUnit("Grammes"), "G");
  assertEquals(resolveUnit("cuillère à café"), "TSP");
  assertEquals(resolveUnit("pots"), null);
});

Deno.test("rayons", () => {
  const classify = makeAisleClassifier(aisles);
  const cases: [string, string][] = [
    ["tomate", "PRODUCE"], ["pomme de terre", "PRODUCE"], ["poulet", "MEAT_FISH"], ["saumon", "MEAT_FISH"],
    ["lait", "DAIRY"], ["beurre", "DAIRY"], ["farine", "GROCERY"], ["riz", "GROCERY"], ["poivre", "SPICES"],
    ["eau", "DRINKS"], ["pain", "BAKERY"], ["eponge", "HOUSEHOLD"], ["ingredient inconnu xyz", "OTHER"],
  ];
  for (const [key, expected] of cases) assertEquals(classify(key), expected, key);
});

Deno.test("bornes d'une recette", () => {
  const draft: RecipeDraft = {
    title: "  " + "a".repeat(250), description: "", notes: "  " + "n".repeat(4100), servings: 0, prep_time: 20, cook_time: 99_999, total_time: null,
    cuisine: null, tags: ["x", "x", " "], source_url: "javascript:alert(1)", source_name: null, language: "fra",
    ingredients: [
      { name: " ", group_name: null, quantity: 1, quantity_max: null, unit: null, note: null, original_text: null },
      { name: "sel", group_name: null, quantity: -1, quantity_max: 2, unit: "PINCH", note: null, original_text: null },
    ],
    steps: [{ text: "Cuire", timer_seconds: 0 }, { text: "  ", timer_seconds: 60 }],
  };
  const r = clampRecipe(draft, "Sans titre");
  assertEquals(r.title.length, 200);
  assertEquals(r.description, null);
  assertEquals(r.notes?.length, 4000);
  assertEquals(r.servings, null);
  assertEquals(r.prep_time, 20);
  assertEquals(r.cook_time, null);
  deepStrictEqual(r.tags, ["x"]);
  assertEquals(r.source_url, null);
  assertEquals(r.language, null);
  assertEquals(r.ingredients.length, 1);
  assertEquals(r.ingredients[0].quantity, null);
  assertEquals(r.ingredients[0].quantity_max, null);
  deepStrictEqual(r.steps, [{ text: "Cuire", timer_seconds: null }]);
  assertEquals(clampRecipe({ ...draft, title: "  " }, "Sans titre").title, "Sans titre");
});
