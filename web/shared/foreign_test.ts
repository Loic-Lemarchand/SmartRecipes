// Mêmes cas que ForeignRecipesTest (application), plus la lecture du texte par l'analyse locale.
import { deepStrictEqual as assertEquals, ok as assertTrue } from "node:assert";
import { zip } from "./archive.ts";
import { foreignText, readForeign } from "./foreign.ts";
import { analyzeLocally } from "./localParse.ts";

const paprikaJson = `{"name": "Crêpes", "servings": "4", "source_url": "https://example.org/crepes",
 "ingredients": "250 g farine\\n3 œufs\\n50 cl lait",
 "directions": "1. Mélanger la farine et les œufs.\\n2. Ajouter le lait.\\n\\nCuire.",
 "notes": "Repos 1 h", "photo_data": null}`;

async function gzip(s: string): Promise<Uint8Array> {
  const stream = new Blob([new TextEncoder().encode(s)]).stream().pipeThrough(new CompressionStream("gzip"));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

Deno.test("export Paprika : archive de recettes compressées", async () => {
  const archive = zip([
    { name: "Crêpes.paprikarecipe", data: await gzip(paprikaJson) },
    { name: "autre.txt", data: new TextEncoder().encode("ignoré") },
  ]);
  const recipes = await readForeign(archive);
  assertEquals(recipes.length, 1);
  const r = recipes[0];
  assertEquals(r.title, "Crêpes");
  assertEquals(r.ingredients, ["250 g farine", "3 œufs", "50 cl lait"]);
  assertEquals(r.steps, ["Mélanger la farine et les œufs.", "Ajouter le lait.", "Cuire."]);
  assertEquals(r.source, "https://example.org/crepes");
});

Deno.test("recette Paprika seule, texte pour l'import, lu sans IA", async () => {
  const [r] = await readForeign(await gzip(paprikaJson));
  const text = foreignText(r);
  assertTrue(text.startsWith("Crêpes\nPour 4\nSource : https://example.org/crepes"));
  assertTrue(text.includes("Ingrédients\n- 250 g farine"));
  assertTrue(text.includes("Préparation\n1. Mélanger la farine et les œufs.\n2. Ajouter le lait.\n3. Cuire."));
  assertTrue(text.endsWith("Notes\nRepos 1 h"));
  const a = analyzeLocally(text)!;
  assertTrue(a.complete);
  assertEquals(a.recipe.title, "Crêpes");
  assertEquals(a.recipe.servings, 4);
  assertEquals(a.recipe.steps.length, 3);
  assertEquals(a.recipe.notes, "Repos 1 h");
});

Deno.test("tableur CSV : colonnes par leur nom, point-virgule, cellules sur plusieurs lignes", async () => {
  const content = "﻿Nom;Ingrédients;Préparation;Portions\n" +
    "Soupe;\"2 poireaux\n1 l d'eau\";\"Couper; cuire 20 min.\";4\n" +
    ";sans titre;ignorée;2\n" +
    "\"Salade \"\"maison\"\"\";laitue|tomates;Mélanger.;2\n";
  const recipes = await readForeign(new TextEncoder().encode(content));
  assertEquals(recipes.map((r) => r.title), ["Soupe", "Salade \"maison\""]);
  assertEquals(recipes[0].ingredients, ["2 poireaux", "1 l d'eau"]);
  assertEquals(recipes[0].steps, ["Couper; cuire 20 min."]);
  assertEquals(recipes[1].ingredients, ["laitue", "tomates"]);
  assertEquals(recipes[0].servings, "4");
});

Deno.test("format inconnu, rien", async () => {
  assertEquals(await readForeign(new TextEncoder().encode("bonjour\nau revoir")), []);
  assertEquals(await readForeign(new Uint8Array([1, 2, 3])), []);
});
