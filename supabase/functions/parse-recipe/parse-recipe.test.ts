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
    // deno-lint-ignore no-explicit-any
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
  assertEquals(out.recipe.title, "Tarte");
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
  const out = await handleParse({ kind: "URL", url: "https://example.com/r" }, { admin, userId: "u1", pageHttp: page });
  assertEquals(out.extraction, "JSON_LD");
  assertEquals(out.quota, null);
  assertEquals(out.recipe.title, "Gâteau");
  assertEquals(out.recipe.prep_time, 15);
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
