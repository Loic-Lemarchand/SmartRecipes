// Mêmes cas que ShoppingUseCasesTest (saisie à la main, modifier), ShoppingGroupingTest (ordre des
// rayons) et PlainTextShareTest (texte de la liste) de l'application.
import { deepStrictEqual, strictEqual as assertEquals } from "node:assert";
import { AISLES, normalizeIngredientName } from "./ingredients.ts";
import { applyTidy, completeOrder, editText, itemLine, manualEntry, moveAisle, shoppingText, type TidyItem } from "./listing.ts";

Deno.test("un article manuel sépare quantité, unité et nom", () => {
  const citrons = manualEntry("2 citrons")!;
  assertEquals(citrons.name, "citrons");
  assertEquals(citrons.quantity, 2);
  const farine = manualEntry("500 g de farine")!;
  assertEquals(farine.name, "farine");
  assertEquals(farine.unit, "G");
  // Unité hors catalogue : la saisie reste entière.
  const yaourts = manualEntry("2 pots de yaourt")!;
  assertEquals(yaourts.name, "2 pots de yaourt");
  assertEquals(yaourts.quantity, null);
});

Deno.test("un article manuel vide est ignoré", () => {
  assertEquals(manualEntry("   "), null);
});

Deno.test("modifier un article : texte proposé relu à l'identique", () => {
  assertEquals(editText(manualEntry("200 g de farine")!), "200 g farine");
  for (const text of ["2 citrons", "500 g de farine", "1,5 kg de pommes", "2 pots de yaourt", "sel"]) {
    const item = manualEntry(text)!;
    const again = manualEntry(editText(item))!;
    assertEquals(again.name, item.name, text);
    assertEquals(again.quantity, item.quantity, text);
    assertEquals(again.unit, item.unit, text);
  }
});

Deno.test("déplacer un rayon d'une place, sans sortir de la liste", () => {
  const order = [...AISLES];
  assertEquals(moveAisle(order, "DAIRY", -1)[1], "DAIRY");
  deepStrictEqual(moveAisle(order, "PRODUCE", -1), order);
  deepStrictEqual(moveAisle(order, "OTHER", 1), order);
  deepStrictEqual(completeOrder(["PRODUCE", "PRODUCE"]), order);
  deepStrictEqual(completeOrder(["OTHER", "INCONNU"])[0], "OTHER");
  assertEquals(completeOrder(["OTHER"]).length, AISLES.length);
});

Deno.test("texte de la liste partagée", () => {
  const text = shoppingText("Courses", [["Fruits et légumes", [itemLine("2", "citrons", null)]], ["Surgelés", []]]);
  deepStrictEqual(text?.split("\n"), ["Courses", "", "Fruits et légumes", "- 2 citrons"]);
  assertEquals(shoppingText("Courses", []), null);
  assertEquals(itemLine("", " sel ", " fin "), "sel fin");
});

// Mêmes cas que TidyShoppingListTest.
const tidyItem = (id: string, name: string, quantity: number | null, unit: string | null, recipe: string): TidyItem => ({
  id, name, normalized_key: normalizeIngredientName(name), quantity, unit, aisle: "OTHER", note: null, source_recipe_ids: [recipe],
});

Deno.test("ranger : un groupe garde le premier article, met à jour son nom et supprime les autres", () => {
  const g1 = tidyItem("g1", "gingembre (pelé et émincé)", 14, "G", "r1");
  const g2 = tidyItem("g2", "gingembre frais (pelé et finement râpé)", 14, "G", "r2");
  const ail = tidyItem("a", "d'ail écrasées et grossièrement haché", 4, "CLOVE", "r1");
  const { save, remove } = applyTidy([g1, g2, ail], [
    { ids: ["g1", "g2"], name: "Gingembre frais", quantity: 28, unit: "G", aisle: "PRODUCE", note: null },
    { ids: ["a"], name: "Ail", quantity: 4, unit: "CLOVE", aisle: "PRODUCE", note: null },
  ]);
  deepStrictEqual(remove, ["g2"]);
  const ginger = save.find((i) => i.id === "g1")!;
  assertEquals(ginger.name, "Gingembre frais");
  assertEquals(ginger.normalized_key.slice(0, 14), "gingembre frai");
  assertEquals(ginger.quantity, 28);
  assertEquals(ginger.aisle, "PRODUCE");
  deepStrictEqual(ginger.source_recipe_ids, ["r1", "r2"]);
  assertEquals(save.find((i) => i.id === "a")!.name, "Ail");
});

Deno.test("ranger : un article déjà propre n'est pas réécrit, un id inconnu est ignoré", () => {
  const clean = { ...tidyItem("l", "Lait", 500, "ML", "r1"), aisle: "DAIRY" as const };
  const same = applyTidy([clean], [{ ids: ["l"], name: "Lait", quantity: 500, unit: "ML", aisle: "DAIRY", note: null }]);
  deepStrictEqual(same, { save: [], remove: [] });
  const ghost = applyTidy([tidyItem("s", "Sel", null, null, "r1")], [
    { ids: ["inconnu"], name: "Fantôme", quantity: 1, unit: null, aisle: "OTHER", note: null },
  ]);
  deepStrictEqual(ghost, { save: [], remove: [] });
});
