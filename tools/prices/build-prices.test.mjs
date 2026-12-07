// Tests hors ligne du script des prix : node --test tools/prices/
import { test } from "node:test";
import assert from "node:assert/strict";
import { convertInsee, guard, inseePrice, median, openPricesPrice, outputEntry, parseSdmx, unitPrice } from "./build-prices.mjs";

test("Insee : séries SDMX, mois seulement, moyenne des 3 derniers", () => {
  const xml = `<message><Series IDBANK="000641429" TITLE="Tomate"><Obs TIME_PERIOD="2026-07" OBS_VALUE="2.90"/>` +
    `<Obs TIME_PERIOD="2026-08" OBS_VALUE="3.00"/><Obs TIME_PERIOD="2026-09" OBS_VALUE="3.10"/>` +
    `<Obs TIME_PERIOD="2026-10" OBS_VALUE="3.20"/><Obs TIME_PERIOD="2025" OBS_VALUE="9"/></Series></message>`;
  const series = parseSdmx(xml);
  assert.equal(series["000641429"].length, 4);
  const p = inseePrice(series["000641429"], new Date("2026-12-07"));
  assert.equal(p.asOf, "2026-10");
  assert.ok(Math.abs(p.price - 3.1) < 1e-9);
});

test("Insee : série arrêtée (plus de 6 mois) écartée", () => {
  assert.equal(inseePrice([{ period: "2025-12", value: 2 }], new Date("2026-12-07")), null);
  assert.equal(inseePrice([], new Date()), null);
});

test("Insee : conversion pièce ↔ kilo", () => {
  assert.equal(convertInsee(0.3, "PIECE", { basis: "KG", pieceGrams: 60 }), 5);
  assert.equal(convertInsee(3, "KG", { basis: "KG" }), 3);
  assert.equal(convertInsee(3, "L", { basis: "KG" }), null);
});

const carrot = { basis: "KG", pieceGrams: 120 };
const price = (value, owner, extra = {}) => ({ price: value, price_per: "KILOGRAM", owner, date: "2026-11-02", ...extra });

test("Open Prices : prix au kilo, à la pièce, paquet ; remisés et bio exclus", () => {
  assert.equal(unitPrice(price(2, "a"), carrot), 2);
  assert.equal(unitPrice({ price: 0.24, price_per: "UNIT" }, carrot), 2);
  assert.equal(unitPrice({ price: 2.5, product: { product_quantity: 250 } }, { basis: "KG" }), 10);
  assert.equal(unitPrice(price(2, "a", { price_is_discounted: true }), carrot), null);
  assert.equal(unitPrice(price(2, "a", { labels_tags: ["en:organic"] }), carrot), null);
  assert.equal(unitPrice({ price: 2, product: {} }, { basis: "KG" }), null);
});

test("Open Prices : 8 prix de 3 contributeurs, plafond par contributeur, aberrants retirés, médiane", () => {
  const items = [
    ...[1.8, 1.9, 2.0, 2.1].map((v) => price(v, "a")),
    ...[2.0, 2.2, 9.9].map((v) => price(v, "b")),
    ...[1.9, 2.0].map((v) => price(v, "c")),
  ];
  const r = openPricesPrice(items, carrot);
  assert.equal(r.samples, 8, "9,90 € retiré");
  assert.equal(r.price, 2.0);
  assert.equal(r.asOf, "2026-11");
  assert.equal(openPricesPrice(items.slice(0, 7), carrot), null, "moins de 8 prix");
  assert.equal(openPricesPrice([...Array(10)].map((_, i) => price(2, i < 9 ? "a" : "b")), carrot), null, "2 contributeurs");
  assert.equal(median([3, 1, 2, 4]), 2.5);
});

test("garde-fous : prix disparus, écart ×2, --allow", () => {
  const previous = { items: [{ key: "a", price: 2 }, { key: "b", price: 3 }, { key: "c", price: 1 }, { key: "d", price: 4 }, { key: "e", price: 5 }] };
  const same = { items: previous.items };
  assert.deepEqual(guard(previous, same), []);
  assert.equal(guard(previous, { items: previous.items.slice(0, 3) }).length, 1, "3/5 < 80 %");
  const jump = { items: previous.items.map((i) => (i.key === "a" ? { ...i, price: 5 } : i)) };
  assert.equal(guard(previous, jump).length, 1);
  assert.deepEqual(guard(previous, jump, new Set(["a"])), []);
  assert.deepEqual(guard(null, same), []);
});

test("fichier produit : prix arrondi, sources, ingrédients non chiffrés", () => {
  const out = outputEntry({ key: "beurre", basis: "KG", densityGPerMl: 0.91 }, { source: "OPEN_PRICES", price: 9.8333, samples: 41, asOf: "2026-11" });
  assert.deepEqual(out, {
    key: "beurre", keywords: ["beurre"], exclude: [], basis: "KG", price: 9.83, densityGPerMl: 0.91,
    source: "OPEN_PRICES", confidence: "MEDIUM", samples: 41, asOf: "2026-11",
  });
  assert.deepEqual(outputEntry({ key: "sel", keywords: ["sel"], skip: true }), { key: "sel", keywords: ["sel"], exclude: [], skip: true });
});
