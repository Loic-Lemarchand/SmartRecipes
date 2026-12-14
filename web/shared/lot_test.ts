// Texte éditable des lots (console) : la relecture d'un texte écrit doit redonner le même contenu.
import { deepStrictEqual, strictEqual as assertEquals } from "node:assert";
import {
  checkContent, ingredientsFromText, ingredientsToText, pickFamily, type PublicContent, sourceKey, stepsFromText,
  stepsToText,
} from "./lot.ts";

const content = (over: Partial<PublicContent> = {}): PublicContent => ({
  format: 1, title: "Crêpes", description: null, servings: 4, prep_time: 10, cook_time: 20, total_time: 30,
  difficulty: "EASY", cuisine: null, tags: ["dessert"], diet_flags: [], language: "fr", origin: "IMPORTED",
  source_url: null, source_name: "L'Académie du Goût",
  ingredients: [
    { group_name: null, quantity: 250, quantity_max: null, unit: "G", name: "farine", note: null },
    { group_name: null, quantity: 4, quantity_max: 5, unit: null, name: "œufs", note: "selon leur taille" },
    { group_name: "Garniture", quantity: 1.5, quantity_max: null, unit: "TBSP", name: "sucre", note: null },
    { group_name: "Garniture", quantity: 2, quantity_max: null, unit: "poignée", name: "noisettes", note: null },
    { group_name: "Garniture", quantity: 1, quantity_max: null, unit: "CLOVE", name: "ail", note: null },
    { group_name: "Garniture", quantity: null, quantity_max: null, unit: null, name: "sel", note: null },
  ],
  steps: [
    { text: "Mélangez.", timer_seconds: null },
    { text: "Laissez reposer.", timer_seconds: 5400 },
    { text: "Fouettez.", timer_seconds: 45 },
    { text: "Cuisez.", timer_seconds: 7200 },
  ],
  thumb_path: null, image_credit: null, source_updated_at: "2026-12-12T00:00:00Z",
  ...over,
});

Deno.test("ingrédients : texte puis relecture redonnent la même liste", () => {
  const c = content();
  const text = ingredientsToText(c.ingredients);
  assertEquals(text, "250 g farine\n4-5 œufs | selon leur taille\n## Garniture\n1,5 cs sucre\n2 {poignée} noisettes\n" +
    "1 gousse ail\n- sel");
  deepStrictEqual(ingredientsFromText(text), c.ingredients);
});

Deno.test("étapes : minuteurs en minutes, heures et secondes", () => {
  const c = content();
  const text = stepsToText(c.steps);
  assertEquals(text, "Mélangez.\nLaissez reposer. [1 h 30]\nFouettez. [45 s]\nCuisez. [2 h]");
  deepStrictEqual(stepsFromText(text + "\n\n"), c.steps);
});

Deno.test("vérification : contenu correct, puis problèmes repérés", () => {
  deepStrictEqual(checkContent(content()), []);
  const bad = checkContent(content({
    servings: 0, difficulty: "FACILE", diet_flags: ["VEGAN"],
    steps: [{ text: "Une seule.", timer_seconds: null }],
  }));
  assertEquals(bad.includes("portions impossibles (0)"), true);
  assertEquals(bad.includes("difficulté inconnue (FACILE)"), true);
  assertEquals(bad.includes("moins de 2 étapes"), true);
  assertEquals(bad.includes("régime VEGAN contredit par un ingrédient"), true);
});

Deno.test("clé de la source : site sans accents puis identifiant", () => {
  assertEquals(sourceKey({ source: { id: "10061_2" } as never, content: content() }), "l-academie-du-gout:10061_2");
});

Deno.test("plat d'une publication en lot : même titre, puis très proche, sinon nouveau plat", () => {
  const list = [
    { id: "a", title: "Crêpes au sucre", similarity: 0.7 },
    { id: "b", title: "CREPES", similarity: 0.6 },
  ];
  deepStrictEqual(pickFamily("Crêpes", list), { id: "b", title: "CREPES" });
  deepStrictEqual(pickFamily("Crêpe fine", [{ id: "c", title: "Crêpes", similarity: 0.85 }]), { id: "c", title: "Crêpes" });
  deepStrictEqual(pickFamily(" Gaufres ", list), { id: null, title: "Gaufres" });
});
