// Mêmes cas que LocalRecipeTextParserTest (shared) : l'analyse sans IA du site suit celle de l'application.
import { deepStrictEqual as assertEquals, ok as assertTrue } from "node:assert";
import { analyzeLocally, parseLocally } from "./localParse.ts";

const lines = (s: string) => s.split("\n").map((l) => l.replace(/^ {0,12}/, "")).join("\n").trim();
const must = <T>(v: T | null): T => {
  assertTrue(v !== null, "une recette est attendue");
  return v as T;
};

Deno.test("export à rubriques anglaises avec nutrition et notes", () => {
  const r = must(parseLocally(lines(`
    Sauce Katsudon

    Description:
    Une sauce sucrée-salée pour le katsudon.

    Servings: 2
    Prep Time: 10 minutes
    Cook Time: 1 h 15
    Source: https://example.com/katsudon

    Ingredients:
    - 2 tori katsu cuits
    - 1 oignon
    Sauce:
    - 10 cl de dashi
    - 2 c. à soupe de sauce soja

    Instructions:
    1. Émincer l'oignon et le faire revenir
    dans un peu d'huile.
    2. Ajouter la sauce et cuire 5 minutes.

    Nutrition:
    Serving Size: 1 portion
    Calories: estimé

    Notes:
    Se conserve 1 semaine au frigo.`)));
  assertEquals(r.title, "Sauce Katsudon");
  assertEquals(r.servings, 2);
  assertEquals(r.prep_time, 10);
  assertEquals(r.cook_time, 75);
  assertEquals(r.source_url, "https://example.com/katsudon");
  assertEquals(r.ingredients.map((i) => i.name), ["2 tori katsu cuits", "1 oignon", "10 cl de dashi", "2 c. à soupe de sauce soja"]);
  assertEquals(r.ingredients.map((i) => i.group), [null, null, "Sauce", "Sauce"]);
  assertEquals(r.steps.map((s) => s.text), [
    "Émincer l'oignon et le faire revenir dans un peu d'huile.",
    "Ajouter la sauce et cuire 5 minutes.",
  ]);
  assertTrue(r.description!.includes("sucrée-salée"));
  assertEquals(r.notes, "Se conserve 1 semaine au frigo.");
  assertTrue(!r.description!.includes("conserve"), "les notes ne sont plus dans la description");
  assertTrue(!r.description!.includes("Calories"), "la rubrique nutrition est ignorée");
});

Deno.test("blog français avec personnes dans la rubrique et sections", () => {
  const r = must(parseLocally(lines(`
    Tarte aux pommes

    Ingrédients pour 6 personnes :
    Pour la pâte :
    • 250 g de farine
    • 125 g de beurre
    Pour la garniture :
    • 4 pommes

    Préparation :
    Étape 1 : Préparer la pâte.
    Étape 2 : Cuire 35 min à 180 °C.`)));
  assertEquals(r.servings, 6);
  assertEquals(r.ingredients.map((i) => i.group), ["Pour la pâte", "Pour la pâte", "Pour la garniture"]);
  assertEquals(r.steps.map((s) => s.text), ["Préparer la pâte.", "Cuire 35 min à 180 °C."]);
});

const LOOSE = lines(`
  Pâtes au pesto pour 2 personnes
  200 g de spaghetti, 3 cuillères à soupe de pesto, 30 g de parmesan.
  Cuire les pâtes 9 minutes. Égoutter, ajouter le pesto et le parmesan.`);

Deno.test("sans rubrique, quantités en ingrédients et phrases en étapes", () => {
  const r = must(parseLocally(LOOSE));
  assertEquals(r.title, "Pâtes au pesto pour 2 personnes");
  assertEquals(r.ingredients.map((i) => i.name), ["200 g de spaghetti", "3 cuillères à soupe de pesto", "30 g de parmesan"]);
  assertEquals(r.steps.length, 1);
});

Deno.test("description sur une ligne sans son intitulé", () => {
  const r = must(parseLocally(lines(`
    Sauce curry
    Description: Une sauce douce, idéale avec du riz et un tonkatsu, prête en quarante minutes environ.
    Ingredients:
    40 g de beurre`)));
  assertEquals(r.description, "Une sauce douce, idéale avec du riz et un tonkatsu, prête en quarante minutes environ.");
});

Deno.test("un texte sans recette ne donne rien", () => {
  assertEquals(parseLocally("Bonjour, à demain pour le dîner !"), null);
  assertEquals(parseLocally(""), null);
  assertEquals(parseLocally("#recette #cookies 🍪\n@moncompte"), null);
});

Deno.test("légende Instagram avec emojis, chiffres-emojis et mots-dièse", () => {
  const a = must(analyzeLocally(lines(`
    Cookies au chocolat 🍪
    La recette parfaite pour le goûter ! 😍

    📝 Ingrédients (12 cookies) :
    ✅ 125 g de beurre mou
    ✅ 100 g de sucre roux
    ✅ 1 œuf
    ✅ 200 g de farine
    ✅ 1 sachet de levure chimique
    ✅ 150 g de pépites de chocolat

    👩‍🍳 Préparation :
    1️⃣ Préchauffez le four à 180 °C.
    2️⃣ Mélangez le beurre et le sucre, puis ajoutez l'œuf.
    3️⃣ Incorporez la farine, la levure et les pépites.
    4️⃣ Formez des boules et enfournez 10 minutes.

    #cookies #recettefacile #gouter
    @moncompte`)));
  const r = a.recipe;
  assertTrue(a.complete);
  assertEquals(r.title, "Cookies au chocolat");
  assertEquals(r.servings, 12);
  assertEquals(r.language, "fr");
  assertEquals(r.ingredients.map((i) => i.name), [
    "125 g de beurre mou", "100 g de sucre roux", "1 œuf", "200 g de farine",
    "1 sachet de levure chimique", "150 g de pépites de chocolat",
  ]);
  assertEquals(r.steps.length, 4);
  assertEquals(r.steps[0].text, "Préchauffez le four à 180 °C.");
  assertEquals(r.description, "La recette parfaite pour le goûter !");
});

Deno.test("page de livre lue par l'OCR : lignes coupées, césures, majuscules, pointillés", () => {
  const a = must(analyzeLocally(lines(`
    QUICHE LORRAINE
    Pour 6 personnes
    Préparation : 20 min
    Cuisson 40 min
    INGRÉDIENTS
    1 pâte brisée
    200 g de lardons fumés
    3 œufs
    20 cl de crème fraîche
    100 g de chocolat noir à
    pâtisser
    Sucre : 10 g
    Sel, poivre
    Muscade ..... 1 pincée
    PRÉPARATION
    Préchauffez le four à 200 °C. Étalez la pâte dans un moule et piquez le fond
    avec une fourchette.
    Faites revenir les lardons à sec dans une poêle, puis répartissez-les sur la
    pâte.
    Battez les œufs avec la crème. Salez peu, poivrez et ajoutez la mus-
    cade. Versez sur les lardons et enfournez 40 minutes.`)));
  const r = a.recipe;
  assertTrue(a.complete);
  assertEquals(r.title, "Quiche lorraine");
  assertEquals([r.servings, r.prep_time, r.cook_time], [6, 20, 40]);
  assertEquals(r.ingredients.map((i) => i.name), [
    "1 pâte brisée", "200 g de lardons fumés", "3 œufs", "20 cl de crème fraîche",
    "100 g de chocolat noir à pâtisser", "10 g sucre", "Sel, poivre", "1 pincée muscade",
  ]);
  assertEquals(r.steps.map((s) => s.text), [
    "Préchauffez le four à 200 °C. Étalez la pâte dans un moule et piquez le fond avec une fourchette.",
    "Faites revenir les lardons à sec dans une poêle, puis répartissez-les sur la pâte.",
    "Battez les œufs avec la crème. Salez peu, poivrez et ajoutez la muscade. Versez sur les lardons " +
    "et enfournez 40 minutes.",
  ]);
  assertTrue(!r.tags.includes("rapide"), "60 minutes en tout");
});

Deno.test("étapes numérotées sans rubrique après la liste des ingrédients", () => {
  const a = must(analyzeLocally(lines(`
    Velouté de potimarron
    Ingrédients
    - 1 potimarron
    - 1 oignon
    - 50 cl de bouillon de légumes
    - 10 cl de crème
    1. Épluchez et coupez le potimarron en cubes.
    2. Faites revenir l'oignon, ajoutez le potimarron et le bouillon.
    3. Laissez cuire 25 minutes puis mixez avec la crème.`)));
  assertTrue(a.complete);
  assertEquals(a.recipe.ingredients.length, 4);
  assertEquals(a.recipe.steps.length, 3);
  assertEquals(a.recipe.steps[0].text, "Épluchez et coupez le potimarron en cubes.");
});

Deno.test("recette anglaise avec Serves et Method", () => {
  const a = must(analyzeLocally(lines(`
    Banana bread
    Serves 8
    Prep time: 15 minutes
    Cook time: 1 hour
    Ingredients
    3 ripe bananas
    75 g melted butter
    150 g sugar
    1 egg, beaten
    1 tsp baking soda
    190 g flour
    Method
    Preheat the oven to 180 °C.
    Mash the bananas and mix in the butter.
    Stir in the sugar, egg, baking soda and flour.
    Pour into a loaf tin and bake for 1 hour.`)));
  const r = a.recipe;
  assertTrue(a.complete);
  assertEquals([r.servings, r.prep_time, r.cook_time], [8, 15, 60]);
  assertEquals(r.language, "en");
  assertEquals(r.ingredients[3].name, "1 egg, beaten");
  assertEquals(r.steps.length, 4);
});

Deno.test("un seul long paragraphe d'étapes est découpé en phrases, recette rapide étiquetée", () => {
  const r = must(analyzeLocally(lines(`
    Crêpes
    Temps total : 25 min
    Ingrédients :
    250 g de farine
    4 œufs
    50 cl de lait
    Préparation :
    Versez la farine dans un saladier et creusez un puits au centre. Ajoutez les œufs et mélangez. Versez le lait petit à petit en fouettant pour éviter les grumeaux. Laissez reposer la pâte. Faites cuire les crêpes dans une poêle chaude et beurrée, une minute de chaque côté.`))).recipe;
  assertEquals(r.steps.map((s) => s.text), [
    "Versez la farine dans un saladier et creusez un puits au centre.",
    "Ajoutez les œufs et mélangez.",
    "Versez le lait petit à petit en fouettant pour éviter les grumeaux. Laissez reposer la pâte.",
    "Faites cuire les crêpes dans une poêle chaude et beurrée, une minute de chaque côté.",
  ]);
  assertTrue(r.tags.includes("rapide"));
});

Deno.test("texte libre ou incomplet : l'IA prend le relais", () => {
  assertTrue(!must(analyzeLocally(LOOSE)).complete, "aucune rubrique");
  assertTrue(!must(analyzeLocally("Salade\nIngrédients :\n1 salade\n2 tomates")).complete, "pas d'étapes");
  const vague = "Soupe de grand-mère\nIngrédients :\ndes légumes du jardin\nde l'eau\ndu sel\nPréparation :\nTout cuire longtemps.";
  assertTrue(!must(analyzeLocally(vague)).complete, "presque aucune quantité");
});

Deno.test("un ingrédient qui ressemble à une action reste un ingrédient", () => {
  const r = must(analyzeLocally(
    "Pizza\nIngrédients :\n1 pâte à pizza\nPapier sulfurisé pour la plaque\nPréparation :\nÉtalez la pâte.",
  )).recipe;
  assertEquals(r.ingredients.map((i) => i.name), ["1 pâte à pizza", "Papier sulfurisé pour la plaque"]);
  assertEquals(r.steps.length, 1);
});

Deno.test("captures d'écran : interface ignorée, étape répétée gardée une fois", () => {
  const r = must(analyzeLocally(lines(`
    17:42 5G 82%
    ← cuisine_de_camille
    ♥ 12,4 k 💬 342 ↗ Partager
    Le vrai tiramisu italien 🇮🇹
    6 parts · 25 min · repos 6 h
    INGRÉDIENTS
    • 500 g de mascarpone
    • 4 œufs
    PRÉPARATION
    1. Fouetter les jaunes avec le sucre.
    2. Ajouter le mascarpone.
    17:43 5G 82%
    2. Ajouter le mascarpone.
    3. Réserver 6 heures au frais.
    Commentaires
    julie.b Trop bon, je l'ai fait hier !!`))).recipe;
  assertEquals(r.title, "Le vrai tiramisu italien");
  assertEquals(r.servings, 6);
  assertEquals(r.total_time, 25);
  assertEquals(r.steps.length, 3);
});

Deno.test("métadonnées sur une ligne et dans le titre", () => {
  const oneLine = must(analyzeLocally(
    "Quiche\nPour 6 personnes. Préparation : 20 min. Cuisson : 40 min.\n" +
      "Ingrédients\n- 3 œufs\n- 20 cl de lait\nPréparation\n1. Mélanger.\n2. Cuire.",
  )).recipe;
  assertEquals([oneLine.servings, oneLine.prep_time, oneLine.cook_time], [6, 20, 40]);
  const inTitle = must(analyzeLocally(
    "Curry de pois chiches (végan) — 4 portions — 35 min\nIngrédients\n- 400 g de pois chiches\n- 1 oignon\n" +
      "Préparation\n1. Cuire.",
  )).recipe;
  assertEquals(inTitle.title, "Curry de pois chiches (végan)");
  assertEquals(inTitle.servings, 4);
  assertEquals(inTitle.total_time, 35);
});

Deno.test("même ingrédient dans deux sections gardé, ligne répétée dans la même section retirée", () => {
  const r = must(analyzeLocally(
    "Tarte\nIngrédients\nCrème :\n- 150 g de sucre\n- 3 œufs\nMeringue :\n- 150 g de sucre\n" +
      "Meringue :\n- 150 g de sucre\nPréparation\n1. Cuire.",
  )).recipe;
  assertEquals(r.ingredients.length, 3);
});

// --- Notes de la recette (2027-01-01) : mêmes cas que LocalRecipeNotesTest ---

const NOTES_BASE = "Cake aux olives\nPour 6 personnes\nIngrédients\n- 200 g de farine\n- 3 œufs\n- 100 g d'olives\n";

Deno.test("notes : « Astuce : » entre deux étapes n'est pas une étape", () => {
  const r = must(parseLocally(`${NOTES_BASE}Préparation\n1. Mélanger la farine et les œufs.\nAstuce : tamisez la farine\npour éviter les grumeaux.\n2. Ajouter les olives.\n3. Conseil du chef : servez-le tiède.\n4. Cuire 40 minutes.`));
  assertEquals(r.steps.map((s) => s.text), ["Mélanger la farine et les œufs.", "Ajouter les olives.", "Cuire 40 minutes."]);
  assertEquals(r.notes, "Tamisez la farine pour éviter les grumeaux.\nServez-le tiède.");
  assertEquals(r.description, null);
});

Deno.test("notes : rubriques, intitulé parlant gardé, personnes et temps laissés dans la note", () => {
  const r = must(parseLocally(`${NOTES_BASE}Préparation\nMélanger.\nCuire 40 minutes.\n\nConseils du chef :\n• Pour 8 personnes, doublez les quantités.\n• Cuisson : 5 min de plus dans un moule en verre.\n\nConservation\n3 jours au frais.\n\nSource : https://exemple.fr/cake`));
  assertEquals(r.steps.length, 2);
  assertEquals(r.notes, "Pour 8 personnes, doublez les quantités.\nCuisson : 5 min de plus dans un moule en verre.\nConservation : 3 jours au frais.");
  assertEquals([r.servings, r.cook_time, r.source_url], [6, null, "https://exemple.fr/cake"]);
});

Deno.test("notes : encadré sans deux-points entre les étapes numérotées", () => {
  const r = must(parseLocally(`${NOTES_BASE}Préparation\n1. Mélanger.\n2. Verser dans un moule.\nL’astuce du chef\nBeurrez bien le moule.\n3. Cuire 40 minutes.`));
  assertEquals(r.steps.map((s) => s.text), ["Mélanger.", "Verser dans un moule.", "Cuire 40 minutes."]);
  assertEquals(r.notes, "Beurrez bien le moule.");
});

Deno.test("notes : la note des internautes n'en est pas une", () => {
  const r = must(parseLocally(`Cake aux olives\nNote : 4,5/5\n${NOTES_BASE.slice(16)}Préparation\nMélanger.\nCuire 40 minutes.`));
  assertEquals([r.notes, r.description], [null, null]);
});
