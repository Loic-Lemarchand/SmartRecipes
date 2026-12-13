// Mêmes cas que CostEstimatorTest (module shared de l'application).
import { strictEqual as assertEquals, ok as assertTrue } from "node:assert";
import { normalizeIngredientName, type UnitCode } from "./ingredients.ts";
import { CostEstimator, type LineCost, PriceCatalog, type PricedIngredient } from "./pricing.ts";

const catalog = new PriceCatalog({
  version: "test",
  items: [
    { key: "tomate", keywords: ["tomate"], exclude: ["concentre de tomate"], basis: "KG", price: 3.0, pieceGrams: 120, source: "INSEE", asOf: "2026-10" },
    { key: "beurre", keywords: ["beurre"], exclude: ["beurre de cacahuete"], basis: "KG", price: 10.0, densityGPerMl: 0.9, source: "OPEN_PRICES" },
    { key: "lait", keywords: ["lait"], exclude: ["lait de coco"], basis: "L", price: 1.2 },
    { key: "oeuf", keywords: ["oeuf"], basis: "PIECE", price: 0.3, pieceGrams: 60 },
    { key: "ail", keywords: ["ail"], basis: "KG", price: 8.0 },
    { key: "sel", keywords: ["sel", "poivre", "eau"], skip: true },
  ],
});
const estimator = new CostEstimator(catalog);

const query = (name: string, quantity: number | null, unit: UnitCode | null, max: number | null = null, custom: string | null = null) =>
  ({ name, normalizedName: normalizeIngredientName(name), quantity, quantityMax: max, unit, customUnit: custom });

function cost(line: LineCost | undefined): number {
  if (!line || line.kind !== "ESTIMATED") throw new Error(`non estimé : ${line?.kind}`);
  return line.cost;
}
const near = (actual: number, expected: number, message?: string) =>
  assertTrue(Math.abs(actual - expected) < 1e-9, `${message ?? ""} ${actual} ≠ ${expected}`);

let next = 0;
const ingredient = (name: string, quantity: number | null, unit: UnitCode | null): PricedIngredient =>
  ({ id: `i${next++}`, name, normalized_name: normalizeIngredientName(name), quantity, unit });

Deno.test("masse, volume, pièces et densité", () => {
  near(cost(estimator.line(query("tomates", 500, "G"))), 1.5);
  near(cost(estimator.line(query("tomates", 2, null))), 0.72, "2 × 120 g");
  near(cost(estimator.line(query("lait", 50, "CL"))), 0.6);
  near(cost(estimator.line(query("beurre", 1, "TBSP"))), 0.135, "15 ml × 0,9");
  near(cost(estimator.line(query("œufs", 3, "PIECE"))), 0.9);
  near(cost(estimator.line(query("ail", 3, "CLOVE"))), 0.12, "3 × 5 g");
});

Deno.test("fourchette au milieu, unité hors catalogue, exclusions", () => {
  near(cost(estimator.line(query("tomates", 1, null, 2))), 0.54, "1,5 × 120 g");
  near(cost(estimator.line(query("lait", 1, null, null, "verre"))), 0.24);
  assertEquals(estimator.line(query("concentré de tomate", 1, "TBSP")).kind, "UNKNOWN");
  assertEquals(estimator.line(query("lait de coco", 20, "CL")).kind, "UNKNOWN");
});

Deno.test("apostrophe typographique et estimation web", () => {
  const web = new PriceCatalog({
    items: [
      { key: "huile d olive", keywords: ["huile d olive"], basis: "L", price: 9.0 },
      { key: "cepe", keywords: ["cepe"], basis: "KG", price: 40.0, source: "WEB", confidence: "LOW", asOf: "2026-12" },
    ],
  });
  assertEquals(web.find(normalizeIngredientName("huile d’olive"))?.key, "huile d olive");
  assertEquals(web.find(normalizeIngredientName("huile d'olive vierge"))?.key, "huile d olive");
  const line = new CostEstimator(web).line(query("cèpes", 200, "G"));
  near(cost(line), 8.0);
  assertEquals(line.kind === "ESTIMATED" && line.entry.source, "WEB");
});

Deno.test("inconnu, sans quantité ou non convertible, jamais d'erreur", () => {
  assertEquals(estimator.line(query("safran", 1, "G")).kind, "UNKNOWN");
  assertEquals(estimator.line(query("tomates", null, null)).kind, "UNKNOWN");
  assertEquals(estimator.line(query("lait", 2, "PIECE")).kind, "UNKNOWN");
  assertEquals(estimator.line(query("sel", 1, "PINCH")).kind, "SKIPPED");
});

Deno.test("recette : par portion, portions doublées, sel hors couverture", () => {
  const ingredients = [
    ingredient("tomates", 1000, "G"), ingredient("beurre", 50, "G"), ingredient("sel", null, null), ingredient("safran", 1, "G"),
  ];
  const four = estimator.recipe(4, ingredients, null);
  near(four.total, 3.5);
  near(four.perServing!, 0.875);
  assertEquals(four.estimated, 2);
  assertEquals(four.considered, 3);
  assertTrue(four.displayable, "2 sur 3 ≥ 60 %");
  near(estimator.recipe(4, ingredients, 8).total, 7.0);
  assertEquals([...four.sources].sort().join(","), "INSEE,OPEN_PRICES");
});

Deno.test("moins de 60 % estimés : rien à afficher", () => {
  const ingredients = [ingredient("tomates", 500, "G"), ingredient("safran", 1, "G"), ingredient("vanille", 1, "PIECE")];
  assertTrue(!estimator.recipe(2, ingredients, null).displayable);
  assertTrue(!new CostEstimator(PriceCatalog.EMPTY).recipe(2, ingredients, null).displayable);
});

Deno.test("prix de l'utilisateur prioritaire", () => {
  const line = new CostEstimator(catalog, { tomate: 5.0 }).line(query("tomates", 1, "KG"));
  near(cost(line), 5.0);
  assertEquals(line.kind === "ESTIMATED" && line.entry.source, "USER");
});

Deno.test("mes prix par rapport à la moyenne, sauf les prix saisis", () => {
  const dearer = new CostEstimator(catalog, { beurre: 20.0 }, 20);
  near(cost(dearer.line(query("tomates", 1, "KG"))), 3.6);
  near(cost(dearer.line(query("beurre", 50, "G"))), 1.0);
  near(cost(new CostEstimator(catalog, {}, -20).line(query("tomates", 1, "KG"))), 2.4);
  near(cost(new CostEstimator(catalog, {}, 500).line(query("tomates", 1, "KG"))), 4.5);
});

Deno.test("liste de courses : articles non cochés seulement", () => {
  const item = (id: string, name: string, quantity: number | null, unit: UnitCode | null, isChecked = false) =>
    ({ id, name, normalizedName: normalizeIngredientName(name), quantity, unit, isChecked });
  const estimate = estimator.shopping([item("a", "tomates", 1, "KG"), item("b", "lait", 1, "L", true), item("c", "safran", 1, null)]);
  near(estimate.total, 3.0);
  assertEquals(estimate.unknown, 1);
  assertEquals(estimate.perServing, null);
  const byItem = estimator.shoppingLines([item("k", "tomates", 1, "KG"), item("l", "lait", 1, "L", true)]);
  near(cost(byItem.get("k")), 3.0);
  assertTrue(!byItem.has("l"), "article coché : rien à chiffrer");
});

Deno.test("prix de chaque ligne, par identifiant", () => {
  const tomates = ingredient("tomates", 1000, "G");
  const sel = ingredient("sel", null, null);
  const lines = estimator.recipeLines(4, [tomates, sel], 8);
  near(cost(lines.get(tomates.id)), 6.0);
  assertEquals(lines.get(sel.id)?.kind, "SKIPPED");
});

Deno.test("catalogue de l'application : lu tel quel", async () => {
  const { readFile } = await import("node:fs/promises");
  const file = JSON.parse(await readFile(new URL("../../shared/src/main/resources/ingredient_prices_fr.json", import.meta.url), "utf8"));
  const real = new PriceCatalog(file);
  assertEquals(real.find(normalizeIngredientName("tomates cerises"))?.key, "tomate cerise");
  assertEquals(real.find(normalizeIngredientName("tomates"))?.key, "tomate");
});
