// Mêmes cas que DietRulesTest, CookAgainTest, IngredientDisplayTest et les tests de la bibliothèque.
import { deepStrictEqual, strictEqual as assertEquals } from "node:assert";
import {
  cleanTags, collapsedCount, contradicts, cookAgain, fold, haystack, matchesTags, matchesWords, normalizeTag, pinnedBoard, safeFlags,
  searchWords, sortRecipes, tagChips, tagKey, tagsByFrequency, tonightCandidates, totalMinutes, withoutEnrichment,
  type CookAgainRecipe, type RecipeState,
} from "./library.ts";
import { card } from "./community.ts";
import {
  communityCandidates, communityIdeas, communityRequest, communityRow, communityWeekCandidates, likedTitles, needsCommunityPick, needsPick,
  recentTitles, weekChoice, weekRequest, savedIdeas, type SavedTonight, suitsTonight, tagsGuarantee, tonightIdeas, tonightRequest,
} from "./tonight.ts";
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
type R = CookAgainRecipe;
const recipe = (title: string, cooked = 0, savedDaysAgo = 100, tags: string[] = [], minutes: number | null = null): R => ({
  id: `00000000-0000-4000-8000-${String(++n).padStart(12, "0")}`, title, cooked_count: cooked,
  created_at: new Date(NOW - savedDaysAgo * 86_400_000).toISOString(), hasContent: true,
  tags, ingredientNames: ["sel"], total_time: minutes, prep_time: null, cook_time: null,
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

Deno.test("ce soir : repas de fête seulement les soirs de fête", () => {
  const friday = "2027-01-15";
  const noel = "Assiette de Noël aux Saint-Jacques";
  assertEquals(suitsTonight(noel, ["plat", "poisson"], 60, friday), false);
  assertEquals(suitsTonight("Canard aux épices", ["plat", "canard", "fête"], 60, friday), false);
  assertEquals(suitsTonight("Canard aux épices", ["plat", "fête"], 300, "2026-12-24"), true);
  assertEquals(suitsTonight("Canard aux épices", ["plat", "fête"], 60, "2027-01-01"), false);
  assertEquals(suitsTonight("Noélie", ["plat"], 60, friday), true);
});

Deno.test("ce soir : un plat, de saison, faisable dans la soirée", () => {
  const monday = "2026-12-07";
  for (const tag of ["dessert", "goûter", "sauce", "boisson", "petit-déjeuner", "entrée"]) {
    assertEquals(suitsTonight("Recette", [tag, "rapide"], 20, monday), false, tag);
  }
  assertEquals(suitsTonight("Canard à l'orange", ["plat", "sauce"], 60, monday), true);
  assertEquals(suitsTonight("Velouté", ["soupe"], null, monday), true);
  assertEquals(suitsTonight("Cookies XXL", [], 30, monday), false);
  assertEquals(suitsTonight("Tomates farcies", ["plat", "été"], 50, monday), false);
  assertEquals(suitsTonight("Tomates farcies", ["plat", "été"], 50, "2026-07-06"), true);
  assertEquals(suitsTonight("Croziflette", ["plat", "hiver"], 50, "2026-07-06"), false);
  assertEquals(suitsTonight("Rôti", ["plat"], 120, monday), false);
  assertEquals(suitsTonight("Rôti", ["plat"], 120, "2026-12-12"), true);
  assertEquals(suitsTonight("Effiloché", ["plat"], 280, "2026-12-12"), false);
});

Deno.test("ce soir : copies d'un plat une seule fois, même celles d'un plat fait récemment", () => {
  const done = recipe("Curry", 1);
  const copy = recipe("curry");
  const twice = [recipe("Risotto"), recipe("Risotto")];
  const result = cookAgain([done, copy, ...twice], [state(done, 3)], NOW, TODAY);
  deepStrictEqual(result.map((s) => s.recipe.title), ["Risotto"]);
});

Deno.test("ce soir : ingrédient principal varié, régimes du foyer respectés", () => {
  const pasta = [1, 2, 3, 4].map((i) => recipe(`Pâtes ${i}`, 3, 100, ["plat", "pâtes"]));
  const fish = recipe("Cabillaud", 1, 100, ["plat", "poisson"]);
  const all = [...pasta, fish];
  const states = all.map((r) => state(r, 40));
  assertEquals(cookAgain(all, states, NOW, TODAY, 2).some((s) => s.recipe.title === "Cabillaud"), true);
  const ham = { ...recipe("Endives au jambon", 1), ingredientNames: ["jambon"] };
  assertEquals(cookAgain([ham], [state(ham, 40)], NOW, TODAY, 6, ["PORK_FREE"]).length, 0);
});

const community = (title: string, tags: string[], minutes = 40) =>
  card({ family_id: `f-${title}`, variant_id: `v-${title}`, title, tags, total_time: minutes });

Deno.test("ce soir : Communauté, plats seulement, pas ceux que j'ai déjà, régimes garantis", () => {
  const cards = [
    community("Butter Chicken", ["plat", "poulet"]),
    community("Spaghetti à l'ail", ["plat", "pâtes", "végétarien"]),
    community("Cake aux olives", ["apéritif"]),
    community("Sans type", []),
    community("Velouté de fête", ["soupe", "fête"]),
  ];
  const titles = (c: { title: string }[]) => c.map((x) => x.title);
  deepStrictEqual(titles(communityCandidates(cards, ["butter chicken"], [], TODAY)), ["Spaghetti à l'ail"]);
  deepStrictEqual(titles(communityCandidates(cards, [], ["VEGETARIAN"], TODAY)), ["Spaghetti à l'ail"]);
  assertEquals(tagsGuarantee(["végan"], ["LACTOSE_FREE", "PORK_FREE"]), true);
  assertEquals(tagsGuarantee(["végan"], ["NUT_FREE"]), false);
});

Deno.test("ce soir : choix de l'IA gardé pour la journée, puis les règles s'il n'en reste pas assez", () => {
  const mine = ["Curry", "Dahl", "Tacos"].map((t) => recipe(t, 1, 100, ["plat"]));
  const states = mine.map((r) => state(r, 40));
  const candidates = tonightCandidates(mine, states, NOW, TODAY);
  const cards = [community("Gratin de chou-fleur", ["plat"])];
  const request = tonightRequest(TODAY, candidates, new Map([[candidates[0].recipe.id, 5]]), cards, ["Chili"], "fr", totalMinutes);
  deepStrictEqual(request.candidates.map((c) => c.ref), ["m0", "m1", "m2", "c0"]);
  assertEquals((request.candidates[0] as { rating?: number }).rating, 5);
  const ideas = savedIdeas(
    [{ ref: "c0", reason: "De saison" }, { ref: "m1", reason: "Vite fait" }, { ref: "m0", reason: "Favori" }, { ref: "m9", reason: "?" }],
    candidates, cards,
  );
  assertEquals(ideas.length, 3);
  const saved: SavedTonight = { day: TODAY, user: "u", locale: "fr", at: NOW, ideas };
  const rules = cookAgain(mine, states, NOW, TODAY);
  const show = (s: SavedTonight | null, day = TODAY, user = "u", own: string[] = []) =>
    tonightIdeas(s, day, user, candidates, rules, own, []).map((i) => [i.suggestion?.recipe.title ?? i.card?.title, i.reason]);
  deepStrictEqual(show(saved).map((i) => i[1]), ["De saison", "Vite fait", "Favori"]);
  // Autre jour, autre compte, ou recette de la Communauté ajoutée entre-temps (il n'en reste que deux) : les règles.
  for (const other of [show(saved, "2026-12-08"), show(saved, TODAY, "v"), show(saved, TODAY, "u", ["Gratin de chou-fleur"]), show(null)]) {
    deepStrictEqual(other.map((i) => i[1]), [null, null, null]);
  }
  assertEquals(needsPick(saved, TODAY, "u", "fr", NOW), false);
  assertEquals(needsPick(saved, "2026-12-08", "u", "fr", NOW), true);
  const failed = { ...saved, ideas: [] };
  assertEquals(needsPick(failed, TODAY, "u", "fr", NOW + 60_000), false);
  assertEquals(needsPick(failed, TODAY, "u", "fr", NOW + 3_600_000), true);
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

Deno.test("Communauté : deux rangées choisies par l'IA, une fois par semaine", () => {
  const monday = "2027-01-11";
  const dish = (variant_id: string, title: string, tags: string[]) => card({ variant_id, title, tags, total_time: 40 });
  const cards = [
    dish("v0", "Dahl", ["plat", "végétarien"]), dish("v1", "Brownie", ["dessert", "végétarien"]),
    dish("v2", "Chapon de Noël", ["plat"]), dish("v3", "Gaspacho", ["soupe", "été"]),
    dish("v4", "Gratin", ["plat", "végétarien"]), dish("v5", "gratin", ["plat"]),
  ];
  const candidates = communityWeekCandidates(cards, ["Dahl"], [], monday);
  deepStrictEqual(candidates.map((c) => c.title), ["Brownie", "Gratin", "Dahl"]);
  assertEquals(communityWeekCandidates(cards, [], [], "2026-12-21").some((c) => c.title === "Chapon de Noël"), true);
  assertEquals(communityWeekCandidates(cards, [], ["VEGAN"], monday).length, 0);
  const request = communityRequest(candidates, ["Dahl"], ["Dahl"], [], monday, "fr");
  deepStrictEqual(request.candidates.map((c) => c.owned), [false, false, true]);
  const picks = [
    { ref: "c0", reason: "Gourmand", slot: "you" }, { ref: "c0", reason: "Dessert", slot: "week" },
    { ref: "c1", reason: "Réconfortant", slot: "week" }, { ref: "c9", reason: "?", slot: "week" },
  ];
  const saved = {
    week: monday, user: "u", locale: "fr", at: 0,
    forYou: communityRow(picks, "you", candidates, monday), thisWeek: communityRow(picks, "week", candidates, monday),
  };
  deepStrictEqual(communityIdeas(saved.forYou, cards).map((i) => [i.card.title, i.reason]), [["Brownie", "Gourmand"]]);
  deepStrictEqual(communityIdeas(saved.thisWeek, cards).map((i) => [i.card.title, i.reason]), [["Gratin", "Réconfortant"]]);
  deepStrictEqual(communityIdeas(saved.forYou, []), []);
  assertEquals(needsCommunityPick(saved, monday, "u", "fr", 9e9), false);
  assertEquals(needsCommunityPick(saved, "2027-01-18", "u", "fr", 0), true);
  assertEquals(needsCommunityPick({ ...saved, forYou: [], thisWeek: [] }, monday, "u", "fr", 60_000), false);
  assertEquals(needsCommunityPick({ ...saved, forYou: [], thisWeek: [] }, monday, "u", "fr", 3_600_000), true);
});

Deno.test("planning : demande à l'IA et choix par jour, habitudes", () => {
  const now = Date.parse("2027-01-11T10:00:00Z");
  const recipes = ["A", "B", "C"].map((id, i) => ({ id, title: `Plat ${id}`, tags: ["plat"], cooked_count: i, created_at: "2026-01-01" }));
  const states = [
    { recipe_id: "B", is_favorite: true, personal_rating: 5, last_cooked_at: "2027-01-09T19:00:00Z" },
    { recipe_id: "C", is_favorite: false, personal_rating: null, last_cooked_at: "2026-11-01T19:00:00Z" },
  ];
  deepStrictEqual(recentTitles(recipes, states, now), ["Plat B"]);
  deepStrictEqual(likedTitles(recipes, states), ["Plat B", "Plat C", "Plat A"]);
  const days = ["2027-01-11", "2027-01-12"];
  const request = weekRequest({
    today: days[0], days, planned: [{ day: "2027-01-13", title: " Saumon " }, { day: "2027-01-14", title: "" }], fridge: ["poireaux"],
    candidates: recipes, states, cookedCounts: new Map([["B", 3]]), recent: [], locale: "fr", now,
  });
  deepStrictEqual(request.planned, [{ day: "2027-01-13", title: "Saumon" }]);
  const b = request.candidates[1];
  deepStrictEqual([b.ref, b.favorite, b.rating, b.cooked_count, b.days_since_cooked], ["m1", true, 5, 3, 1]);
  const picks = [{ ref: "m1", reason: "", slot: days[0] }, { ref: "m0", reason: "", slot: "2027-02-01" }, { ref: "x", reason: "", slot: days[1] }];
  deepStrictEqual([...weekChoice(picks, recipes, days)], [[days[0], "B"]]);
});
