// Mêmes cas que DietRulesTest, CookAgainTest, IngredientDisplayTest et les tests de la bibliothèque.
import { deepStrictEqual, strictEqual as assertEquals } from "node:assert";
import {
  cleanTags, collapsedCount, contradicts, cookAgain, fold, haystack, matchesTags, matchesWords, normalizeTag, pinnedBoard, safeFlags,
  searchWords, sortRecipes, tagChips, tagKey, tagsByFrequency, totalMinutes, withoutEnrichment, type CookAgainRecipe, type RecipeState,
} from "./library.ts";
import { ingredientLine, readIngredient } from "./ingredients.ts";

Deno.test("régimes : quiche aux lardons", () => {
  const quiche = ["200 g de lardons", "3 œufs", "20 cl de crème", "1 pâte brisée"];
  deepStrictEqual(safeFlags(["PORK_FREE", "VEGETARIAN", "NUT_FREE", "GLUTEN_FREE"], quiche), ["NUT_FREE"]);
});

Deno.test("régimes : formes trompeuses et mots entiers", () => {
  assertEquals(contradicts("LACTOSE_FREE", ["40 cl de lait de coco"]), false);
  assertEquals(contradicts("NUT_FREE", ["1 pincée de noix de muscade"]), false);
  assertEquals(contradicts("GLUTEN_FREE", ["100 g de farine de riz"]), false);
  assertEquals(contradicts("NUT_FREE", ["50 g de noix"]), true);
  assertEquals(contradicts("VEGAN", ["2 œufs"]), true);
  assertEquals(contradicts("PORK_FREE", ["1 cuillère de sucre glace"]), false);
  assertEquals(contradicts("PORK_FREE", ["4 tranches de Jambon de Bayonne"]), true);
});

Deno.test("étiquettes : forme, clé, fréquence", () => {
  assertEquals(normalizeTag("  #Végétarien  "), "végétarien");
  assertEquals(normalizeTag("a".repeat(41)), null);
  assertEquals(tagKey("Végétarien"), "vegetarien");
  deepStrictEqual(cleanTags(["Rapide", "rapide", "#Été", " "]), ["rapide", "été"]);
  deepStrictEqual(tagsByFrequency([["b", "a"], ["a"], ["c"]]), ["a", "b", "c"]);
  assertEquals(matchesTags(["Végétarien", "rapide"], new Set(["vegetarien"])), true);
  assertEquals(matchesTags(["rapide"], new Set(["vegetarien"])), false);
});

Deno.test("recherche : chaque mot, sans accents, ingrédients compris", () => {
  const text = haystack({ title: "Curry de légumes", cuisine: null, source_name: null, tags: ["rapide"], ingredientNames: ["Poulet"] });
  assertEquals(matchesWords(text, searchWords("POULET curry")), true);
  assertEquals(matchesWords(text, searchWords("legumes boeuf")), false);
  assertEquals(fold("Crème Brûlée"), "creme brulee");
});

Deno.test("tri et durée", () => {
  const r = (title: string, updated: string, cooked: number, total: number | null) =>
    ({ title, updated_at: updated, cooked_count: cooked, total_time: total, prep_time: null, cook_time: null });
  const list = [r("b", "2026-01-02", 1, 30), r("A", "2026-01-03", 5, null), r("c", "2026-01-01", 5, 10)];
  deepStrictEqual(sortRecipes(list, "RECENT").map((x) => x.title), ["A", "b", "c"]);
  deepStrictEqual(sortRecipes(list, "ALPHABETICAL").map((x) => x.title), ["A", "b", "c"]);
  deepStrictEqual(sortRecipes(list, "MOST_COOKED").map((x) => x.title), ["A", "c", "b"]);
  deepStrictEqual(sortRecipes(list, "FASTEST").map((x) => x.title), ["c", "b", "A"]);
  assertEquals(totalMinutes({ total_time: null, prep_time: 10, cook_time: null }), 10);
  assertEquals(totalMinutes({ total_time: null, prep_time: null, cook_time: null }), null);
});

Deno.test("lignes d'ingrédient et ancienne unité dans la note", () => {
  const line = (q: number | null, unit: string | null, name = "farine", note: string | null = null) =>
    ingredientLine(readIngredient({ quantity: q, unit, name, note }));
  assertEquals(line(3, "pots"), "3 pots de farine");
  assertEquals(line(1, "pot", "huile de tournesol"), "1 pot d'huile de tournesol");
  assertEquals(line(200, "G"), "200 g farine");
  assertEquals(line(null, null, "sel"), "sel");
  const legacy = readIngredient({ quantity: 3, unit: null, name: "farine", note: "pots" });
  assertEquals(legacy.customUnit, "pots");
  assertEquals(legacy.note, null);
  const stored = readIngredient({ quantity: 3, unit: "verres", name: "farine", note: "bien frais" });
  assertEquals(stored.customUnit, "verres");
  assertEquals(stored.note, "bien frais");
});

// « Ce soir ? »
const NOW = Date.parse("2026-12-07T18:00:00Z");
const TODAY = "2026-12-07";
let n = 0;
type R = CookAgainRecipe & { title: string };
const recipe = (title: string, cooked = 0, savedDaysAgo = 100): R => ({
  id: `00000000-0000-4000-8000-${String(++n).padStart(12, "0")}`, title, cooked_count: cooked,
  created_at: new Date(NOW - savedDaysAgo * 86_400_000).toISOString(), hasContent: true,
});
const state = (r: R, cookedDaysAgo: number | null, favorite = false, rating: number | null = null): RecipeState => ({
  recipe_id: r.id, is_favorite: favorite, personal_rating: rating,
  last_cooked_at: cookedDaysAgo === null ? null : new Date(NOW - cookedDaysAgo * 86_400_000).toISOString(),
});

Deno.test("ce soir : récente écartée, ancienne proposée", () => {
  const recent = recipe("Pâtes", 3);
  const old = recipe("Curry", 2);
  const result = cookAgain([recent, old], [state(recent, 3), state(old, 30)], NOW, TODAY);
  deepStrictEqual(result.map((s) => s.recipe.title), ["Curry"]);
  assertEquals(result[0].daysSinceCooked, 30);
  assertEquals(result[0].reason, "AGAIN");
});

Deno.test("ce soir : favoris et bonnes notes devant", () => {
  const plain = recipe("Soupe", 5);
  const liked = recipe("Lasagnes", 1);
  const favorite = recipe("Tarte", 1);
  const result = cookAgain([plain, liked, favorite], [state(plain, 60), state(liked, 20, false, 5), state(favorite, 20, true)], NOW, TODAY);
  deepStrictEqual(result.map((s) => s.recipe.title), ["Tarte", "Lasagnes", "Soupe"]);
  assertEquals(result[0].reason, "FAVORITE");
  assertEquals(result[1].reason, "LIKED");
});

Deno.test("ce soir : jamais cuisinée après une semaine, au plus deux", () => {
  const saved = recipe("Risotto", 0, 10);
  const justSaved = recipe("Gratin", 0, 2);
  const once = cookAgain([saved, justSaved], [], NOW, TODAY);
  deepStrictEqual(once.map((s) => s.recipe.title), ["Risotto"]);
  assertEquals(once[0].reason, "NEVER_COOKED");
  const cooked = Array.from({ length: 8 }, (_, i) => recipe(`Faite ${i}`, 1));
  const never = Array.from({ length: 5 }, (_, i) => recipe(`Jamais ${i}`, 0, 30));
  const result = cookAgain([...cooked, ...never], cooked.map((r) => state(r, 40)), NOW, TODAY, 6);
  assertEquals(result.length, 6);
  assertEquals(result.filter((s) => s.reason === "NEVER_COOKED").length, 2);
  const few = recipe("Curry", 1);
  const filled = cookAgain([few, ...never], [state(few, 40)], NOW, TODAY);
  assertEquals(filled.length, 6);
  assertEquals(filled[0].recipe.title, "Curry");
});

Deno.test("ce soir : même jour même ordre, recette vide ignorée", () => {
  const list = Array.from({ length: 10 }, (_, i) => recipe(`Recette ${i}`, 1));
  const states = list.map((r) => state(r, 30));
  deepStrictEqual(cookAgain(list, states, NOW, TODAY), cookAgain(list, states, NOW + 3_600_000, TODAY));
  const empty = { ...recipe("Vide", 1), hasContent: false };
  assertEquals(cookAgain([empty], [state(empty, 30)], NOW, TODAY).length, 0);
});

Deno.test("fiche : puces des étiquettes et des régimes, repliées", () => {
  const name = (f: string) => (f === "VEGETARIAN" ? "Végétarien" : f);
  const farine = ["250 g de farine de blé"];
  deepStrictEqual(tagChips(["végétarien"], ["VEGETARIAN", "GLUTEN_FREE"], farine, name), [{ text: "végétarien", diet: false }]);
  deepStrictEqual(tagChips([], ["VEGETARIAN"], farine, name), [{ text: "Végétarien", diet: true }]);
  deepStrictEqual([3, 6, 7].map(collapsedCount), [3, 6, 5]);
});

Deno.test("fiche : annuler retire les ajouts de l'IA et garde le reste", () => {
  const before = { tags: ["Dessert"], diet_flags: [], cuisine: null, difficulty: "EASY" };
  const after = { tags: ["dessert", "goûter"], diet_flags: ["VEGETARIAN"], cuisine: "française", difficulty: "EASY" };
  deepStrictEqual(withoutEnrichment({ ...after, tags: [...after.tags, "mamie"] }, before, after), {
    tags: ["dessert", "mamie"], diet_flags: [], cuisine: null, difficulty: "EASY",
  });
});

Deno.test("à faire : seules les épinglées, la dernière épinglée d'abord", () => {
  const [soup, tart, curry] = [recipe("Soupe"), recipe("Tarte"), recipe("Curry")];
  const pin = (r: R, at: string | null) => ({ recipe_id: r.id, pinned_at: at });
  // Dates de Postgres (+00:00) et du navigateur (Z) mélangées.
  const states = [pin(soup, "2027-01-01T10:00:00+00:00"), pin(tart, null), pin(curry, "2027-01-01T11:00:00.000Z")];
  deepStrictEqual(pinnedBoard([soup, tart, curry], states).map((r) => r.title), ["Curry", "Soupe"]);
});
