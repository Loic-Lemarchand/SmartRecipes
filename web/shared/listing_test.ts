// Mêmes cas que ShoppingUseCasesTest (saisie à la main, modifier), ShoppingGroupingTest (ordre des
// rayons) et PlainTextShareTest (texte de la liste) de l'application.
import { deepStrictEqual, strictEqual as assertEquals } from "node:assert";
import { AISLES } from "./ingredients.ts";
import { completeOrder, editText, itemLine, manualEntry, moveAisle, shoppingText } from "./listing.ts";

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
