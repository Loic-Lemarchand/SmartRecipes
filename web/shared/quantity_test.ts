// Mêmes cas que QuantityParserTest (application).
import { ok as assertTrue, strictEqual as assertEquals } from "node:assert";
import { parseQuantity } from "./quantity.ts";

const near = (a: number | null, b: number, label: string) => assertTrue(a !== null && Math.abs(a - b) < 1e-6, `${label} : ${a}`);

Deno.test("QuantityParser : quantités et unités", () => {
  const cases: [string, number | null, string | null][] = [
    ["200 g de farine", 200, "G"], ["1,5 kg de sucre", 1.5, "KG"], ["1.5 l d'eau", 1.5, "L"], ["250 ml de lait", 250, "ML"],
    ["3 cl de rhum", 3, "CL"], ["30 g beurre", 30, "G"],
    ["1/2 cuillère à café de sel", 0.5, "TSP"], ["1 1/2 tasse de riz", 1.5, "CUP"], ["3/4 l de bouillon", 0.75, "L"],
    ["½ oignon", 0.5, null], ["¼ de litre de creme", 0.25, "L"], ["⅓ tasse de farine", 1 / 3, "CUP"],
    ["1½ cuillère à soupe d'huile", 1.5, "TBSP"],
    ["deux oeufs", 2, null], ["trois gousses d'ail", 3, "CLOVE"], ["une pincée de sel", 1, "PINCH"],
    ["one cup of flour", 1, "CUP"], ["two tablespoons of oil", 2, "TBSP"], ["a pinch of salt", 1, "PINCH"],
    ["demi citron", 0.5, null], ["half a lemon", 0.5, null], ["une douzaine d'oeufs", 12, null], ["a dozen eggs", 12, null],
    ["2 c. à c. de levure", 2, "TSP"], ["1 c. à s. de moutarde", 1, "TBSP"], ["3 cuillères à soupe de sucre", 3, "TBSP"],
    ["500 mg de safran", 500, "MG"], ["4 oz of butter", 4, "OZ"], ["1 lb de boeuf", 1, "LB"], ["2 tranches de pain", 2, "SLICE"],
    ["1 sachet de levure", 1, "PACKET"], ["1 botte de persil", 1, "BUNCH"], ["1 boîte de tomates", 1, "CAN"],
    ["2 gousses d'ail", 2, "CLOVE"], ["3 pièces", 3, "PIECE"], ["1 fl oz of vanilla", 1, "FL_OZ"], ["2 dl de vin", 2, "DL"],
    ["1 KG de pommes", 1, "KG"], ["200G chocolat", 200, "G"],
    ["sel selon le goût", null, null], ["poivre to taste", null, null], ["QS de farine", null, null],
    ["basilic frais", null, null], ["quelques feuilles de menthe", null, null],
  ];
  for (const [input, quantity, unit] of cases) {
    const r = parseQuantity(input);
    if (quantity === null) assertEquals(r.quantity, null, input);
    else near(r.quantity, quantity, input);
    assertEquals(r.unit, unit, input);
  }
});

Deno.test("QuantityParser : plages", () => {
  const cases: [string, number, number][] = [["2-3 oeufs", 2, 3], ["2 à 3 carottes", 2, 3], ["2 to 3 cups", 2, 3], ["4 à 5 pommes de terre", 4, 5]];
  for (const [input, low, high] of cases) {
    const r = parseQuantity(input);
    near(r.quantity, low, input);
    near(r.quantityMax, high, input);
  }
});

Deno.test("QuantityParser : nom et unité libre", () => {
  const farine = parseQuantity("250 g de farine");
  assertEquals(farine.name, "farine");
  const pots = parseQuantity("3 pots de farine");
  assertEquals(pots.customUnit, "pots");
  assertEquals(pots.name, "farine");
  assertEquals(parseQuantity("sel selon le goût").note, "sel selon le goût");
});
