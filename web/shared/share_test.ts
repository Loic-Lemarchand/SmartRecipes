// Mêmes cas que PlainTextShareTest et PersonalNotesTest (application).
import { strictEqual as assertEquals, ok as assertTrue } from "node:assert";
import { cleanNotes, nextRating, recipeText, type RecipeLabels, type TextRecipe } from "./share.ts";

const labels: RecipeLabels = {
  servings: (n) => `Pour ${n} personnes`,
  ingredients: "Ingrédients",
  steps: "Étapes",
  notes: "Notes de la recette",
  source: (s) => `Source : ${s}`,
};

const crepes: TextRecipe = {
  title: "Crêpes",
  servings: 2,
  source_url: "https://exemple.fr/crepes",
  source_name: "exemple.fr",
  ingredients: [
    { position: 0, group_name: "Pâte", quantity: 125, unit: "G", name: "farine", note: null },
    { position: 1, group_name: "Pâte", quantity: 2, unit: null, name: "œufs", note: null },
  ],
  steps: [{ position: 0, text: "Mélanger." }, { position: 1, text: "Cuire." }],
  notes: null,
};

Deno.test("recette complète : portions, groupes, étapes numérotées, source", () => {
  const text = recipeText(crepes, null, labels);
  const lines = text.split("\n");
  assertEquals(lines[0], "Crêpes");
  assertEquals(lines[1], "Pour 2 personnes");
  assertTrue(lines.includes("Pâte"));
  assertTrue(lines.some((l) => l.startsWith("- 125 g") && l.includes("farine")), text);
  assertTrue(lines.includes("1. Mélanger."));
  assertTrue(lines.includes("2. Cuire."));
  assertEquals(lines[lines.length - 1], "Source : https://exemple.fr/crepes");
});

Deno.test("notes de la recette : après les étapes, avant la source, jamais numérotées", () => {
  const text = recipeText({ ...crepes, notes: " Laisser reposer la pâte.\nVariante : au sarrasin " }, null, labels);
  assertTrue(text.endsWith("2. Cuire.\n\nNotes de la recette\nLaisser reposer la pâte.\nVariante : au sarrasin\n\nSource : https://exemple.fr/crepes"), text);
});

Deno.test("quantités à l'échelle des portions choisies", () => {
  const text = recipeText(crepes, 4, labels);
  assertTrue(text.includes("Pour 4 personnes"));
  assertTrue(text.split("\n").some((l) => l.startsWith("- 250 g")), text);
});

Deno.test("note sur 5 : la même étoile retire la note", () => {
  assertEquals(nextRating(null, 4), 4);
  assertEquals(nextRating(4, 4), null);
  assertEquals(nextRating(4, 2), 2);
  assertEquals(nextRating(3, 0), null);
  assertEquals(nextRating(3, 6), null);
});

Deno.test("mes notes : vide → aucune, coupées à 10 000 caractères", () => {
  assertEquals(cleanNotes("   "), null);
  assertEquals(cleanNotes("  Moins de sucre  "), "Moins de sucre");
  assertEquals(cleanNotes("a".repeat(10_005))?.length, 10_000);
});

Deno.test("recette partagée : les quantités des étapes suivent le nombre de personnes", () => {
  const text = recipeText({ ...crepes, steps: [{ position: 0, text: "Mélanger 125 g de farine et 2 œufs." }] }, 4, labels);
  assertTrue(text.includes("1. Mélanger 250 g de farine et 4 œufs."), text);
});
