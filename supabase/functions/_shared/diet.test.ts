// Garde-fou des régimes (2026-11-09) : un régime contredit par un ingrédient est retiré.
import { assertEquals } from "std/assert";
import { safeDietFlags, safeDietTags } from "./diet.ts";

const QUICHE = ["1 pâte brisée", "200 g de lardons fumés", "3 œufs", "20 cl de crème fraîche", "100 g de gruyère râpé"];

Deno.test("quiche aux lardons : ni sans porc, ni végétarienne, ni sans gluten, ni sans lactose", () => {
  const all = ["PORK_FREE", "VEGETARIAN", "VEGAN", "GLUTEN_FREE", "LACTOSE_FREE", "NUT_FREE"];
  assertEquals(safeDietFlags(all, QUICHE), ["NUT_FREE"]);
  assertEquals(safeDietTags(["plat", "sans porc", "Végétarien", "française"], QUICHE), ["plat", "française"]);
});

Deno.test("faux amis : lait de coco, noix de muscade, farine de riz ne contredisent rien", () => {
  const curry = ["400 ml de lait de coco", "1 pincée de noix de muscade", "50 g de farine de riz", "200 g de pois chiches"];
  assertEquals(safeDietFlags(["VEGAN", "LACTOSE_FREE", "NUT_FREE", "GLUTEN_FREE"], curry), ["VEGAN", "LACTOSE_FREE", "NUT_FREE", "GLUTEN_FREE"]);
});

Deno.test("pluriels et noms composés", () => {
  assertEquals(safeDietFlags(["NUT_FREE"], ["20 noix de cajou"]), []);
  assertEquals(safeDietFlags(["VEGETARIAN"], ["500 g d'escalope de poulet"]), []);
  assertEquals(safeDietFlags(["VEGAN"], ["2 oeufs"]), []);
  assertEquals(safeDietFlags(["PORK_FREE", "VEGETARIAN"], ["4 gousses d'ail", "1 oignon"]), ["PORK_FREE", "VEGETARIAN"]);
});
