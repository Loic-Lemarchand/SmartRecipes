// Mêmes cas que ShoppingListMergerTest et RecipeShoppingTest (module shared de l'application).
import { deepStrictEqual, strictEqual as assertEquals, ok as assertTrue } from "node:assert";
import { readFile } from "node:fs/promises";
import { makeAisleClassifier, normalizeIngredientName, type UnitCode } from "./ingredients.ts";
import { type ExistingItem, mergeSelections, planItems, recipeSelection, type Selection, type ShoppingIngredient } from "./shopping.ts";

const dictionary = JSON.parse(
  await readFile(new URL("../../shared/src/main/resources/aisles_fr_en.json", import.meta.url), "utf8"),
);
const classify = makeAisleClassifier(dictionary);

let next = 0;
const ingredient = (name: string, quantity: number | null, unit: UnitCode | null): ShoppingIngredient =>
  ({ id: `i${next++}`, name, normalized_name: normalizeIngredientName(name), quantity, unit, note: null });
const selection = (i: ShoppingIngredient, servings = 4): Selection =>
  ({ recipeId: `r${next++}`, recipeServings: servings, ingredients: [i], servings });
const near = (actual: number | null, expected: number) => assertTrue(actual !== null && Math.abs(actual - expected) < 1e-6, `${actual}`);
const only = <T>(list: T[], f: (x: T) => boolean) => {
  const found = list.filter(f);
  assertEquals(found.length, 1);
  return found[0];
};

Deno.test("fusionne 200 g et 0,5 kg de farine en 700 g", () => {
  const items = mergeSelections([selection(ingredient("farine", 200, "G")), selection(ingredient("farine", 0.5, "KG"))], classify);
  const farine = only(items, (x) => x.normalizedName === "farine");
  assertEquals(farine.unit, "G");
  near(farine.quantity, 700);
});

Deno.test("fusionne 1,2 kg et 300 g en 1,5 kg", () => {
  const items = mergeSelections([selection(ingredient("sucre", 1.2, "KG")), selection(ingredient("sucre", 300, "G"))], classify);
  const sucre = only(items, (x) => x.normalizedName === "sucre");
  assertEquals(sucre.unit, "KG");
  near(sucre.quantity, 1.5);
});

Deno.test("fusionne les comptes 2 œufs et 1 œuf en 3", () => {
  const items = mergeSelections([selection(ingredient("oeuf", 2, "PIECE")), selection(ingredient("oeuf", 1, "PIECE"))], classify);
  const oeuf = only(items, (x) => x.normalizedName === "oeuf");
  assertEquals(oeuf.unit, "PIECE");
  near(oeuf.quantity, 3);
});

Deno.test("grandeurs différentes du même ingrédient : deux lignes", () => {
  const items = mergeSelections([selection(ingredient("ail", 2, "CLOVE")), selection(ingredient("ail", 1, "TSP"))], classify);
  assertEquals(items.filter((x) => x.normalizedName === "ail").length, 2);
});

Deno.test("ingrédients sans quantité : une ligne", () => {
  const items = mergeSelections([selection(ingredient("sel", null, null)), selection(ingredient("sel", null, null))], classify);
  assertEquals(only(items, (x) => x.normalizedName === "sel").quantity, null);
});

Deno.test("mise à l'échelle des portions", () => {
  const items = mergeSelections([{ ...selection(ingredient("farine", 200, "G"), 4), servings: 6 }], classify);
  near(items[0].quantity, 300);
});

Deno.test("ingrédients du placard ignorés", () => {
  assertEquals(mergeSelections([selection(ingredient("sel", null, null))], classify, [], new Set(["sel"])).length, 0);
});

const farine = ingredient("farine", 200, "G");
const oeufs = ingredient("oeuf", 3, "PIECE");
const sel = ingredient("sel", null, null);
const crepes = (servings: number | null) => ({ id: "crepes", servings, ingredients: [farine, oeufs, sel] });

Deno.test("les ingrédients cochés ne partent pas dans la liste", () => {
  const s = recipeSelection(crepes(4), new Set([oeufs.id]), 4)!;
  deepStrictEqual(s.ingredients.map((i) => i.name), ["farine", "sel"]);
  assertEquals(s.servings, 4);
});

Deno.test("les quantités suivent le nombre de personnes affiché", () => {
  const items = mergeSelections([recipeSelection(crepes(4), new Set(), 8)!], classify);
  near(only(items, (x) => x.normalizedName === "farine").quantity, 400);
  near(only(items, (x) => x.normalizedName === "oeuf").quantity, 6);
});

Deno.test("portions inconnues : quantités de la recette telles quelles", () => {
  const s = recipeSelection(crepes(null), new Set(), 0)!;
  assertEquals(s.servings, 1);
  near(only(mergeSelections([s], classify), (x) => x.normalizedName === "farine").quantity, 200);
});

Deno.test("tout est coché : rien à ajouter", () => {
  assertEquals(recipeSelection(crepes(4), new Set([farine.id, oeufs.id, sel.id]), 4), null);
});

Deno.test("fusion avec la liste : article ouvert complété, article coché ou saisi laissé", () => {
  const existing: ExistingItem[] = [
    { id: "a", name: "farine", normalizedName: "farine", quantity: 300, unit: "G", isChecked: false, isManual: false, sourceRecipeIds: ["x"] },
    { id: "b", name: "oeufs", normalizedName: "oeuf", quantity: 2, unit: "PIECE", isChecked: true, isManual: false, sourceRecipeIds: [] },
    { id: "c", name: "sel", normalizedName: "sel", quantity: null, unit: null, isChecked: false, isManual: true, sourceRecipeIds: [] },
  ];
  const merged = mergeSelections([recipeSelection(crepes(4), new Set(), 4)!], classify, existing);
  const planned = planItems(existing, merged);
  const f = only(planned, (x) => x.normalizedName === "farine");
  assertEquals(f.existingId, "a");
  near(f.quantity, 500);
  deepStrictEqual(f.sourceRecipeIds, ["x", "crepes"]);
  assertEquals(only(planned, (x) => x.normalizedName === "oeuf").existingId, null);
  assertEquals(only(planned, (x) => x.normalizedName === "sel").existingId, null);
});
