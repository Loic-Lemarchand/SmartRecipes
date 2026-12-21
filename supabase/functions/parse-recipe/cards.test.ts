// Page à plusieurs fiches dont une seule est décrite en JSON-LD (retour de Loïc du 2026-12-21).
import { assert, assertEquals } from "std/assert";
import { handleParse } from "./index.ts";
import { findCardRecipes, ingredientHeadings } from "./cards.ts";

for (const key of ["MAMMOUTH_API_KEY", "DEEPSEEK_API_KEY", "CLOUDFLARE_AI_TOKEN"]) Deno.env.delete(key);
Deno.env.set("GEMINI_API_KEY", "test");

const URL_PAGE = "https://exemple.fr/tori-katsudon/#la-recette";
const TITLES = ["Sauce traditionnelle", "Sauce alternative", "Tori Katsudon, le donburi au poulet pané"];

const JSON_LD = `<script type="application/ld+json">${
  JSON.stringify({
    "@graph": [{ "@type": "WebPage", name: "Tori Katsudon" }, {
      "@type": "Recipe",
      name: TITLES[0],
      recipeIngredient: ["2 cl de mirin"],
      recipeInstructions: [{ "@type": "HowToStep", text: "Mélanger" }],
      totalTime: "PT5M",
    }],
  })
}</script>`;

const card = (title: string, ingredient: string, step: string) => `
<div class="wprm-recipe-container" data-servings="2"><div class="wprm-recipe">
  <img src="data:image/svg+xml;base64,AA" data-lazy-src="https://exemple.fr/${ingredient.length}.jpg">
  <h2 class="wprm-recipe-name wprm-block-text-bold">${title}</h2>
  <span class="wprm-recipe-servings wprm-recipe-details">2</span>
  <h3 class="wprm-recipe-header wprm-recipe-ingredients-header">Ingrédients</h3>
  <ul><li class="wprm-recipe-ingredient"><span class="wprm-checkbox">▢ </span>
    <span class="wprm-recipe-ingredient-amount">200</span> <span class="wprm-recipe-ingredient-unit">g</span>
    <span class="wprm-recipe-ingredient-name">${ingredient}</span></li></ul>
  <h3 class="wprm-recipe-header">Instructions</h3>
  <ul><li class="wprm-recipe-instruction"><div class="wprm-recipe-instruction-text">${step}</div></li></ul>
</div></div>`;

const CARDS = `<html lang="fr"><head>${JSON_LD}<meta property="og:image" content="https://exemple.fr/une.jpg"></head><body>
${card(TITLES[0], "mirin", "Mélanger")}${card(TITLES[1], "dashi", "Chauffer")}${card(TITLES[2], "poulet", "Paner")}
</body></html>`;
/** Mêmes recettes sans extension connue. */
const PLAIN = CARDS.replaceAll("wprm-", "autre-");

const page = (html: string) => () =>
  Promise.resolve(new Response(html, { headers: { "Content-Type": "text/html" } }));

function setup(answer: () => unknown = () => ({ tags: ["plat"] }), allowed = true) {
  const calls: string[] = [];
  const admin = {
    from: () => ({ insert: () => Promise.resolve({ error: null }) }),
    rpc: (name: string) => {
      calls.push(name);
      return Promise.resolve({ data: [{ allowed, used: 1 }], error: null });
    },
    // deno-lint-ignore no-explicit-any
  } as any;
  const geminiHttp = () =>
    Promise.resolve(
      new Response(JSON.stringify({
        candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(answer()) }] } }],
      })),
    );
  return { calls, deps: (html: string) => ({ admin, userId: "u", geminiHttp, pageHttp: page(html) }) };
}

const EMPTY = { title: null, ingredients: [], steps: [], tags: [], diet_flags: [], confidence: 0 };
const several = () => ({
  ...EMPTY,
  recipes_found: TITLES.map((title) => ({ title, start: title, link: null, images: [] })),
});

Deno.test("trois fiches, une seule en JSON-LD : les trois sont proposées, sans IA ni quota", async () => {
  const { calls, deps } = setup();
  const out = await handleParse({ kind: "URL", url: URL_PAGE, multi: true }, deps(CARDS));
  assertEquals(out.recipe, null);
  assertEquals(out.choices, TITLES.map((title) => ({ title })));
  assertEquals(calls, []);
});

Deno.test("fiche choisie hors JSON-LD : lue dans la page, avec sa photo, sans quota", async () => {
  const { calls, deps } = setup();
  const { recipe } = await handleParse({ kind: "URL", url: URL_PAGE, multi: true, only: TITLES[2] }, deps(CARDS));
  assertEquals(recipe!.title, TITLES[2]);
  assertEquals(recipe!.ingredients.map((i) => i.name), ["200 g poulet"]);
  assertEquals(recipe!.steps, [{ order: 1, text: "Paner" }]);
  assertEquals(recipe!.servings, 2);
  assertEquals(recipe!.image_url, "https://exemple.fr/6.jpg");
  assertEquals(calls, []);
});

Deno.test("fiche décrite en JSON-LD : sa version complète est gardée", async () => {
  const { deps } = setup();
  const { recipe } = await handleParse({ kind: "URL", url: URL_PAGE, multi: true, only: TITLES[0] }, deps(CARDS));
  assertEquals(recipe!.total_time, 5);
});

Deno.test("ancienne application (sans multi) : première recette, comme avant", async () => {
  const { calls, deps } = setup();
  const out = await handleParse({ kind: "URL", url: URL_PAGE }, deps(CARDS));
  assertEquals(out.recipe!.title, TITLES[0]);
  assertEquals(calls, []);
});

Deno.test("extension inconnue : plusieurs titres « Ingrédients » font vérifier la page par l'IA", async () => {
  assertEquals(findCardRecipes(PLAIN), []);
  assertEquals(ingredientHeadings(PLAIN), 3);
  const { calls, deps } = setup(several);
  const out = await handleParse({ kind: "URL", url: URL_PAGE, multi: true }, deps(PLAIN));
  assertEquals(out.choices!.map((c) => c.title), TITLES);
  assertEquals(calls, ["consume_ai_quota"]);
});

Deno.test("vérification impossible (quota épuisé) : la fiche décrite est importée", async () => {
  const { deps } = setup(several, false);
  const out = await handleParse({ kind: "URL", url: URL_PAGE, multi: true }, deps(PLAIN));
  assertEquals(out.recipe!.title, TITLES[0]);
});

Deno.test("une seule fiche : importée directement, sans quota", async () => {
  const { calls, deps } = setup();
  const html = `<html><head>${JSON_LD}</head><body>${card(TITLES[0], "mirin", "Mélanger")}</body></html>`;
  const out = await handleParse({ kind: "URL", url: URL_PAGE, multi: true }, deps(html));
  assert(out.recipe);
  assertEquals(calls, []);
});
