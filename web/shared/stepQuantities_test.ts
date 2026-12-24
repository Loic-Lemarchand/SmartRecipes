// Mêmes cas que StepQuantitiesTest (Kotlin) : step_quantities.json.
import { strictEqual } from "node:assert";
import cases from "../../shared/src/test/resources/step_quantities.json" with { type: "json" };
import { parseQuantity } from "./quantity.ts";
import { followQuantities, followSteps, type ListedQuantity, stepText } from "./stepQuantities.ts";

const listed = (line: string): ListedQuantity => parseQuantity(line);

for (const c of cases.display) {
  Deno.test(`Quantités des étapes : ${c.name}`, () => {
    strictEqual(stepText(c.text, c.list.map(listed), { recipeServings: 4, requestedServings: 4 * c.factor }), c.expected);
  });
}

for (const c of cases.follow) {
  Deno.test(`Étapes après modification de la liste : ${c.name}`, () => {
    strictEqual(followQuantities(c.text, c.before.map(listed), c.after.map((l) => (l ? listed(l) : null)), "fr"), c.expected);
  });
}

Deno.test("Enregistrement : l'étape suit la liste, sauf si elle a été réécrite", () => {
  const row = (id: string, quantity: number) => ({ id, quantity, unit: "G", name: "sucre", note: null });
  const original = {
    ingredients: [row("a", 150)],
    steps: [{ id: "1", text: "Ajouter 150 g de sucre." }, { id: "2", text: "Remuer." }],
  };
  const steps = [{ id: "1", text: "Ajouter 150 g de sucre." }, { id: "2", text: "Garder 150 g de sucre." }];
  const texts = followSteps(steps, original, [row("a", 200)], "fr").map((s) => s.text);
  strictEqual(texts[0], "Ajouter 200 g de sucre.");
  strictEqual(texts[1], "Garder 150 g de sucre.");
});
