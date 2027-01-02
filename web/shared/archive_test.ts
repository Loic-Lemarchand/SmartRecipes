// Mêmes cas que RecipeArchiveTest : aller-retour, refus, bornes ; plus une archive compressée (deflate).
import { deepStrictEqual, rejects, strictEqual as assertEquals } from "node:assert";
import { ArchiveError, fileName, fromRecipe, readArchive, writeArchive, zip, type RecipeRow } from "./archive.ts";

const crepes: RecipeRow = {
  title: "Crêpes de Mamie", description: null, notes: "Servir tiède.\nVariante : au sarrasin", servings: 4, prep_time: 10, cook_time: 20, total_time: null,
  difficulty: "EASY", cuisine: null, language: "fr", tags: ["dessert"], diet_flags: ["VEGETARIAN"],
  source_url: "https://exemple.fr/crepes", source_name: "Exemple",
  ingredients: [
    { position: 2, group_name: null, quantity: 1, quantity_max: null, unit: "noix", name: "beurre", note: null, original_text: null },
    { position: 0, group_name: null, quantity: 250, quantity_max: 300, unit: "G", name: "farine", note: null, original_text: null },
    { position: 1, group_name: null, quantity: 50, quantity_max: null, unit: "CL", name: "lait", note: null, original_text: null },
  ],
  steps: [{ position: 1, text: "Cuire 2 minutes.", timer_seconds: 120 }, { position: 0, text: "Mélanger.", timer_seconds: null }],
};
const tarte: RecipeRow = { ...crepes, title: "Tarte", diet_flags: [], ingredients: [], steps: [{ position: 0, text: "Cuire.", timer_seconds: null }] };
const enc = (s: string) => new TextEncoder().encode(s);
const problem = async (bytes: Uint8Array) => {
  try {
    await readArchive(bytes);
    return null;
  } catch (e) {
    return (e as ArchiveError).problem;
  }
};

Deno.test("aller-retour : contenu, ordre et photos conservés", async () => {
  const photo = new Uint8Array([1, 2, 3, 4]);
  const bytes = writeArchive([{ recipe: fromRecipe(crepes), photo }, { recipe: fromRecipe(tarte), photo: null }], new Date());
  const back = await readArchive(bytes);
  deepStrictEqual(back.map((s) => s.recipe.title), ["Crêpes de Mamie", "Tarte"]);
  const r = back[0].recipe;
  deepStrictEqual(r.ingredients.map((i) => i.name), ["farine", "lait", "beurre"]);
  assertEquals(r.ingredients[0].unit, "G");
  assertEquals(r.ingredients[0].quantity_max, 300);
  assertEquals(r.ingredients[2].custom_unit, "noix");
  deepStrictEqual(r.steps.map((s) => s.text), ["Mélanger.", "Cuire 2 minutes."]);
  assertEquals(r.steps[1].timer_seconds, 120);
  deepStrictEqual(r.diet_flags, ["VEGETARIAN"]);
  deepStrictEqual([...back[0].photo!], [1, 2, 3, 4]);
  assertEquals(back[1].photo, null);
});

Deno.test("fichier refusé : pas un zip, pas de recipes.json, JSON abîmé, version plus récente, vide", async () => {
  assertEquals(await problem(enc("pas un zip")), "NOT_RECIPES");
  assertEquals(await problem(zip([{ name: "autre.txt", data: enc("x") }])), "NOT_RECIPES");
  assertEquals(await problem(zip([{ name: "recipes.json", data: enc("{pas du json") }])), "NOT_RECIPES");
  const manifest = (version: number, recipes: unknown[]) =>
    zip([{ name: "recipes.json", data: enc(JSON.stringify({ format: "smartrecipes/recipes", version, recipes })) }]);
  assertEquals(await problem(manifest(2, [{ title: "x" }])), "NEWER_VERSION");
  assertEquals(await problem(manifest(1, [{ title: "  " }])), "EMPTY");
  assertEquals(await problem(manifest(1, Array.from({ length: 1001 }, () => ({ title: "x" })))), "TOO_LARGE");
});

Deno.test("champs hors bornes retirés ou tronqués", async () => {
  const bytes = zip([{
    name: "recipes.json",
    data: enc(JSON.stringify({
      format: "smartrecipes/recipes", version: 1,
      recipes: [{
        title: "t".repeat(300), cuisine: "c".repeat(80), diet_flags: ["VEGAN", "INCONNU"], tags: ["a", "a", "t".repeat(50)],
        servings: 0, source_url: "javascript:alert(1)", ingredients: [{ name: "sel" }, { name: " " }, { name: "sucre", unit: "BOCAL" }],
      }],
    })),
  }]);
  const r = (await readArchive(bytes))[0].recipe;
  assertEquals(r.title.length, 200);
  assertEquals(r.cuisine?.length, 60);
  deepStrictEqual(r.diet_flags, ["VEGAN"]);
  deepStrictEqual(r.tags, ["a", "t".repeat(40)]);
  assertEquals(r.servings, undefined);
  assertEquals(r.source_url, undefined);
  deepStrictEqual(r.ingredients.map((i) => i.name), ["sel", "sucre"]);
  assertEquals(r.ingredients[1].custom_unit, "BOCAL");
});

Deno.test("archive compressée (comme ZipOutputStream) lue", async () => {
  const json = enc(JSON.stringify({ format: "smartrecipes/recipes", version: 1, recipes: [{ title: "Soupe" }] }));
  const deflated = new Uint8Array(await new Response(new Blob([json]).stream().pipeThrough(new CompressionStream("deflate-raw"))).arrayBuffer());
  // Archive stockée réécrite en « deflate » : méthode 8 et taille compressée.
  const stored = zip([{ name: "recipes.json", data: deflated }]);
  const v = new DataView(stored.buffer);
  v.setUint16(8, 8, true);
  const central = stored.length - 22 - (46 + "recipes.json".length);
  v.setUint16(central + 10, 8, true);
  v.setUint32(central + 24, json.length, true);
  deepStrictEqual((await readArchive(stored)).map((s) => s.recipe.title), ["Soupe"]);
});

Deno.test("nom du fichier", () => {
  assertEquals(fileName(["Tarte : pommes/poires"], "fr"), "Tarte pommes poires.smartrecipes");
  assertEquals(fileName(["a", "b", "c"], "fr"), "Recettes Faitout (3).smartrecipes");
  assertEquals(fileName(["a", "b"], "en"), "Faitout recipes (2).smartrecipes");
  assertEquals(fileName(["///"], "fr"), "Recettes.smartrecipes");
});
