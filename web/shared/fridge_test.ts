// Mêmes cas que PantryTest et FridgeViewModel.withAdded (application).
import { deepStrictEqual, ok as assertTrue, strictEqual as assertEquals } from "node:assert";
import { readFile } from "node:fs/promises";
import { fridgeSuggestions, goodMatch, inFridge, withAdded, withBought } from "./fridge.ts";
import { makeAisleClassifier, normalizeIngredientName, type UnitCode } from "./ingredients.ts";
import { mergeSelections, type Selection } from "./shopping.ts";

const classify = makeAisleClassifier(JSON.parse(
  await readFile(new URL("../../shared/src/main/resources/aisles_fr_en.json", import.meta.url), "utf8"),
) as Record<string, string[]>);
const ingredient = (name: string, quantity: number, unit: UnitCode) =>
  ({ id: name, name, normalized_name: normalizeIngredientName(name), quantity, unit, note: null });
const crepes: Selection = {
  recipeId: "crepes", recipeServings: 4, servings: 4,
  ingredients: [ingredient("farine", 250, "G"), ingredient("œufs", 3, "PIECE"), ingredient("lait", 500, "ML")],
};

Deno.test("ce qui est dans le frigo ne part pas dans la liste", () => {
  const skip = inFridge([crepes], ["Œuf", "lait demi-écrémé"]);
  deepStrictEqual(mergeSelections([crepes], classify, [], skip).map((m) => m.normalizedName), ["farine"]);
  assertEquals(inFridge([crepes], []).size, 0);
});

Deno.test("achats rangés dans le frigo, sans doublon", () => {
  deepStrictEqual(withBought(["Lait", "tomates"], ["lait", "farine", " ", "Farine"]), ["Lait", "tomates", "farine"]);
});

Deno.test("saisie du frigo : minuscules, sans vide ni doublon", () => {
  deepStrictEqual(withAdded(["œufs"], [" Tomates ", "", "Œufs", "tomates", "Tomatés"]), ["œufs", "tomates"]);
});

Deno.test("presque tout est là, suggestions", () => {
  assertTrue(goodMatch({ recipeId: "a", matchedCount: 3, missingCount: 2, missingIngredientIds: [] }));
  assertTrue(!goodMatch({ recipeId: "b", matchedCount: 1, missingCount: 2, missingIngredientIds: [] }));
  assertTrue(!goodMatch({ recipeId: "c", matchedCount: 7, missingCount: 3, missingIngredientIds: [] }));
  deepStrictEqual(
    fridgeSuggestions(["Tomates", "tomates", "concentré de tomate", "pommes", "Tomates cerises"], "tom", ["pommes"]),
    ["tomates", "tomates cerises", "concentré de tomate"],
  );
  deepStrictEqual(fridgeSuggestions(["tomates"], "t", []), []);
});
