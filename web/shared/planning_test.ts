// Mêmes cas que WeekPlannerTest, FridgeMatcherTest, SyncPlanShoppingTest, WeekNutritionTest et
// BatchCookingTest (application), plus l'identifiant de semaine (UUID.nameUUIDFromBytes).
import { deepStrictEqual, ok as assertTrue, strictEqual as assertEquals } from "node:assert";
import { readFile } from "node:fs/promises";
import { md5, nameUuid, planWeekId } from "./ids.ts";
import { makeAisleClassifier, normalizeIngredientName, type UnitCode } from "./ingredients.ts";
import {
  addDays, batchPhase, batchPlan, type BatchRecipe, EMPTY_CONTRIBUTION, javaHash, matchFridge, nutrientStatus, NUTRIENT_RANGES,
  planContribution, type PlanContribution, type PlanListItem, type PlannerRecipe, planShoppingChanges, proposeWeek, weekCandidates, weekNutrition,
} from "./planning.ts";
import { mergeSelections, type Selection } from "./shopping.ts";

let counter = 0;
const id = () => `id-${++counter}`;

// --- WeekPlanner ---
const now = new Date("2026-12-07T10:00:00Z");
const week = Array.from({ length: 7 }, (_, i) => addDays("2026-12-07", i));
const recipe = (title: string, tags: string[] = [], ingredients = ["sel"], minutes: number | null = null): PlannerRecipe => ({
  minutes, id: crypto.randomUUID(), title, tags, hasSteps: true, ingredients: ingredients.map((name) => ({ id: id(), name })),
});
const favorite = (r: PlannerRecipe) => ({ recipe_id: r.id, is_favorite: true, personal_rating: null, last_cooked_at: null });
const plan = (library: PlannerRecipe[], o: { states?: ReturnType<typeof favorite>[]; fridge?: string[]; household?: ("PORK_FREE")[]; days?: string[] } = {}) =>
  proposeWeek({
    library, states: o.states ?? [], fridge: o.fridge ?? [], household: o.household ?? [], emptyDays: o.days ?? week,
    previousDay: () => null, now, today: "2026-12-07",
  });

Deno.test("WeekPlanner : chaque jour vide reçoit un plat différent", () => {
  const result = plan(Array.from({ length: 10 }, (_, i) => recipe(`Plat ${i + 1}`)));
  deepStrictEqual([...result.keys()], week);
  assertEquals(new Set([...result.values()].map((r) => r.id)).size, 7);
});

Deno.test("WeekPlanner : desserts, sauces et régimes contredits écartés", () => {
  const gateau = recipe("Gâteau", ["dessert"]);
  const quiche = recipe("Quiche lorraine", [], ["200 g de lardons"]);
  const curry = recipe("Curry de légumes", [], ["pois chiches"]);
  deepStrictEqual([...plan([gateau, quiche, curry], { household: ["PORK_FREE"] }).values()].map((r) => r.title), ["Curry de légumes"]);
});

Deno.test("WeekPlanner : plat de fête écarté, plat long gardé pour le week-end, copies une seule fois", () => {
  const stew = recipe("Bourguignon", ["plat"], ["bœuf"], 140);
  const result = plan([recipe("Curry", ["plat"]), recipe("Curry", ["plat"]), recipe("Assiette de Noël", ["plat", "fête"]), stew]);
  deepStrictEqual([...result.values()].map((r) => r.title), ["Curry", "Bourguignon"]);
  assertEquals([...result.keys()][1] >= "2026-12-11", true);
});

Deno.test("WeekPlanner : choix de l'IA gardé s'il convient, les règles complètent", () => {
  const dishes = [1, 2, 3, 4].map((n) => recipe(`Plat ${n}`));
  const stew = recipe("Bourguignon", ["plat"], ["bœuf"], 140);
  const days = week.slice(0, 3);
  const o = { library: [...dishes, stew], states: [], fridge: [], household: [], emptyDays: days, now, today: days[0], planned: ["plat 1"] };
  const result = proposeWeek({ ...o, previousDay: () => null, chosen: new Map([[days[0], stew.id], [days[1], dishes[2].id]]) });
  deepStrictEqual([...result.keys()], days);
  assertEquals(result.get(days[1])?.id, dishes[2].id);
  deepStrictEqual(new Set([...result.values()].map((r) => r.title)), new Set(["Plat 2", "Plat 3", "Plat 4"]));
  deepStrictEqual(new Set(weekCandidates(o).map((r) => r.title)), new Set(["Plat 2", "Plat 3", "Plat 4"]));
});

Deno.test("WeekPlanner : favoris et frigo passent devant", () => {
  const plain = Array.from({ length: 5 }, (_, i) => recipe(`Plat ${i + 1}`));
  const loved = recipe("Lasagnes");
  const fromFridge = recipe("Omelette", [], ["œufs", "fromage"]);
  const result = plan([...plain, loved, fromFridge], { states: [favorite(loved)], fridge: ["œufs", "fromage"], days: week.slice(0, 2) });
  deepStrictEqual(new Set([...result.values()].map((r) => r.title)), new Set(["Lasagnes", "Omelette"]));
});

Deno.test("WeekPlanner : pas deux fois le même ingrédient principal de suite", () => {
  const chicken = [1, 2, 3].map((i) => recipe(`Poulet ${i}`, ["poulet"]));
  const fish = recipe("Saumon", ["poisson"]);
  const tags = [...plan([...chicken, fish], { states: chicken.map(favorite), days: week.slice(0, 2) }).values()].map((r) => r.tags[0]);
  assertTrue(tags.includes("poisson"));
  assertTrue(tags[0] !== tags[1]);
});

Deno.test("WeekPlanner : bibliothèque vide, rien à proposer", () => {
  assertEquals(plan([]).size, 0);
});

Deno.test("String.hashCode de Java et jours", () => {
  assertEquals(javaHash(""), 0);
  assertEquals(javaHash("hello"), 99162322);
  assertEquals(javaHash("2026-12-07abcdefghijklmnop"), javaHash("2026-12-07abcdefghijklmnop"));
  assertEquals(addDays("2026-12-31", 1), "2027-01-01");
  assertEquals(addDays("2026-03-30", -1), "2026-03-29");
});

// --- FridgeMatcher ---
const fridgeRecipe = (...names: string[]) => ({
  id: crypto.randomUUID(), ingredients: names.map((name) => ({ id: id(), name, normalized_name: normalizeIngredientName(name) })),
});

Deno.test("Mon frigo : correspondances, tri, ingrédients de base, placard", () => {
  const omelette = fridgeRecipe("oeuf", "beurre");
  const salade = fridgeRecipe("concombre", "feta");
  deepStrictEqual(matchFridge([omelette, salade], ["oeufs"]).map((m) => m.recipeId), [omelette.id]);
  const a = fridgeRecipe("oeuf", "farine", "lait");
  const b = fridgeRecipe("oeuf", "sucre");
  assertEquals(matchFridge([a, b], ["oeuf"])[0].recipeId, b.id);
  const base = matchFridge([fridgeRecipe("sel", "poivre", "eau")], []);
  assertEquals(base.length, 1);
  assertEquals(base[0].missingCount, 0);
  const pates = matchFridge([fridgeRecipe("pate", "parmesan")], ["parmesan"], ["pates"])[0];
  assertTrue(pates.missingCount === 0 || pates.matchedCount >= 1);
});

// --- PlanShopping (SyncPlanShoppingTest) ---
const classify = makeAisleClassifier(JSON.parse(
  await readFile(new URL("../../shared/src/main/resources/aisles_fr_en.json", import.meta.url), "utf8"),
) as Record<string, string[]>);
const ingredient = (name: string, quantity: number | null, unit: UnitCode | null) =>
  ({ id: id(), name, normalized_name: normalizeIngredientName(name), quantity, unit, note: null });
const crepes = { id: "crepes", servings: 4, ingredients: [ingredient("farine", 250, "G"), ingredient("oeuf", 4, "PIECE"), ingredient("sel", null, null)] };
const gateau = { id: "gateau", servings: 6, ingredients: [ingredient("farine", 200, "G")] };
const sel = (r: typeof crepes, servings: number): Selection => ({ recipeId: r.id, recipeServings: r.servings, ingredients: r.ingredients, servings });

/** Liste en mémoire, synchronisée comme SyncPlanShopping. */
class FakeList {
  items: PlanListItem[] = [];
  sync(previous: PlanContribution, selections: Selection[]): PlanContribution {
    const target = mergeSelections(selections, classify);
    const changes = planShoppingChanges(this.items, previous, target, id);
    this.items = this.items.filter((i) => !changes.delete.includes(i.id));
    for (const s of changes.save) this.items = this.items.map((i) => (i.id === s.id ? s : i));
    for (const c of changes.create) {
      this.items.push({ id: c.id, name: c.name, normalizedName: c.normalizedName, quantity: c.quantity, unit: c.unit, isChecked: false, isManual: false, sourceRecipeIds: c.sourceRecipeIds });
    }
    return planContribution(target);
  }
  named(name: string) {
    return this.items.filter((i) => i.normalizedName === name);
  }
}

Deno.test("Planning → liste : première synchro, relance sans doublon, portions suivies", () => {
  const list = new FakeList();
  const first = list.sync(EMPTY_CONTRIBUTION, [sel(crepes, 4)]);
  assertEquals(list.named("farine")[0].quantity, 250);
  assertEquals(list.named("oeuf")[0].quantity, 4);
  assertEquals(list.named("sel").length, 1);
  list.sync(first, [sel(crepes, 4)]);
  assertEquals(list.named("farine").length, 1);
  assertEquals(list.named("farine")[0].quantity, 250);
  assertEquals(list.named("sel").length, 1);
  list.sync(first, [sel(crepes, 8)]);
  assertEquals(list.named("farine")[0].quantity, 500);
  assertEquals(list.named("oeuf")[0].quantity, 8);
});

Deno.test("Planning → liste : repas retiré, ses ingrédients partent", () => {
  const list = new FakeList();
  const both = list.sync(EMPTY_CONTRIBUTION, [sel(crepes, 4), sel(gateau, 6)]);
  assertEquals(list.named("farine")[0].quantity, 450);
  list.sync(both, [sel(gateau, 6)]);
  assertEquals(list.named("farine")[0].quantity, 200);
  assertEquals(list.named("oeuf").length, 0);
  assertEquals(list.named("sel").length, 0);
});

Deno.test("Planning → liste : article coché gardé, seul le complément est ajouté ; moins après achat, rien ne change", () => {
  const list = new FakeList();
  const first = list.sync(EMPTY_CONTRIBUTION, [sel(crepes, 4)]);
  list.items = list.items.map((i) => (i.normalizedName === "farine" ? { ...i, isChecked: true } : i));
  list.sync(first, [sel(crepes, 6)]);
  const lines = list.named("farine").sort((a, b) => Number(a.isChecked) - Number(b.isChecked));
  assertEquals(lines.length, 2);
  assertEquals(lines[0].quantity, 125);
  assertEquals(lines[1].quantity, 250);

  const other = new FakeList();
  const again = other.sync(EMPTY_CONTRIBUTION, [sel(crepes, 4)]);
  other.items = other.items.map((i) => (i.normalizedName === "farine" ? { ...i, isChecked: true } : i));
  other.sync(again, [sel(crepes, 2)]);
  assertEquals(other.named("farine").length, 1);
  assertEquals(other.named("farine")[0].quantity, 250);
});

Deno.test("Planning → liste : article saisi à la main jamais touché ; ancienne clé réparée", () => {
  const list = new FakeList();
  const manual: PlanListItem = { id: "manuel", name: "farine", normalizedName: "farine", quantity: 300, unit: "G", isChecked: false, isManual: true, sourceRecipeIds: [] };
  list.items.push(manual);
  const first = list.sync(EMPTY_CONTRIBUTION, [sel(crepes, 4)]);
  list.sync(first, []);
  deepStrictEqual(list.named("farine"), [manual]);

  const poelee = { id: "poelee", servings: 2, ingredients: [ingredient("champignons de Paris", 200, "G")] };
  const other = new FakeList();
  const stored = other.sync(EMPTY_CONTRIBUTION, [sel(poelee as typeof crepes, 2)]);
  const legacy = { ...stored, amounts: Object.fromEntries(Object.entries(stored.amounts).map(([k, v]) => [k.replace("paris", "pari"), v])) };
  other.sync(legacy, [sel(poelee as typeof crepes, 2)]);
  assertEquals(other.named("champignon de paris").length, 1);
  assertEquals(other.named("champignon de paris")[0].quantity, 200);
});

// --- WeekNutrition ---
const est = (kcal: number, protein_g: number, carbs_g: number, fat_g: number) => ({ kcal, protein_g, carbs_g, fat_g, fiber_g: 5 });

Deno.test("Nutrition de la semaine : somme par personne et part de l'énergie", () => {
  const w = weekNutrition([est(600, 30, 60, 25), est(500, 20, 70, 15), null])!;
  assertEquals(w.counted, 2);
  assertEquals(w.planned, 3);
  assertEquals(w.kcal, 1100);
  assertEquals(w.proteinPct, 19);
  assertEquals(w.carbsPct, 48);
  assertEquals(w.fatPct, 33);
  assertEquals(nutrientStatus(w.proteinPct, NUTRIENT_RANGES.protein), "OK");
  assertEquals(nutrientStatus(w.fatPct, NUTRIENT_RANGES.fat), "LOW");
  assertEquals(w.fiberG, 10);
  assertEquals(weekNutrition([null, null]), null);
  assertEquals(weekNutrition([]), null);
});

// --- BatchCooking ---
const batch = (title: string, ...steps: string[]): BatchRecipe => ({
  id: crypto.randomUUID(), title, steps: steps.map((text, position) => ({ position, text, timer_seconds: null })),
});
const ratatouille = batch("Ratatouille", "Laver et couper les légumes en dés.", "Faire revenir les oignons 5 min.",
  "Ajouter le reste et laisser mijoter 45 min.", "Conserver en boîte au réfrigérateur.");
const gratin = batch("Gratin", "Préchauffer le four à 180 °C.", "Éplucher les pommes de terre.", "Enfourner 60 min.", "Laisser tiédir et servir.");
const riz = batch("Riz", "Rincer le riz.", "Cuire 12 min dans l'eau bouillante.");

Deno.test("Batch cooking : phases reconnues", () => {
  assertEquals(batchPhase("Préchauffez le four à 200 °C", null), "PREHEAT");
  assertEquals(batchPhase("Émincer les oignons", null), "PREP");
  assertEquals(batchPhase("Laisser mijoter", null), "LONG_COOK");
  assertEquals(batchPhase("Laisser reposer", 30 * 60), "LONG_COOK");
  assertEquals(batchPhase("Faire dorer le poulet", null), "COOK");
  assertEquals(batchPhase("Conserver au frigo 3 jours", null), "STORE");
  assertEquals(batchPhase("Servir chaud", null), "ASSEMBLE");
});

Deno.test("Batch cooking : ordre de la séance, ordre de chaque recette, un seul préchauffage", () => {
  const p = batchPlan([ratatouille, gratin, riz]);
  deepStrictEqual(p.map((s) => s.text), [
    "Préchauffer le four à 180 °C.", "Laver et couper les légumes en dés.", "Éplucher les pommes de terre.", "Rincer le riz.",
    "Enfourner 60 min.", "Faire revenir les oignons 5 min.", "Ajouter le reste et laisser mijoter 45 min.",
    "Cuire 12 min dans l'eau bouillante.", "Laisser tiédir et servir.", "Conserver en boîte au réfrigérateur.",
  ]);
  for (const r of [ratatouille, gratin, riz]) {
    const order = p.filter((s) => s.recipe.id === r.id && s.phase !== "PREHEAT").map((s) => s.stepIndex);
    deepStrictEqual(order, [...order].sort((a, b) => a - b));
  }
  const a = batch("A", "Préchauffer le four à 180 °C.", "Enfourner 20 min.");
  const b = batch("B", "Préchauffer le four à 200 °C.", "Enfourner 30 min.");
  const two = batchPlan([a, b]);
  assertEquals(two.filter((s) => s.phase === "PREHEAT").length, 1);
  assertEquals(two[0].phase, "PREHEAT");
});

// --- Identifiant de semaine (même valeur que UUID.nameUUIDFromBytes, calculée avec Python) ---
Deno.test("Identifiant de semaine identique à l'application", () => {
  const hex = (b: Uint8Array) => [...b].map((x) => x.toString(16).padStart(2, "0")).join("");
  assertEquals(hex(md5(new TextEncoder().encode(""))), "d41d8cd98f00b204e9800998ecf8427e");
  assertEquals(hex(md5(new TextEncoder().encode("é".repeat(100)))), "79bbe93f2c285420f1df88f98c509608");
  assertEquals(nameUuid(""), "d41d8cd9-8f00-3204-a980-0998ecf8427e");
  assertEquals(planWeekId(null, "22222222-2222-4222-8222-222222222222", "2026-12-07"), "dd6f2a5c-e796-3116-b881-d0ae61fd28c5");
});
