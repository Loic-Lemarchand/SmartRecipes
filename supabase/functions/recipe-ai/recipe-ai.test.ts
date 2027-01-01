// functions/recipe-ai/recipe-ai.test.ts
// Tests deno (Gemini simulé) : `deno test --allow-all` depuis supabase/functions.

import { assert, assertEquals, assertRejects } from "std/assert";

Deno.env.set("GEMINI_API_KEY", "test-key");
import { ADVANCED_ACTIONS, handleRecipeAi, requireAdvancedAccess } from "./index.ts";
import { AppError } from "../_shared/errors.ts";
import { resetModelDiscovery, resetWorkingModes } from "../_shared/gemini.ts";
import { extractImage, IMAGE_FALLBACK_MODELS, rankImageModels, resetImageModelDiscovery } from "../_shared/gemini-image.ts";
import { validateRevise } from "./revise.ts";
import { illustratePrompt, InputSchema, validateAsk, validateEnrich, validateKeywords } from "./tasks.ts";

function fakeAdmin() {
  const calls: string[] = [];
  return {
    calls,
    rpc(name: string) {
      calls.push(name);
      if (name === "consume_ai_quota") return Promise.resolve({ data: [{ allowed: true, used: 1 }], error: null });
      return Promise.resolve({ data: null, error: null });
    },
    // deno-lint-ignore no-explicit-any
  } as any;
}

const RECIPE = {
  title: "Gâteau au yaourt",
  ingredients: ["1 pot de yaourt", "3 pots de farine", "3 œufs"],
  steps: ["Préchauffer le four à 180 °C.", "Mélanger.", "Cuire 35 minutes."],
  servings: 6,
};

/** Faux Gemini : ListModels vide, puis les réponses données, en gardant les corps envoyés. */
function gemini(responses: Response[]) {
  resetModelDiscovery();
  resetWorkingModes();
  resetImageModelDiscovery();
  const calls: { url: string; body: Record<string, unknown> }[] = [];
  const http = (url: string, init: RequestInit) => {
    if (url.includes("/models?")) return Promise.resolve(new Response(JSON.stringify({ models: [] }), { status: 200 }));
    calls.push({ url, body: JSON.parse(String(init.body)) });
    return Promise.resolve(responses.shift() ?? new Response("{}", { status: 503 }));
  };
  return { http, calls };
}

const jsonAnswer = (value: unknown) =>
  new Response(JSON.stringify({ candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(value) }] } }] }));

Deno.test("illustrate : image renvoyée, quota consommé, format carré demandé", async () => {
  const { http, calls } = gemini([
    new Response(JSON.stringify({ candidates: [{ content: { parts: [{ inlineData: { mimeType: "image/png", data: "iVBORw0KGgo=" } }] } }] })),
  ]);
  const admin = fakeAdmin();
  const out = await handleRecipeAi({ action: "illustrate", recipe: RECIPE }, { admin, userId: "u1", geminiHttp: http });
  assert("image" in out);
  assertEquals(out.image.mime, "image/png");
  assertEquals(out.image.data_base64, "iVBORw0KGgo=");
  assert(calls[0].url.includes(IMAGE_FALLBACK_MODELS[0]));
  // deno-lint-ignore no-explicit-any
  const config = calls[0].body.generationConfig as any;
  assertEquals(config.responseModalities, ["IMAGE"]);
  assertEquals(config.imageConfig.aspectRatio, "1:1");
  assert(admin.calls.includes("consume_ai_quota") && !admin.calls.includes("refund_ai_quota"));
});

Deno.test("illustrate : réglage refusé (400) → réponse texte + image sans format ; échec → remboursement", async () => {
  const refused = () => new Response(JSON.stringify({ error: { code: 400, status: "INVALID_ARGUMENT", message: "imageConfig" } }), { status: 400 });
  const { http, calls } = gemini([
    refused(),
    new Response(JSON.stringify({ candidates: [{ content: { parts: [{ text: "voici" }, { inline_data: { mime_type: "image/jpeg", data: "AAAA" } }] } }] })),
  ]);
  const out = await handleRecipeAi({ action: "illustrate", recipe: RECIPE }, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assert("image" in out && out.image.mime === "image/jpeg");
  // deno-lint-ignore no-explicit-any
  assertEquals((calls[1].body.generationConfig as any).responseModalities, ["TEXT", "IMAGE"]);

  const none = gemini([]); // 503 partout
  const admin = fakeAdmin();
  await assertRejects(() => handleRecipeAi({ action: "illustrate", recipe: RECIPE }, { admin, userId: "u1", geminiHttp: none.http }), AppError);
  assert(admin.calls.includes("refund_ai_quota"));
});

Deno.test("prompt d'illustration : sans texte, façon logo, titre du plat", () => {
  const prompt = illustratePrompt(InputSchema.parse({ action: "illustrate", recipe: RECIPE }));
  assert(prompt.includes("Gâteau au yaourt"));
  assert(prompt.includes("Aucun texte"));
  assert(prompt.includes("logo"));
});

Deno.test("modèles d'image : flash récents d'abord, modèles texte exclus", () => {
  const models = [
    { name: "models/gemini-3.8-flash", supportedGenerationMethods: ["generateContent"] },
    { name: "models/gemini-2.5-flash-image", supportedGenerationMethods: ["generateContent"] },
    { name: "models/gemini-3.5-pro-image-preview", supportedGenerationMethods: ["generateContent"] },
    { name: "models/gemini-3.5-flash-image", supportedGenerationMethods: ["generateContent"] },
    { name: "models/imagen-4.0-generate-001", supportedGenerationMethods: ["predict"] },
  ];
  assertEquals(rankImageModels(models), ["gemini-3.5-flash-image", "gemini-3.5-pro-image-preview", "gemini-2.5-flash-image"]);
  assertEquals(extractImage({ candidates: [{ content: { parts: [{ text: "rien" }] } }] }), null);
});

Deno.test("ask : réponse courte, question et étape transmises", async () => {
  const { http, calls } = gemini([jsonAnswer({ answer: "Remplacez le beurre par 80 g d'huile neutre." })]);
  const out = await handleRecipeAi(
    { action: "ask", recipe: RECIPE, question: "Je n'ai pas de beurre ?", step_index: 1 },
    { admin: fakeAdmin(), userId: "u1", geminiHttp: http },
  );
  assert("answer" in out && out.answer.startsWith("Remplacez"));
  // deno-lint-ignore no-explicit-any
  const prompt = String((calls[0].body.contents as any)[0].parts.at(-1).text);
  assert(prompt.includes("étape 2"));
  assert(prompt.includes("<question>Je n'ai pas de beurre ?</question>"));
});

Deno.test("ask sans étape (depuis la fiche) : recette pas commencée, pas « en train de cuisiner »", async () => {
  const { http, calls } = gemini([jsonAnswer({ answer: "Oui, la veille, au frais." })]);
  const out = await handleRecipeAi(
    { action: "ask", recipe: RECIPE, question: "Je peux le préparer à l'avance ?" },
    { admin: fakeAdmin(), userId: "u1", geminiHttp: http },
  );
  assert("answer" in out && out.answer.startsWith("Oui"));
  // deno-lint-ignore no-explicit-any
  const prompt = String((calls[0].body.contents as any)[0].parts.at(-1).text);
  assert(prompt.includes("pas encore commencée"));
  assert(!prompt.includes("cuisine en ce moment"));
  assert(!prompt.includes("à l'étape"));
});

Deno.test("ask : minuteur proposé, échanges précédents dans le prompt", async () => {
  const { http, calls } = gemini([jsonAnswer({
    answer: "Comptez 10 à 12 minutes à 180 °C.",
    actions: [{ type: "timer", seconds: 600, label: "Cuisson" }],
  })]);
  const out = await handleRecipeAi(
    {
      action: "ask",
      recipe: RECIPE,
      question: "Et au four ?",
      step_index: 0,
      accepts: ["timer"],
      history: [{ question: "Combien de temps à la poêle ?", answer: "8 minutes." }],
    },
    { admin: fakeAdmin(), userId: "u1", geminiHttp: http },
  );
  assert("actions" in out);
  assertEquals(out.actions, [{ type: "timer", seconds: 600, label: "Cuisson" }]);
  // deno-lint-ignore no-explicit-any
  const prompt = String((calls[0].body.contents as any)[0].parts.at(-1).text);
  assert(prompt.includes("<echanges>\nQuestion : Combien de temps à la poêle ?\nRéponse : 8 minutes.\n</echanges>"));
});

Deno.test("ask sans accepts : actions retirées, consigne « liste vide »", async () => {
  const { http, calls } = gemini([jsonAnswer({
    answer: "Comptez 10 minutes.",
    actions: [{ type: "timer", seconds: 600, label: "Cuisson" }],
  })]);
  const out = await handleRecipeAi(
    { action: "ask", recipe: RECIPE, question: "Combien de temps ?" },
    { admin: fakeAdmin(), userId: "u1", geminiHttp: http },
  );
  assert("actions" in out);
  assertEquals(out.actions, []);
  // deno-lint-ignore no-explicit-any
  const prompt = String((calls[0].body.contents as any)[0].parts.at(-1).text);
  assert(prompt.includes(`"actions" est toujours une liste vide`));
});

Deno.test("validateAsk : réponse nettoyée, actions hors accepts retirées", () => {
  const validate = validateAsk(["timer"], { ingredientCount: 3, stepCount: 2 });
  const out = validate({
    answer: " Laissez reposer. ",
    actions: [{ type: "timer", seconds: 300, label: "Repos" }, { type: "step", step: 2 }],
  });
  assert(out.ok);
  assertEquals(out.value.answer, "Laissez reposer.");
  assertEquals(out.value.actions, [{ type: "timer", seconds: 300, label: "Repos" }]);
  assert(!validate({ actions: [] }).ok);
});

Deno.test("ask : historique limité à 4 échanges", () => {
  const history = Array.from({ length: 5 }, (_, i) => ({ question: `q${i}`, answer: `a${i}` }));
  assert(!InputSchema.safeParse({ action: "ask", recipe: RECIPE, question: "Et ensuite ?", history }).success);
  assert(InputSchema.safeParse({ action: "ask", recipe: RECIPE, question: "Et ensuite ?", history: history.slice(1) }).success);
});

Deno.test("ask sans question, action inconnue → INVALID_INPUT sans quota", async () => {
  for (const body of [{ action: "ask", recipe: RECIPE }, { action: "draw", recipe: RECIPE }, { action: "enrich" }]) {
    const admin = fakeAdmin();
    const error = await assertRejects(() => handleRecipeAi(body, { admin, userId: "u1" }), AppError);
    assertEquals(error.code, "INVALID_INPUT");
    assertEquals(admin.calls.length, 0);
  }
});

Deno.test("enrich : étiquettes nettoyées, régimes inconnus retirés", () => {
  const result = validateEnrich({ tags: ["Dessert", "dessert", " goûter "], diet_flags: ["VEGETARIAN", "KETO"], cuisine: "française", difficulty: "EASY" });
  assert(result.ok);
  if (result.ok) {
    assertEquals(result.value.tags, ["dessert", "goûter"]);
    assertEquals(result.value.diet_flags, ["VEGETARIAN"]);
  }
  assertEquals(validateEnrich({ tags: [], diet_flags: [] }).ok, false);
});

Deno.test("nutrition : valeurs arrondies, personnes de la recette si absentes", async () => {
  const { http } = gemini([jsonAnswer({ kcal: 312.6, protein_g: 7.2, carbs_g: 45.1, fat_g: 11.9, fiber_g: 1.2, confidence: 0.7, note: null })]);
  const out = await handleRecipeAi({ action: "nutrition", recipe: RECIPE }, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assert("nutrition" in out);
  assertEquals(out.nutrition.kcal, 313);
  assertEquals(out.nutrition.servings, 6);
  assertEquals(out.nutrition.protein_g, 7);
});

Deno.test("keywords : requêtes anglaises nettoyées, dédoublonnées, 3 mots au plus", async () => {
  const result = validateKeywords({ queries: ["Chicken Stew, Peppers", "chicken stew peppers", "a very long query here", "chicken"] });
  assert(result.ok);
  if (result.ok) assertEquals(result.value, ["chicken stew peppers", "chicken"]);
  assertEquals(validateKeywords({ queries: [] }).ok, false);
  const { http } = gemini([jsonAnswer({ queries: ["chicken stew", "chicken"] })]);
  const out = await handleRecipeAi({ action: "keywords", recipe: RECIPE }, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assert("queries" in out);
  assertEquals(out.queries, ["chicken stew", "chicken"]);
});

// --- Mon frigo : photos du frigo et recette inventée ---
const PIXEL = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";

Deno.test("pantry : aliments des photos, nettoyés, photos jointes", async () => {
  const { http, calls } = gemini([
    jsonAnswer({ items: [{ name: "Œufs", sure: true }, { name: "œufs ", sure: true }, { name: "yaourt", sure: false }] }),
  ]);
  const out = await handleRecipeAi({ action: "pantry", images: [PIXEL, PIXEL] }, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assert("items" in out);
  assertEquals(out.items, [{ name: "œufs", sure: true }, { name: "yaourt", sure: false }]);
  // deno-lint-ignore no-explicit-any
  const parts = (calls[0].body.contents as any)[0].parts;
  assertEquals(parts.filter((p: Record<string, unknown>) => "inline_data" in p).length, 2);
  assert(String(parts.at(-1).text).includes("Les 2 images jointes"));
});

Deno.test("pantry sans image, generate sans ingrédients, recette absente → INVALID_INPUT sans quota", async () => {
  for (const body of [
    { action: "pantry" },
    { action: "pantry", images: Array(5).fill(PIXEL) },
    { action: "generate" },
    { action: "generate", ingredients: [] },
    { action: "nutrition" },
  ]) {
    const admin = fakeAdmin();
    const error = await assertRejects(() => handleRecipeAi(body, { admin, userId: "u1" }), AppError);
    assertEquals(error.code, "INVALID_INPUT", JSON.stringify(body).slice(0, 50));
    assertEquals(admin.calls.length, 0);
  }
});

Deno.test("generate : recette complète, étiquettes du vocabulaire, ingrédients dans le prompt", async () => {
  const generated = {
    title: "Omelette aux tomates", description: "Simple et rapide.", servings: 2, prep_time: 5, cook_time: 10,
    total_time: 15, difficulty: "EASY",
    ingredients: [{ quantity: 4, unit: null, name: "œufs", note: null, group: null }],
    steps: [{ order: 1, text: "Battre les œufs." }, { order: 3, text: "Cuire 5 min." }],
    tags: ["Plat", "œufs"], cuisine: null, diet_flags: ["VEGETARIAN"], image_url: "https://x.y/z.jpg",
    source_url: null, source_name: null, language: "fr", confidence: 1,
  };
  const { http, calls } = gemini([jsonAnswer(generated)]);
  const out = await handleRecipeAi(
    { action: "generate", ingredients: ["œufs", "tomates"], servings: 2, known_tags: ["express"] },
    { admin: fakeAdmin(), userId: "u1", geminiHttp: http },
  );
  assert("recipe" in out);
  assertEquals(out.recipe.title, "Omelette aux tomates");
  assertEquals(out.recipe.steps.map((s) => s.text.replace(/\s/gu, " ")), ["Battre les œufs.", "Cuire 5 min."]);
  assertEquals(out.recipe.steps.map((s) => s.order), [1, 2]);
  assertEquals(out.recipe.tags, ["plat", "œufs", "rapide", "végétarien"]);
  assertEquals(out.recipe.image_url, null);
  // deno-lint-ignore no-explicit-any
  const prompt = String((calls[0].body.contents as any)[0].parts.at(-1).text);
  assert(prompt.includes("- tomates") && prompt.includes("express") && prompt.includes("pour 2 personnes"));
});

Deno.test("generate : recette vide → NO_RECIPE_FOUND et remboursement", async () => {
  const { http } = gemini([
    jsonAnswer({ title: "Rien", description: null, servings: 2, prep_time: null, cook_time: null, total_time: null,
      difficulty: null, ingredients: [], steps: [], tags: [], cuisine: null, diet_flags: [], image_url: null,
      source_url: null, source_name: null, language: "fr", confidence: 0 }),
  ]);
  const admin = fakeAdmin();
  const error = await assertRejects(
    () => handleRecipeAi({ action: "generate", ingredients: ["eau"] }, { admin, userId: "u1", geminiHttp: http }),
    AppError,
  );
  assertEquals(error.code, "NO_RECIPE_FOUND");
  assert(admin.calls.includes("refund_ai_quota"));
});

// --- Illustration de repli : dessin SVG par le modèle texte ---
import { sanitizeSvg } from "./svg.ts";

const SVG = '<svg viewBox="0 0 512 512"><rect width="512" height="512" fill="#F7F1E5"/>' +
  '<circle cx="256" cy="256" r="150" fill="#E8A33D"/><ellipse cx="256" cy="300" rx="180" ry="40" fill="#fff"/></svg>';

Deno.test("illustrate : modèles d'image refusés (offre gratuite) → dessin SVG du modèle texte", async () => {
  const quota = () => new Response(JSON.stringify({ error: { code: 429, status: "RESOURCE_EXHAUSTED", message: "limit: 0" } }), { status: 429 });
  resetModelDiscovery();
  resetWorkingModes();
  resetImageModelDiscovery();
  const calls: string[] = [];
  const http = (url: string, _init: RequestInit) => {
    if (url.includes("/models?")) return Promise.resolve(new Response(JSON.stringify({ models: [] }), { status: 200 }));
    calls.push(url);
    if (url.includes("image")) return Promise.resolve(quota());
    return Promise.resolve(jsonAnswer({ svg: SVG }));
  };
  const admin = fakeAdmin();
  const out = await handleRecipeAi({ action: "illustrate", recipe: RECIPE }, { admin, userId: "u1", geminiHttp: http });
  assert("svg" in out);
  assert(out.svg.startsWith("<svg") && out.svg.includes('xmlns="http://www.w3.org/2000/svg"'));
  assert(out.diagnostics.startsWith("img:AI_UNAVAILABLE"), out.diagnostics);
  assert(calls.some((u) => !u.includes("image")), "le modèle texte a dessiné");
  assert(!admin.calls.includes("refund_ai_quota"));
});

Deno.test("SVG nettoyé : ni script, ni lien externe, ni texte ; trop simple refusé", () => {
  const dirty = '<svg viewBox="0 0 512 512" onload="x()"><script>alert(1)</script><rect width="1" height="1"/>' +
    '<circle r="2"/><path d="M0 0" onclick="y()"/><image href="https://evil/x.png"/><text>Hello</text>' +
    '<use href="https://evil/s.svg#a"/><use href="#local"/></svg>';
  const clean = sanitizeSvg(`Voici : ${dirty} fin`)!;
  assert(!/script|onload|onclick|evil|<image|<text/i.test(clean), clean);
  assert(clean.includes('href="#local"'), "référence interne gardée");
  assertEquals(sanitizeSvg("<svg><rect/></svg>"), null);
  assertEquals(sanitizeSvg("pas de svg"), null);
});

// --- IA avancée : vérifiée côté serveur (2026-11-08) ---

function profilesAdmin(role: string | null, fail = false) {
  return {
    from: () => ({
      select: () => ({
        eq: () => ({
          maybeSingle: () => Promise.resolve(fail ? { data: null, error: { message: "x" } } : { data: role ? { role } : null, error: null }),
        }),
      }),
    }),
    // deno-lint-ignore no-explicit-any
  } as any;
}

Deno.test("IA avancée : un invité est refusé, sans consommer de quota", async () => {
  const admin = fakeAdmin();
  const error = await assertRejects(
    () => handleRecipeAi({ action: "nutrition", recipe: RECIPE }, { admin, userId: "g1", guest: true }),
    AppError,
  );
  assertEquals(error.code, "ACCOUNT_REQUIRED");
  assertEquals(admin.calls.includes("consume_ai_quota"), false);
});

Deno.test("IA avancée : chaque action lourde est protégée, les mots-clés restent ouverts", async () => {
  for (const action of ADVANCED_ACTIONS) {
    const error = await assertRejects(() => requireAdvancedAccess(action, { admin: fakeAdmin(), userId: "g", guest: true }, "accounts"), AppError);
    assertEquals(error.code, "ACCOUNT_REQUIRED");
  }
  await requireAdvancedAccess("keywords", { admin: fakeAdmin(), userId: "g", guest: true }, "accounts");
});

Deno.test("IA avancée : politique « admins » — compte ordinaire refusé, admin accepté, erreur = refus", async () => {
  await assertRejects(() => requireAdvancedAccess("ask", { admin: profilesAdmin("user"), userId: "u" }, "admins"), AppError);
  await assertRejects(() => requireAdvancedAccess("ask", { admin: profilesAdmin(null, true), userId: "u" }, "admins"), AppError);
  await requireAdvancedAccess("ask", { admin: profilesAdmin("admin"), userId: "u" }, "admins");
  await requireAdvancedAccess("ask", { admin: fakeAdmin(), userId: "u", guest: false }, "accounts");
  await requireAdvancedAccess("ask", { admin: fakeAdmin(), userId: "g", guest: true }, "everyone");
});

function premiumAdmin(result: { data: unknown; error: unknown }) {
  // deno-lint-ignore no-explicit-any
  return { rpc: (name: string) => Promise.resolve(name === "has_premium" ? result : { data: null, error: null }) } as any;
}

Deno.test("IA avancée : politique « premium » — abonné accepté, non abonné et erreur refusés", async () => {
  await requireAdvancedAccess("ask", { admin: premiumAdmin({ data: true, error: null }), userId: "u" }, "premium");
  const e = await assertRejects(
    () => requireAdvancedAccess("ask", { admin: premiumAdmin({ data: false, error: null }), userId: "u" }, "premium"),
    AppError,
  );
  assertEquals(e.extras.hint, "advanced_ai_premium");
  await assertRejects(
    () => requireAdvancedAccess("ask", { admin: premiumAdmin({ data: null, error: { message: "x" } }), userId: "u" }, "premium"),
    AppError,
  );
  // Invité : refusé avant toute lecture ; fonctions de base ouvertes.
  await assertRejects(
    () => requireAdvancedAccess("ask", { admin: premiumAdmin({ data: true, error: null }), userId: "g", guest: true }, "premium"),
    AppError,
  );
  await requireAdvancedAccess("keywords", { admin: premiumAdmin({ data: false, error: null }), userId: "u" }, "premium");
});

// --- revise : atelier de la recette (avis et modifications en discutant) ---

const NO_CHANGE = { title: null, servings: null, prep_min: null, cook_min: null };

Deno.test("revise : avis seul, gamme standard, message, durées et échanges transmis", async () => {
  const { http, calls } = gemini([
    jsonAnswer({ answer: "• Bien équilibrée.\n• Peu sucrée.", proposal: null, suggestions: ["Ajoute du sucre", "Ajoute du sucre", "x".repeat(61)] }),
  ]);
  const out = await handleRecipeAi({
    action: "revise",
    recipe: { ...RECIPE, prep_min: 10, cook_min: 35 },
    question: "Qu'en penses-tu ?",
    history: [{ question: "Plus léger ?", answer: "Je propose moins de farine." }],
  }, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assert("proposal" in out);
  assertEquals(out.answer, "• Bien équilibrée.\n• Peu sucrée.");
  assertEquals(out.proposal, null);
  assertEquals(out.suggestions, ["Ajoute du sucre"]);
  assert(!calls[0].url.includes("lite"));
  const prompt = JSON.stringify(calls[0].body);
  for (const part of ["Qu'en penses-tu ?", "préparation 10, cuisson 35", "Plus léger ?", "3. 3 œufs"]) assert(prompt.includes(part), part);
});

Deno.test("revise : changements vérifiés, lignes recopiées et valeurs identiques retirées", () => {
  const result = validateRevise(RECIPE)({
    answer: "Je propose une version sans œufs.",
    proposal: {
      ...NO_CHANGE,
      title: RECIPE.title,
      servings: 6,
      changes: [
        { target: "ingredient", op: "edit", n: 3, text: " 150 g de  compote " },
        { target: "ingredient", op: "edit", n: 1, text: "1 pot de yaourt" },
        { target: "ingredient", op: "add", n: 0, text: "1 sachet de levure" },
        { target: "step", op: "remove", n: 1, text: "ignoré" },
      ],
    },
    suggestions: [],
  });
  assert(result.ok);
  assertEquals(result.value.proposal, {
    ...NO_CHANGE,
    changes: [
      { target: "ingredient", op: "edit", n: 3, text: "150 g de compote" },
      { target: "ingredient", op: "add", n: 0, text: "1 sachet de levure" },
      { target: "step", op: "remove", n: 1, text: "" },
    ],
  });
});

Deno.test("revise : un changement impossible refuse toute la proposition", () => {
  const edit = { target: "ingredient", op: "edit", n: 1, text: "2 pots de yaourt" };
  const removeAll = [1, 2, 3].map((n) => ({ target: "step", op: "remove", n, text: "" }));
  const cases: [string, unknown[]][] = [
    ["schema_change_n", [edit, { ...edit, n: 4 }]],
    ["schema_change_n", [{ ...edit, n: 0 }]],
    ["schema_change_twice", [edit, { ...edit, op: "remove" }]],
    ["schema_change_text", [{ ...edit, text: " " }]],
    ["schema_change_type", [{ ...edit, target: "title" }]],
    ["schema_empty_recipe", removeAll],
  ];
  for (const [reason, changes] of cases) {
    const result = validateRevise(RECIPE)({ answer: "Je propose…", proposal: { ...NO_CHANGE, changes }, suggestions: [] });
    assertEquals(result, { ok: false, reason });
  }
});

Deno.test("revise : proposition vide = simple réponse ; valeur hors bornes refusée", () => {
  const validate = validateRevise(RECIPE);
  const empty = validate({ answer: "Rien à changer.", proposal: { ...NO_CHANGE, changes: [] }, suggestions: null });
  assertEquals(empty, { ok: true, value: { answer: "Rien à changer.", proposal: null, suggestions: [] } });
  const bad = validate({ answer: "Pour 0 personne.", proposal: { ...NO_CHANGE, servings: 0, changes: [] }, suggestions: [] });
  assertEquals(bad, { ok: false, reason: "schema_number" });
});

Deno.test("revise : réservé à l'IA avancée, message obligatoire", async () => {
  assert(ADVANCED_ACTIONS.has("revise"));
  await assertRejects(
    () => requireAdvancedAccess("revise", { admin: premiumAdmin({ data: false, error: null }), userId: "u" }, "premium"),
    AppError,
  );
  assert(!InputSchema.safeParse({ action: "revise", recipe: RECIPE }).success);
});
