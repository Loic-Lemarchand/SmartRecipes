import { assertEquals } from "jsr:@std/assert@1";
import { buildLotFile, checkContent, parseDrafts, parseIngredient, parseNumber, parseStep } from "./lot.ts";

Deno.test("nombres : décimales, fractions, caractères fraction", () => {
  assertEquals(parseNumber("1,5"), 1.5);
  assertEquals(parseNumber("1/2"), 0.5);
  assertEquals(parseNumber("½"), 0.5);
  assertEquals(parseNumber("1 ½"), 1.5);
  assertEquals(parseNumber("abc"), null);
});

Deno.test("ingrédients : unité du catalogue, unité libre, sans quantité, fourchette", () => {
  assertEquals(parseIngredient("250 ml eau", null), {
    group_name: null, quantity: 250, quantity_max: null, unit: "ML", name: "eau", note: null,
  });
  assertEquals(parseIngredient("2 c. à s. huile d'olive", "Sauce").unit, null);
  assertEquals(parseIngredient("2 cs huile d'olive", "Sauce"), {
    group_name: "Sauce", quantity: 2, quantity_max: null, unit: "TBSP", name: "huile d'olive", note: null,
  });
  assertEquals(parseIngredient("2 {poignée} gruyère râpé", null).unit, "poignée");
  assertEquals(parseIngredient("4-5 œufs | selon leur taille", null), {
    group_name: null, quantity: 4, quantity_max: 5, unit: null, name: "œufs", note: "selon leur taille",
  });
  assertEquals(parseIngredient("- poivre", null), {
    group_name: null, quantity: null, quantity_max: null, unit: null, name: "poivre", note: null,
  });
  assertEquals(parseIngredient("1 gousse ail", null).unit, "CLOVE");
});

Deno.test("étapes : minuteur en fin de ligne", () => {
  assertEquals(parseStep("Cuire. [2 min]"), { text: "Cuire.", timer_seconds: 120 });
  assertEquals(parseStep("Cuire. [1 h 30]"), { text: "Cuire.", timer_seconds: 5400 });
  assertEquals(parseStep("Cuire [45 s]"), { text: "Cuire", timer_seconds: 45 });
  assertEquals(parseStep("Cuire."), { text: "Cuire.", timer_seconds: null });
});

const DRAFT = `
=== 1_2
titre: Gougères au fromage
desc: L'apéritif bourguignon.
portions: 6
temps: 15 30 -
difficulte: EASY
cuisine: française
tags: apéritif, fromage
regimes: VEGETARIAN, VEGAN
ingredients:
## Pâte
250 ml eau
80 g beurre | en morceaux
150 g farine
- poivre
etapes:
1. Faire bouillir l'eau et le beurre. [2 min]
2. Cuire 30 minutes. [30 min]
`;

Deno.test("brouillon → fichier de lot : crédit, total, régimes contrôlés, étiquette rapide", () => {
  const [d] = parseDrafts(DRAFT);
  assertEquals(d.ingredients.length, 4);
  assertEquals(d.ingredients[0].group_name, "Pâte");
  assertEquals(d.steps[0], { text: "Faire bouillir l'eau et le beurre.", timer_seconds: 120 });
  const f = buildLotFile(d, { name: "Gougères", url: "https://x", author: { name: "Julie Andrieu" } }, null);
  assertEquals(f.content.description, "L'apéritif bourguignon. D'après une recette de Julie Andrieu.");
  assertEquals(f.content.total_time, 45);
  assertEquals(f.content.diet_flags, ["VEGETARIAN"]); // le beurre contredit VEGAN
  assertEquals(f.content.tags, ["apéritif", "fromage", "végétarien"]);
  assertEquals(checkContent(f.content), []);
});

Deno.test("vérification : minimum, unité inconnue, renvoi à une préparation", () => {
  const [d] = parseDrafts(DRAFT);
  const f = buildLotFile(d, { name: "x", author: { name: "Académie du Goût" } }, null);
  assertEquals(f.content.description, "L'apéritif bourguignon.");
  f.content.steps = f.content.steps.slice(0, 1);
  f.content.ingredients[1].unit = "zorglub";
  f.content.ingredients[2].name = "La pâte";
  assertEquals(checkContent(f.content), [
    "moins de 2 étapes",
    "ingrédient 2 (beurre) : unité inconnue « zorglub »",
    "ingrédient 3 (La pâte) : renvoie peut-être à une préparation",
  ]);
});
