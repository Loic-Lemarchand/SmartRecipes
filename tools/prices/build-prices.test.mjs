// Tests hors ligne du script des prix : node --test tools/prices/
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  cachedWebPrice, chatPrompt, convertInsee, domainOf, importChatAnswers, parseChatAnswer, guard, inseePrice, median, openPricesPrice, outputEntry, parseSdmx, parseWebAnswer, unitPrice, webPrice, webPrompt,
} from "./build-prices.mjs";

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

test("recherche web : question sans donnée d'utilisateur, unité demandée", () => {
  const q = webPrompt({ key: "nori", keywords: ["nori", "algue nori"], basis: "PIECE", pieceGrams: 3 }, new Date("2026-12-07"));
  assert.match(q, /« nori »/);
  assert.match(q, /par pièce \(une pièce ≈ 3 g\)/);
  assert.match(q, /"unit": "PIECE"/);
  assert.match(q, /décembre 2026/);
});

test("recherche web : réponse JSON en bloc ou en texte libre", () => {
  assert.deepEqual(parseWebAnswer('Voici :\n```json\n{"price": 4.5, "unit": "KG"}\n```'), { price: 4.5, unit: "KG" });
  assert.deepEqual(parseWebAnswer('Prix : {"price": null} faute de source.'), { price: null });
  assert.equal(parseWebAnswer("pas de JSON"), null);
  assert.equal(parseWebAnswer(""), null);
});

test("recherche web : garde-fous (unité, bornes, fourchette, 2 sources)", () => {
  const cepe = { key: "cepe", basis: "KG" };
  const today = new Date("2026-12-07");
  const ok = webPrice({ price: 40, low: 25, high: 60, unit: "KG", product: "cèpes frais" }, cepe, ["a.fr", "b.fr", "a.fr"], today);
  assert.deepEqual(ok, { price: 40, low: 25, high: 60, basis: "KG", product: "cèpes frais", sources: ["a.fr", "b.fr"], asOf: "2026-12" });
  assert.match(webPrice({ price: null }, cepe, ["a", "b"]).rejected, /aucun prix/);
  assert.match(webPrice({ price: 40, unit: "L" }, cepe, ["a", "b"]).rejected, /unité/);
  assert.match(webPrice({ price: 900 }, cepe, ["a", "b"]).rejected, /bornes/);
  assert.match(webPrice({ price: 40, low: 10, high: 60 }, cepe, ["a", "b"]).rejected, /trop large/);
  assert.match(webPrice({ price: 40, low: 50, high: 60 }, cepe, ["a", "b"]).rejected, /incohérente/);
  assert.match(webPrice({ price: 40 }, cepe, ["a.fr"]).rejected, /1 source/);
});

test("recherche web : cache utilisé 12 mois, même unité, source WEB et confiance faible", () => {
  const entry = { key: "cepe", basis: "KG" };
  const cached = { price: 40, basis: "KG", asOf: "2026-06" };
  assert.deepEqual(cachedWebPrice(cached, entry, new Date("2026-12-07")), { source: "WEB", price: 40, asOf: "2026-06" });
  assert.equal(cachedWebPrice(cached, entry, new Date("2027-07-01")), null, "plus de 12 mois");
  assert.equal(cachedWebPrice(cached, { key: "cepe", basis: "PIECE" }, new Date("2026-12-07")), null);
  assert.equal(cachedWebPrice({ rejected: "x" }, entry), null);
  assert.equal(outputEntry(entry, { source: "WEB", price: 40, asOf: "2026-06" }).confidence, "LOW");
});

test("recherche par un chat : question, réponse en bloc JSON, garde-fous et domaines", () => {
  const mapping = [{ key: "cepe", basis: "KG" }, { key: "nori", basis: "PIECE", pieceGrams: 3 }, { key: "sel", skip: true }];
  const q = chatPrompt(mapping.slice(0, 2), new Date("2026-12-07"));
  assert.match(q, /- cepe : euros par kilo, unit "KG"/);
  assert.match(q, /- nori : euros par pièce \(une pièce ≈ 3 g\), unit "PIECE"/);
  const answer = parseChatAnswer('Voici :\n```json\n[{"key":"cepe","price":40,"low":30,"high":50,"unit":"KG",' +
    '"sources":["https://www.carrefour.fr/p/1","https://www.auchan.fr/x"]},' +
    '{"key":"nori","price":0.4,"low":0.3,"high":0.5,"unit":"PIECE","sources":["https://a.fr/1","https://a.fr/2"]},' +
    '{"key":"sel","price":1},{"key":"truffe","price":900}]\n```');
  const { accepted, lines } = importChatAnswers(answer, mapping, new Date("2026-12-07"));
  assert.deepEqual(Object.keys(accepted), ["cepe"]);
  assert.deepEqual(accepted.cepe.sources, ["carrefour.fr", "auchan.fr"]);
  assert.equal(accepted.cepe.via, "chat");
  assert.match(lines.join("\n"), /nori : écarté \(1 source/, "deux pages du même site = une source");
  assert.match(lines.join("\n"), /sel : ingrédient inconnu/);
  assert.equal(domainOf("https://www.e.leclerc/fp/1"), "e.leclerc");
  assert.throws(() => parseChatAnswer('{"price": 1}'));
});
