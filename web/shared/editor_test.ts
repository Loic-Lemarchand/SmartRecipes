// Mêmes cas que RecipeEditorLogicTest (application).
import { deepStrictEqual, ok as assertTrue, strictEqual as assertEquals } from "node:assert";
import {
  addLines, ingredientLines, isHeader, line, linesToIngredients, linesToSteps, moveLine, removeLine, splitLines,
  stepLines, takeInput, updateLine, type SourceIngredient,
} from "./editor.ts";

const texts = (l: { text: string }[]) => l.map((x) => x.text);

Deno.test("Éditeur : un collage de plusieurs lignes donne plusieurs lignes sans puces ni vides", () => {
  const lines = addLines([], "- 250 g de farine\n\n• 3 œufs\n  * 1 pincée de sel  ", false);
  deepStrictEqual(texts(lines), ["250 g de farine", "3 œufs", "1 pincée de sel"]);
});

Deno.test("Éditeur : numéros des étapes collées retirés, pas ceux des ingrédients", () => {
  deepStrictEqual(splitLines("1. Mélanger.\n2) Cuire 20 min.\nÉtape 3 : Servir.", true), ["Mélanger.", "Cuire 20 min.", "Servir."]);
  deepStrictEqual(splitLines("2 oeufs", true), ["2 oeufs"]);
});

Deno.test("Éditeur : un retour à la ligne coupe la ligne, la première partie garde son identité", () => {
  const start = [line("a"), line("farine\nsucre"), line("z")];
  const updated = updateLine(start, 1, "farine\nsucre", false);
  deepStrictEqual(texts(updated), ["a", "farine", "sucre", "z"]);
  assertEquals(updated[1].key, start[1].key);
});

Deno.test("Éditeur : déplacer, supprimer, champ d'ajout", () => {
  const lines = ["a", "b", "c"].map((t) => line(t));
  deepStrictEqual(texts(moveLine(lines, 0, 2)), ["b", "c", "a"]);
  deepStrictEqual(texts(removeLine(lines, 1)), ["a", "c"]);
  assertEquals(moveLine(lines, 0, 9), lines);
  const [after, pending] = takeInput(lines, "d\ne\nf", false);
  deepStrictEqual(texts(after), ["a", "b", "c", "d", "e"]);
  assertEquals(pending, "f");
});

Deno.test("Éditeur : lignes analysées, sections devenues groupes", () => {
  const lines = ["Pâte :", "250 g de farine", "3 oeufs", "Garniture:", "1 pincée de sel", "  "].map((t) => line(t));
  const result = linesToIngredients(lines, []);
  assertEquals(result.length, 3);
  assertEquals(result[0].quantity, 250);
  assertEquals(result[0].unit, "G");
  assertEquals(result[0].name, "farine");
  assertEquals(result[0].original_text, "250 g de farine");
  assertEquals(result[0].group_name, "Pâte");
  assertEquals(result[1].quantity, 3);
  assertEquals(result[2].group_name, "Garniture");
  assertEquals(result[2].unit, "PINCH");
});

const farine: SourceIngredient = {
  id: "f", position: 0, group_name: null, quantity: 250, quantity_max: null, unit: "G", name: "farine", note: null,
  original_text: "250 g de farine",
};

Deno.test("Éditeur : ligne inchangée = ingrédient d'origine, ligne modifiée garde son id", () => {
  const sucre = { ...farine, id: "s", position: 1, name: "sucre", original_text: "50 g de sucre" };
  const lines = ingredientLines([farine, sucre]);
  const edited = moveLine(updateLine(lines, 1, "80 g de sucre", false), 1, 0);
  const result = linesToIngredients(edited, [farine, sucre]);
  assertEquals(result[0].id, "s");
  assertEquals(result[0].quantity, 80);
  const { position: _p, ...kept } = farine;
  deepStrictEqual(result[1], kept);
});

Deno.test("Éditeur : une ancienne ligne non analysée est analysée", () => {
  const legacy: SourceIngredient = { ...farine, quantity: null, unit: null, name: "250 g de farine" };
  const result = linesToIngredients(ingredientLines([legacy]), [legacy]);
  assertEquals(result.length, 1);
  assertEquals(result[0].id, "f");
  assertEquals(result[0].quantity, 250);
  assertEquals(result[0].name, "farine");
});

Deno.test("Éditeur : les sections existantes réapparaissent", () => {
  const base: SourceIngredient = { ...farine, group_name: "Pâte", quantity: null, unit: null, name: "farine", original_text: "farine" };
  const lines = ingredientLines([base, { ...base, id: "x", position: 1, name: "sel", original_text: "sel" }]);
  deepStrictEqual(texts(lines), ["Pâte:", "farine", "sel"]);
  assertTrue(isHeader(lines[0].text));
});

Deno.test("Éditeur : étapes avec minuteur détecté, ordre conservé", () => {
  const existing = { id: "e", position: 0, text: "Mélanger.", timer_seconds: null };
  const steps = linesToSteps([...stepLines([existing]), line("Cuire 20 min.")], [existing]);
  assertEquals(steps[0].id, "e");
  assertEquals(steps[0].timer_seconds, null);
  assertEquals(steps[1].timer_seconds, 1200);
  assertEquals(steps[1].id, null);
});
