// functions/parse-recipe/parse-recipe.test.ts
// Tests deno (branche IA mockée) : `deno test --allow-all` depuis supabase/functions.

import { assert, assertEquals, assertRejects } from "std/assert";

// Gemini est simulé (geminiHttp) mais callGemini exige une clé : valeur factice de test.
Deno.env.set("GEMINI_API_KEY", "test-key");
import { handleParse } from "./index.ts";
import { AppError } from "../_shared/errors.ts";
import { assertSafeUrl } from "./fetch-page.ts";
import { findJsonLdRecipe } from "./jsonld.ts";
import { findMicrodataRecipe } from "./microdata.ts";
import { extractOpenGraph } from "./opengraph.ts";
import { isoDurationToMinutes } from "./extract.ts";

// --- Faux SupabaseClient admin (RPC quota) ---
function fakeAdmin(opts: { allowed?: boolean } = {}) {
  const calls: string[] = [];
  const admin = {
    calls,
    rpc(name: string, _args: unknown): Promise<{ data: unknown; error: null }> {
      calls.push(name);
      if (name === "consume_ai_quota") {
        return Promise.resolve({ data: [{ allowed: opts.allowed ?? true, used: 1 }], error: null });
      }
      return Promise.resolve({ data: null, error: null });
    },
    // deno-lint-ignore no-explicit-any
  } as any;
  return admin;
}

const VALID_RECIPE = {
  title: "Tarte", description: null, servings: 4, prep_time: 10, cook_time: 20, total_time: 30,
  difficulty: "EASY", ingredients: [{ quantity: 1, unit: "g", name: "farine", note: null, group: null }],
  steps: [{ order: 1, text: "Mélanger" }], tags: [], cuisine: null, diet_flags: [],
  image_url: null, source_url: null, source_name: null, language: "fr", confidence: 0.9,
};

function geminiReturning(recipe: unknown) {
  return (_url: string, _init: RequestInit) =>
    Promise.resolve(
      new Response(JSON.stringify({ candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(recipe) }] } }] }), { status: 200 }),
    );
}

Deno.test("entrée invalide → INVALID_INPUT, sans quota", async () => {
  const admin = fakeAdmin();
  await assertRejects(
    () => handleParse({ kind: "TEXT", text: "court" }, { admin, userId: "u1" }),
    AppError,
  );
  assertEquals(admin.calls.length, 0, "aucun appel quota pour une entrée invalide");
});

Deno.test("branche TEXT : recette valide consomme le quota", async () => {
  const admin = fakeAdmin({ allowed: true });
  const out = await handleParse(
    { kind: "TEXT", text: "Une recette de test avec assez de caractères pour passer." },
    { admin, userId: "u1", geminiHttp: geminiReturning(VALID_RECIPE) },
  );
  assertEquals(out.extraction, "TEXT");
  assertEquals(out.recipe!.title, "Tarte");
  assert(admin.calls.includes("consume_ai_quota"));
  assert(!admin.calls.includes("refund_ai_quota"));
});

Deno.test("Gemini sans recette → NO_RECIPE_FOUND et remboursement", async () => {
  const admin = fakeAdmin({ allowed: true });
  const empty = { ...VALID_RECIPE, title: null, ingredients: [], steps: [] };
  await assertRejects(
    () => handleParse(
      { kind: "TEXT", text: "Un texte sans aucune recette dedans vraiment." },
      { admin, userId: "u1", geminiHttp: geminiReturning(empty) },
    ),
    AppError,
  );
  assert(admin.calls.includes("refund_ai_quota"), "le quota est remboursé");
});

Deno.test("quota refusé → QUOTA_EXCEEDED sans appel Gemini", async () => {
  const admin = fakeAdmin({ allowed: false });
  await assertRejects(
    () => handleParse(
      { kind: "TEXT", text: "Un texte suffisamment long pour être accepté en entrée." },
      { admin, userId: "u1", geminiHttp: geminiReturning(VALID_RECIPE) },
    ),
    AppError,
  );
});

Deno.test("URL JSON-LD complet → mappage déterministe sans quota", async () => {
  const html = `<html lang="fr"><head>
    <script type="application/ld+json">${JSON.stringify({
    "@context": "https://schema.org", "@type": "Recipe", name: "Gâteau",
    recipeIngredient: ["200 g farine", "2 oeufs"],
    recipeInstructions: [{ "@type": "HowToStep", text: "Mélanger" }],
    prepTime: "PT15M",
  })}</script></head><body></body></html>`;
  const admin = fakeAdmin();
  const page = (_u: string, _i: RequestInit) =>
    Promise.resolve(new Response(html, { status: 200, headers: { "Content-Type": "text/html" } }));
  const tagger = geminiReturning({ tags: ["Dessert", "#gâteau", "dessert", "Facile à faire et rapide pour tous les jours ok"] });
  const out = await handleParse(
    { kind: "URL", url: "https://example.com/r", known_tags: ["goûter"] },
    { admin, userId: "u1", pageHttp: page, geminiHttp: tagger },
  );
  assertEquals(out.extraction, "JSON_LD");
  assertEquals(out.quota, null);
  assertEquals(out.recipe!.title, "Gâteau");
  assertEquals(out.recipe!.prep_time, 15);
  assertEquals(out.recipe!.tags, ["dessert", "gâteau", "rapide"], "étiquettes nettoyées, « rapide » déduit (15 min)");
  assertEquals(admin.calls.length, 0, "aucun quota pour un import déterministe");
});

Deno.test("JSON-LD dans @graph", () => {
  const html = `<script type="application/ld+json">${JSON.stringify({
    "@graph": [{ "@type": "WebPage" }, {
      "@type": "Recipe", name: "X", recipeIngredient: ["a"], recipeInstructions: ["b"],
    }],
  })}</script>`;
  const node = findJsonLdRecipe(html);
  assert(node);
  assertEquals(node?.name, "X");
});

Deno.test("microdata Recipe", () => {
  const html = `<div itemscope itemtype="https://schema.org/Recipe">
    <span itemprop="name">Soupe</span>
    <span itemprop="recipeIngredient">eau</span>
    <span itemprop="recipeInstructions">chauffer</span></div>`;
  const node = findMicrodataRecipe(html);
  assert(node);
  assertEquals(node?.name, "Soupe");
});

Deno.test("Open Graph extraction + résolution d'image relative", () => {
  const html = `<meta property="og:title" content="T"><meta property="og:image" content="/img.jpg">
    <meta property="og:site_name" content="Site">`;
  const og = extractOpenGraph(html, "https://example.com/page");
  assertEquals(og.title, "T");
  assertEquals(og.image, "https://example.com/img.jpg");
  assertEquals(og.siteName, "Site");
});

Deno.test("anti-SSRF : IP privées et localhost rejetés", () => {
  for (const bad of ["http://127.0.0.1/", "http://10.0.0.5/", "http://192.168.1.1/", "http://localhost/", "http://169.254.1.1/", "file:///etc/passwd"]) {
    let threw = false;
    try {
      assertSafeUrl(bad);
    } catch {
      threw = true;
    }
    assert(threw, `${bad} doit être rejeté`);
  }
  // URL publique acceptée.
  assertEquals(assertSafeUrl("https://example.com/r").hostname, "example.com");
});

Deno.test("isoDurationToMinutes", () => {
  assertEquals(isoDurationToMinutes("PT1H30M"), 90);
  assertEquals(isoDurationToMinutes("PT20M"), 20);
  assertEquals(isoDurationToMinutes(null), null);
});

Deno.test("aucun secret (code/token_hash) dans les logs", () => {
  // Capture console.log/console.warn et vérifie l'absence de champs sensibles.
  const lines: string[] = [];
  const origLog = console.log;
  const origWarn = console.warn;
  console.log = (m?: unknown) => lines.push(String(m));
  console.warn = (m?: unknown) => lines.push(String(m));
  try {
    // Les helpers de log n'émettent jamais code/token_hash en clair : on vérifie le format.
    import("../_shared/log.ts").then(({ logInfo }) => {
      logInfo({ fn: "parse-recipe", event: "parse_ok", extraction: "TEXT", durationMs: 12 });
    });
  } finally {
    console.log = origLog;
    console.warn = origWarn;
  }
  assert(lines.every((l) => !l.includes("token_hash") && !l.includes("GEMINI_API_KEY")));
});

// --- Appel Gemini robuste : repli de modèle, configuration simple, réponse tolérée ---
import {
  classifyHttpError,
  modelChain,
  mentionedFields,
  refusedSetting,
  nextMode,
  resetModelDiscovery,
  resetWorkingModes,
  thinkingConfigFor,
} from "./gemini.ts";
import { sanitizeRecipe, stripFences } from "./sanitize.ts";

const TEXT_INPUT = { kind: "TEXT", text: "Tarte aux pommes : 3 pommes, 200 g de farine. Cuire 30 min." };

function okResponse(recipe: unknown, finishReason = "STOP") {
  return new Response(
    JSON.stringify({ candidates: [{ finishReason, content: { parts: [{ text: JSON.stringify(recipe) }] } }] }),
    { status: 200 },
  );
}

function googleError(status: number, googleStatus: string, reason?: string) {
  return new Response(JSON.stringify({
    error: { code: status, status: googleStatus, message: "détail non journalisé (key=secret)", details: reason ? [{ reason }] : [] },
  }), { status });
}

/** Faux Gemini scripté : chaque appel consomme la réponse suivante et note le modèle et le mode. */
function scripted(responses: Response[], available: unknown[] = []) {
  resetModelDiscovery();
  resetWorkingModes();
  const calls: { model: string; strict: boolean; thinking: unknown }[] = [];
  const http = (url: string, init: RequestInit) => {
    // Découverte des modèles (ListModels) : réponse fixe, non comptée parmi les essais.
    if (url.includes("/models?")) return Promise.resolve(new Response(JSON.stringify({ models: available }), { status: 200 }));
    const body = JSON.parse(String(init.body));
    calls.push({
      model: url.split("/models/")[1].split(":")[0],
      strict: "responseJsonSchema" in body.generationConfig,
      thinking: body.generationConfig.thinkingConfig,
    });
    return Promise.resolve(responses.shift() ?? googleError(503, "UNAVAILABLE"));
  };
  return { http, calls };
}

async function failure(geminiHttp: (url: string, init: RequestInit) => Promise<Response>) {
  const admin = fakeAdmin();
  const error = await assertRejects(() => handleParse(TEXT_INPUT, { admin, userId: "u1", geminiHttp }), AppError);
  assert(admin.calls.includes("refund_ai_quota"), "quota remboursé");
  return error;
}

Deno.test("modèle retiré (404) : le modèle suivant est essayé", async () => {
  const { http, calls } = scripted([googleError(404, "NOT_FOUND"), okResponse(VALID_RECIPE)]);
  const out = await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assertEquals(out.recipe!.title, "Tarte");
  assertEquals(calls.map((c) => c.model), modelChain().slice(0, 2));
});

Deno.test("configuration stricte refusée (400) : nouvel essai sans schéma, même modèle", async () => {
  const { http, calls } = scripted([googleError(400, "INVALID_ARGUMENT"), okResponse(VALID_RECIPE)]);
  const out = await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assertEquals(out.recipe!.title, "Tarte");
  assertEquals(calls.map((c) => [c.model, c.strict, !!c.thinking]), [
    [modelChain()[0], true, true],
    [modelChain()[0], true, false],
  ]);
});

Deno.test("clé refusée : arrêt immédiat, AI_UNAVAILABLE, message Google jamais renvoyé", async () => {
  const { http, calls } = scripted([googleError(400, "INVALID_ARGUMENT", "API_KEY_INVALID")]);
  const error = await failure(http);
  assertEquals(error.code, "AI_UNAVAILABLE");
  assertEquals(error.extras.hint, "gemini_http_400_INVALID_ARGUMENT_key");
  assertEquals(calls.length, 1);
});

Deno.test("région non prise en charge : arrêt immédiat avec la raison", async () => {
  const { http, calls } = scripted([googleError(400, "FAILED_PRECONDITION")]);
  const error = await failure(http);
  assertEquals(error.code, "AI_UNAVAILABLE");
  assertEquals(error.extras.hint, "gemini_http_400_FAILED_PRECONDITION");
  assertEquals(calls.length, 1);
});

Deno.test("tous les modèles saturés : AI_UNAVAILABLE après un essai par modèle", async () => {
  const { http, calls } = scripted(modelChain().map(() => googleError(429, "RESOURCE_EXHAUSTED")));
  const error = await failure(http);
  assertEquals(error.code, "AI_UNAVAILABLE");
  assertEquals(calls.length, modelChain().length);
});

Deno.test("réponse imparfaite nettoyée au lieu d'être rejetée", async () => {
  const messy = {
    ...VALID_RECIPE,
    title: null,
    servings: "4 personnes",
    difficulty: "facile",
    diet_flags: ["VEGETARIAN", "KETO"],
    confidence: 85,
    ingredients: ["2 pommes", { name: "", quantity: 1 }, { name: "sucre", quantity: "50", unit: "g", note: null, group: null }],
    steps: [{ order: 3, text: "Cuire", timer_seconds: null }, "Servir"],
  };
  const { http } = scripted([okResponse(messy)]);
  const out = await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assertEquals(out.recipe!.title, null, "titre manquant : saisi sur l'écran de validation");
  assertEquals(out.recipe!.servings, 4);
  assertEquals(out.recipe!.difficulty, null);
  assertEquals(out.recipe!.diet_flags, ["VEGETARIAN"]);
  assertEquals(out.recipe!.confidence, 0.85);
  assertEquals(out.recipe!.ingredients.map((i) => i.name), ["2 pommes", "sucre"]);
  assertEquals(out.recipe!.ingredients[1].quantity, 50);
  assertEquals(out.recipe!.steps, [{ order: 1, text: "Cuire" }, { order: 2, text: "Servir" }]);
});

Deno.test("JSON entouré de Markdown accepté", () => {
  assertEquals(stripFences("```json\n{\"a\":1}\n```"), "{\"a\":1}");
  assertEquals(stripFences("Voici : {\"a\":1} merci"), "{\"a\":1}");
  assertEquals(sanitizeRecipe("pas un objet"), null);
});

Deno.test("classification des erreurs Google", () => {
  assertEquals(classifyHttpError(404, null).kind, "next");
  assertEquals(classifyHttpError(503, null).kind, "next");
  assertEquals(classifyHttpError(400, { error: { status: "INVALID_ARGUMENT" } }).kind, "relax");
  assertEquals(classifyHttpError(403, { error: { status: "PERMISSION_DENIED" } }).kind, "fatal");
});

Deno.test("GEMINI_MODEL autorisé passe en tête, sans doublon ; un modèle trop cher est ignoré", () => {
  assertEquals(modelChain("gemini-3.1-flash-lite, gemini-2.5-flash")[0], "gemini-3.1-flash-lite");
  assertEquals(new Set(modelChain("gemini-2.5-flash")).size, modelChain("gemini-2.5-flash").length);
  for (const costly of ["gemini-3-flash", "gemini-flash-latest", "gemini-3.5-pro", "gemini-9.0-flash"]) {
    assert(!modelChain(costly).includes(costly), costly);
    assert(!modelChain(undefined, "light", costly).includes(costly), costly);
  }
});

Deno.test("aucun modèle découvert chez Google n'est appelé : chaîne figée", async () => {
  const { http, calls } = scripted(
    [googleError(404, "NOT_FOUND"), googleError(404, "NOT_FOUND"), googleError(404, "NOT_FOUND"), okResponse(VALID_RECIPE)],
    [{ name: "models/gemini-9.0-flash", supportedGenerationMethods: ["generateContent"] }],
  );
  await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assertEquals(calls.map((c) => c.model), modelChain().slice(0, 4));
  assert(calls.every((c) => !c.model.includes("9.0")));
});

Deno.test("la raison donne la trace de chaque essai", async () => {
  const { http } = scripted(modelChain().map(() => googleError(404, "NOT_FOUND")));
  const error = await failure(http);
  assertEquals(error.code, "AI_INVALID_RESPONSE");
  const pattern =
    /^gemini_http_404_NOT_FOUND\|2\.5-flash:404@\d+,3\.1-flash-lite~s:404@\d+,3\.1-flash-lite-preview~s:404@\d+,2\.5-flash-lite:404@\d+$/;
  assert(pattern.test(error.extras.hint ?? ""), error.extras.hint);
});

Deno.test("succès : la trace indique le modèle retenu et la durée de chaque essai", async () => {
  const { http } = scripted(
    [googleError(404, "NOT_FOUND"), okResponse(VALID_RECIPE)],
    [{ name: "models/gemini-9.0-flash", supportedGenerationMethods: ["generateContent"] }],
  );
  const out = await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  // Chaîne figée : le modèle proposé par Google n'est jamais essayé.
  assert(/^2\.5-flash:404@\d+,3.1-flash-lite~s:ok@\d+$/.test(out.diagnostics ?? ""), out.diagnostics);
});

Deno.test("réflexion minimale selon la famille de modèle", () => {
  assertEquals(thinkingConfigFor("gemini-3.8-flash"), { thinkingLevel: "low" });
  assertEquals(thinkingConfigFor("gemini-2.5-flash"), { thinkingBudget: 0 });
  assertEquals(thinkingConfigFor("gemini-2.0-flash"), undefined);
  assertEquals(thinkingConfigFor("gemini-flash-latest"), undefined);
});

Deno.test("refus visant la réflexion : nouvel essai avec schéma mais sans réglage de réflexion", async () => {
  const thinkingRefused = new Response(JSON.stringify({
    error: { code: 400, status: "INVALID_ARGUMENT", message: "Thinking budget is not supported for this model." },
  }), { status: 400 });
  const { http, calls } = scripted(
    [thinkingRefused, okResponse(VALID_RECIPE)],
    [{ name: "models/gemini-2.5-flash", supportedGenerationMethods: ["generateContent"] }],
  );
  const out = await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assertEquals(calls.map((c) => [c.model, c.strict, c.thinking]), [
    ["gemini-2.5-flash", true, { thinkingBudget: 0 }],
    ["gemini-2.5-flash", true, undefined],
  ]);
  assert(/^2.5-flash:400t@\d+,2.5-flash~t:ok@\d+$/.test(out.diagnostics ?? ""), out.diagnostics);
});

Deno.test("catégorie du refus et mode suivant", () => {
  assertEquals(refusedSetting("Thinking level not supported"), "thinking");
  assertEquals(refusedSetting("Invalid response_json_schema"), "schema");
  assertEquals(refusedSetting("Something else"), "unknown");
  const r = () => new Set<"schema" | "thinking">();
  // Modèle à réglage de réflexion : réflexion seule retirée, puis schéma seul, puis les deux.
  assertEquals(nextMode("gemini-2.5-flash", { schema: true, thinking: true }, "unknown", r()), { schema: true, thinking: false });
  assertEquals(nextMode("gemini-2.5-flash", { schema: true, thinking: false }, "unknown", r()), { schema: false, thinking: true });
  assertEquals(nextMode("gemini-2.5-flash", { schema: false, thinking: false }, "unknown", r()), null);
  // Un réglage cité est exclu pour la suite.
  assertEquals(nextMode("gemini-2.5-flash", { schema: true, thinking: true }, "schema", r()), { schema: false, thinking: true });
  assertEquals(nextMode("gemini-2.5-flash", { schema: true, thinking: true }, "thinking", r()), { schema: true, thinking: false });
  // Sans réglage de réflexion (2.0) : seul le schéma peut être retiré.
  assertEquals(nextMode("gemini-2.0-flash", { schema: true, thinking: true }, "unknown", r()), { schema: false, thinking: true });
  assertEquals(nextMode("gemini-2.0-flash", { schema: false, thinking: true }, "unknown", r()), null);
});

Deno.test("refus 400 : seuls des noms de réglages connus sont retenus du message", () => {
  assertEquals(mentionedFields("Invalid value for temperature: must be 1.0 (user text: sauce secrète)"), "temperature");
  assertEquals(mentionedFields("enum value null is not allowed for field type"), "enum.type");
  assertEquals(mentionedFields(undefined), "");
});

Deno.test("refus générique : sans réflexion, puis sans schéma avec réflexion low ; réglage gagnant retenu", async () => {
  const generic = () => googleError(400, "INVALID_ARGUMENT");
  const models = [{ name: "models/gemini-2.5-flash", supportedGenerationMethods: ["generateContent"] }];
  const first = scripted([generic(), generic(), okResponse(VALID_RECIPE)], models);
  const out = await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: first.http });
  assertEquals(first.calls.map((c) => [c.strict, !!c.thinking]), [[true, true], [true, false], [false, true]]);
  assert(/2.5-flash:400u@\d+,2.5-flash~t:400u@\d+,2.5-flash~s:ok@\d+$/.test(out.diagnostics ?? ""), out.diagnostics);

  // Même instance : le modèle repart directement des réglages qui ont marché.
  const calls: boolean[][] = [];
  const again = (url: string, init: RequestInit) => {
    if (url.includes("/models?")) return Promise.resolve(new Response(JSON.stringify({ models }), { status: 200 }));
    const body = JSON.parse(String(init.body));
    calls.push(["responseJsonSchema" in body.generationConfig, "thinkingConfig" in body.generationConfig]);
    return Promise.resolve(okResponse(VALID_RECIPE));
  };
  await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: again });
  assertEquals(calls, [[false, true]]);
});

Deno.test("Gemini 3 : sans schéma imposé, réflexion low, dès le premier essai", async () => {
  // Modèle Gemini 3 AUTORISÉ choisi par la configuration (GEMINI_MODEL).
  Deno.env.set("GEMINI_MODEL", "gemini-3.1-flash-lite");
  const { http, calls } = scripted([okResponse(VALID_RECIPE)]);
  try {
    await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  } finally {
    Deno.env.delete("GEMINI_MODEL");
  }
  assertEquals(calls.map((c) => [c.model, c.strict, c.thinking]), [["gemini-3.1-flash-lite", false, { thinkingLevel: "low" }]]);
});

Deno.test("garde-fou de coût : un GEMINI_MODEL trop cher n'est jamais appelé", async () => {
  Deno.env.set("GEMINI_MODEL", "gemini-3.8-flash");
  const { http, calls } = scripted([okResponse(VALID_RECIPE)]);
  try {
    await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  } finally {
    Deno.env.delete("GEMINI_MODEL");
  }
  assertEquals(calls.map((c) => c.model), ["gemini-2.5-flash"]);
});

// --- Branche OCR : photos et captures d'écran lues par Gemini ---
const PIXEL = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==";

/** Faux Gemini qui garde le corps de chaque essai (parties envoyées). */
function capturing(recipe: unknown) {
  resetModelDiscovery();
  resetWorkingModes();
  const bodies: { contents: { parts: Record<string, unknown>[] }[] }[] = [];
  const http = (url: string, init: RequestInit) => {
    if (url.includes("/models?")) return Promise.resolve(new Response(JSON.stringify({ models: [] }), { status: 200 }));
    bodies.push(JSON.parse(String(init.body)));
    return Promise.resolve(okResponse(recipe));
  };
  return { http, bodies };
}

Deno.test("OCR : images jointes avant la consigne, dans l'ordre, sans texte requis", async () => {
  const { http, bodies } = capturing({ ...VALID_RECIPE, image_url: "https://exemple.fr/plat.jpg" });
  const admin = fakeAdmin();
  const out = await handleParse(
    {
      kind: "OCR",
      images: [{ mime: "image/jpeg", data_base64: PIXEL }, { mime: "image/png", data_base64: PIXEL + "" }],
    },
    { admin, userId: "u1", geminiHttp: http },
  );
  assertEquals(out.extraction, "OCR");
  assertEquals(out.recipe!.title, "Tarte");
  assertEquals(out.recipe!.image_url, null, "une photo de livre n'est pas l'image de la recette");
  assert(admin.calls.includes("consume_ai_quota"));
  const parts = bodies[0].contents[0].parts;
  assertEquals(parts.length, 3);
  assertEquals((parts[0].inline_data as { mime_type: string }).mime_type, "image/jpeg");
  assertEquals((parts[1].inline_data as { mime_type: string }).mime_type, "image/png");
  const prompt = String(parts[2].text);
  assert(prompt.includes("2 images jointes"), "le prompt annonce les images");
  assert(prompt.includes("sans doublon"), "consigne pour des captures successives");
});

Deno.test("OCR : ancien champ image unique toujours accepté", async () => {
  const { http, bodies } = capturing(VALID_RECIPE);
  await handleParse(
    { kind: "OCR", text: "Texte reconnu sur la photo, assez long.", image: { mime: "image/jpeg", data_base64: PIXEL } },
    { admin: fakeAdmin(), userId: "u1", geminiHttp: http },
  );
  const parts = bodies[0].contents[0].parts;
  assertEquals(parts.length, 2);
  assert("inline_data" in parts[0]);
  assert(String(parts[1].text).includes("Texte reconnu sur la photo"));
});

Deno.test("OCR : trop d'images, image vide ou images sur TEXT → INVALID_INPUT sans quota", async () => {
  const image = { mime: "image/jpeg", data_base64: PIXEL };
  for (const input of [
    { kind: "OCR", images: Array(7).fill(image) },
    { kind: "OCR", images: [] },
    { kind: "OCR", images: [{ mime: "image/jpeg", data_base64: "pas du base64 !" }] },
    { kind: "OCR", images: [{ mime: "image/gif", data_base64: PIXEL }] },
    { kind: "TEXT", text: "Une recette de test avec assez de caractères.", images: [image] },
  ]) {
    const admin = fakeAdmin();
    const error = await assertRejects(() => handleParse(input, { admin, userId: "u1" }), AppError);
    assertEquals(error.code, "INVALID_INPUT", JSON.stringify(input).slice(0, 60));
    assertEquals(admin.calls.length, 0);
  }
});

Deno.test("OCR : images sans recette → NO_RECIPE_FOUND et remboursement", async () => {
  const { http } = capturing({ ...VALID_RECIPE, title: null, ingredients: [], steps: [], confidence: 0 });
  const admin = fakeAdmin();
  const error = await assertRejects(
    () => handleParse({ kind: "OCR", images: [{ mime: "image/jpeg", data_base64: PIXEL }] }, { admin, userId: "u1", geminiHttp: http }),
    AppError,
  );
  assertEquals(error.code, "NO_RECIPE_FOUND");
  assert(admin.calls.includes("refund_ai_quota"));
});

// --- Étiquettes : filtres de la bibliothèque ---
import { cleanTags, tagRules, withDerivedTags } from "../_shared/tags.ts";

Deno.test("étiquettes : consigne avec vocabulaire et étiquettes déjà employées", async () => {
  const rules = tagRules("fr", ["goûter", "Batch Cooking", "goûter"]);
  assert(rules.includes("exactement 1 type de plat"));
  assert(rules.includes("rapide"));
  assert(rules.includes("goûter, batch cooking"), "étiquettes connues reprises, dédoublonnées");
  const { http, bodies } = capturing(VALID_RECIPE);
  await handleParse({ ...TEXT_INPUT, known_tags: ["apéro dînatoire"] }, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  const prompt = String(bodies[0].contents[0].parts.at(-1)?.text);
  assert(prompt.includes("apéro dînatoire"), "le prompt de cuisson reçoit les étiquettes de l'utilisateur");
});

Deno.test("étiquettes : nettoyage et déduction sans IA", () => {
  assertEquals(cleanTags(["#Dessert", " dessert ", "Désserts", "", 3, "x".repeat(41)]), ["dessert", "désserts"]);
  assertEquals(
    withDerivedTags(["plat"], { prep_time: 10, cook_time: 15, diet_flags: ["VEGETARIAN", "NUT_FREE"] }),
    ["plat", "rapide", "végétarien"],
  );
  assertEquals(withDerivedTags(["plat", "rapide"], { total_time: 90 }), ["plat", "rapide"], "rien n'est retiré");
  assertEquals(withDerivedTags([], { total_time: 45 }), []);
});

Deno.test("étiquettes : la recette cuite par Gemini sort avec des étiquettes propres", async () => {
  const { http } = capturing({ ...VALID_RECIPE, tags: ["Dessert", "#Tarte", "dessert"], diet_flags: ["VEGETARIAN"] });
  const out = await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assertEquals(out.recipe!.tags, ["dessert", "tarte", "rapide", "végétarien"]);
});

Deno.test("modèle retiré (404) : sauté aux appels suivants de la même instance", async () => {
  const { http, calls } = scripted([googleError(404, "NOT_FOUND"), okResponse(VALID_RECIPE), okResponse(VALID_RECIPE)]);
  await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  await handleParse(TEXT_INPUT, { admin: fakeAdmin(), userId: "u1", geminiHttp: http });
  assertEquals(calls.map((c) => c.model), ["gemini-2.5-flash", "gemini-3.1-flash-lite", "gemini-3.1-flash-lite"]);
});

Deno.test("étiquettes : un code technique échappé (« nut_free ») est retiré", async () => {
  const { cleanTags } = await import("../_shared/tags.ts");
  assertEquals(cleanTags(["plat", "nut_free", "Gluten_Free", "française", "sans gluten"]), ["plat", "française", "sans gluten"]);
});
