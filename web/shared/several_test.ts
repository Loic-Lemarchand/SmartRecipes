// Mêmes cas que RecipeTextSplitterTest et SeveralRecipesTest (shared).
import { deepStrictEqual as assertEquals, ok as assertTrue } from "node:assert";
import { parseLocally } from "./localParse.ts";
import { type BatchPart, joinTexts, linksIn, mergeBatches, passageOf, type RecipeChoice, splitText } from "./several.ts";

const recipe = (title: string, ingredient = "farine") => `${title}
Pour 4 personnes
Préparation : 20 min

Ingrédients :
- 200 g de ${ingredient}
- 3 œufs

Préparation
1. Mélanger le tout avec soin.
2. Cuire 20 minutes au four.
`;

function several(text: string): RecipeChoice[] {
  const split = splitText(text);
  assertTrue(split.kind === "several", `plusieurs recettes attendues : ${split.kind}`);
  return split.kind === "several" ? split.choices : [];
}

Deno.test("deux recettes bien présentées : un choix par recette, passages exacts", () => {
  const text = recipe("Tarte aux pommes") + "\n" + recipe("Clafoutis", "cerises");
  const choices = several(text);
  assertEquals(choices.map((c) => c.title), ["Tarte aux pommes", "Clafoutis"]);
  const first = passageOf(choices[0], text)!;
  assertTrue(first.startsWith("Tarte aux pommes") && first.endsWith("au four."));
  assertTrue(!first.includes("Clafoutis"));
  const second = parseLocally(passageOf(choices[1], text)!)!;
  assertEquals([second.title, second.ingredients.length, second.servings], ["Clafoutis", 2, 4]);
});

Deno.test("une recette seule, ou un plat en plusieurs parties : pas de menu", () => {
  assertEquals(splitText(recipe("Tarte aux pommes")).kind, "single");
  assertEquals(splitText(recipe("Tarte au citron") + "\n" + recipe("Garniture", "sucre")).kind, "single");
  assertEquals(splitText(recipe("Tarte") + "\n" + recipe("Pour la meringue")).kind, "single");
});

Deno.test("titres incertains : l'IA tranche", () => {
  assertEquals(splitText("Mon carnet de famille\n\n" + recipe("Tarte aux pommes") + "\n" + recipe("Clafoutis")).kind, "unsure");
  const untitled = recipe("Tarte aux pommes") + "\nIngrédients :\n- 2 œufs\n\nPréparation\n1. Battre les œufs.\n";
  assertEquals(splitText(untitled).kind, "unsure");
});

Deno.test("un plat dont le nom ressemble à une partie reste une recette", () => {
  for (const title of ["Crème brûlée", "Pâtes à la carbonara", "Sauce pour katsudon"]) {
    assertEquals(several(recipe("Tarte aux pommes") + "\n" + recipe(title)).map((c) => c.title), ["Tarte aux pommes", title]);
    // Sans nombre de personnes, « Crème pâtissière » peut être une partie : l'IA tranche.
    const unknown = recipe("Tarte aux pommes") + "\n" + recipe(title).replace("Pour 4 personnes\n", "");
    assertEquals(splitText(unknown).kind, "unsure");
  }
});

Deno.test("étapes seulement numérotées : les deux recettes sont vues", () => {
  const numbered = (title: string) => recipe(title).replace("\nPréparation\n", "\n");
  const text = numbered("Tarte aux pommes") + "\n" + numbered("Clafoutis");
  assertEquals(several(text).map((c) => c.title), ["Tarte aux pommes", "Clafoutis"]);
});

Deno.test("seconde recette sans rubriques : jamais fondue dans la première", () => {
  const bare = "Clafoutis\n200 g de cerises\n3 œufs\nMélanger le tout.\nCuire 20 minutes au four.\n";
  assertEquals(splitText(recipe("Tarte aux pommes") + "\n" + bare).kind, "unsure");
});

Deno.test("ingrédients en deux listes avant les étapes, conseils chiffrés : une seule recette", () => {
  const lists = "Tarte\n\nIngrédients pour la pâte :\n- 200 g de farine\n- 100 g de beurre\n\n" +
    "Ingrédients pour la garniture :\n- 3 pommes\n- 50 g de sucre\n\nPréparation\n1. Étaler.\n2. Cuire.\n\n" +
    "Conseils\n2 heures de repos suffisent.\nServir tiède.";
  assertEquals(splitText(lists).kind, "single");
});

Deno.test("message fait de liens : une recette par lien, nommée par le texte voisin", () => {
  const choices = linksIn(`Tarte aux pommes : https://exemple.fr/tarte
Le flan de mamie
https://exemple.fr/flan.
https://www.autre.fr/recettes/soupe-de-potiron.html
https://exemple.fr/tarte?utm_source=x`)!;
  assertEquals(choices.map((c) => c.title), ["Tarte aux pommes", "Le flan de mamie", "autre.fr · soupe de potiron"]);
  assertEquals(choices[1].url, "https://exemple.fr/flan");
});

Deno.test("un seul lien, ou une recette qui cite des liens : pas un menu de liens", () => {
  assertEquals(linksIn("Regarde : https://exemple.fr/tarte"), null);
  assertEquals(linksIn(recipe("Tarte") + "Vu sur https://a.fr/1 et https://b.fr/2\n" + "Un long commentaire. ".repeat(20)), null);
});

Deno.test("passage : titre ajouté s'il manque, positions invalides refusées", () => {
  assertEquals(passageOf({ title: "Flan", start: 0, end: 7 }, "3 œufs…"), "Flan\n3 œufs…");
  assertEquals(passageOf({ title: "Flan", start: 5, end: 90 }, "court"), null);
  assertEquals(passageOf({ title: "Flan" }, "texte"), null);
});

Deno.test("export d'une autre application : textes réunis, passages retrouvés", () => {
  const recipes = [{ title: "Flan", text: "Flan\n3 œufs" }, { title: "Riz", text: "Riz\n1 verre" }];
  const { text, choices } = joinTexts(recipes);
  assertEquals(choices.map((c) => passageOf(c, text)), recipes.map((r) => r.text));
});

interface R {
  title: string | null;
  servings?: number | null;
  ingredients: { name: string }[];
  steps: { order: number; text: string }[];
}
const read = (images: number[], title: string | null, step: string, servings: number | null = null): BatchPart<R> => ({
  images, choices: [], recipe: { title, servings, ingredients: [{ name: "sel" }], steps: [{ order: 1, text: step }] },
});

Deno.test("photos : une recette à cheval sur deux lots reste une recette, étapes à la suite", () => {
  const { recipe: r, choices } = mergeBatches([read([0, 1], "Tarte aux pommes", "Étaler."), read([6], null, "Cuire.", 4)], false);
  assertEquals(choices, []);
  assertEquals([r!.title, r!.servings, r!.ingredients.length], ["Tarte aux pommes", 4, 1]);
  assertEquals(r!.steps, [{ order: 1, text: "Étaler." }, { order: 2, text: "Cuire." }]);
});

Deno.test("photos : recettes différentes d'un lot à l'autre, numéros d'images de l'import", () => {
  const second: BatchPart<R> = {
    images: [6, 7, 8], recipe: null, choices: [{ title: "La tarte aux pommes", images: [0] }, { title: "Clafoutis", images: [1, 2] }],
  };
  const { recipe: r, choices } = mergeBatches([read([4, 5], "Tarte aux pommes", "Étaler."), second], false);
  assertEquals(r, null);
  assertEquals(choices, [{ title: "Tarte aux pommes", images: [4, 5, 6] }, { title: "Clafoutis", images: [7, 8] }]);
});
