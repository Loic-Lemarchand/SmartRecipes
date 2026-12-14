// functions/ai-selftest/index.ts
// Test automatique de TOUTES les fonctions d'IA (demandé le 2026-11-09 : « lance toi-même les tests
// des photos, de Mon frigo et de chaque fonction d'IA au lieu de me faire tester »).
// Appelle les vrais cœurs des fonctions (handleParse, handleRecipeAi, handleTidy, relecture de la
// communauté) avec les vrais prompts, modèles et replis, mais avec une base SIMULÉE : aucune
// écriture, aucun quota consommé, aucune donnée d'utilisateur lue. Les jetons consommés sont
// renvoyés dans la réponse (au lieu du journal `ai_usage`).
// Protégé par un jeton (seule son empreinte est ici ; le jeton est dans supabase/.selftest-token,
// ignoré par git). Sans jeton valide : 403, aucun appel d'IA.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError } from "../_shared/errors.ts";
import { aiTest, callAiJson } from "../_shared/ai.ts";
import { mammouthTest } from "../_shared/mammouth.ts";
import { workersAiTest } from "../_shared/workersai.ts";
import { handleParse } from "../parse-recipe/index.ts";
import { handleRecipeAi } from "../recipe-ai/index.ts";
import { handleTidy } from "../tidy-shopping-list/index.ts";
import { REVIEW_SCHEMA, reviewPrompt, validateReview } from "../community-publish/review.ts";
import type { PublicContent } from "../community-publish/content.ts";

const TOKEN_SHA256 = "64858bb318dc85089b12acfd3ac063d1f7926e2c2de422e43be8e54795ccf2d1";
const TEST_USER = "00000000-0000-4000-8000-000000000000";
const PROVIDERS = new Set(["mammouth", "gemini", "cloudflare"]);

async function sha256(text: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

/** Base simulée : quota toujours accordé, profil administrateur, journal capturé en mémoire. */
function fakeAdmin(usages: Record<string, unknown>[]): SupabaseClient {
  const done = (data: unknown) => Promise.resolve({ data, error: null });
  const query = {
    select: () => query,
    eq: () => query,
    maybeSingle: () => done({ role: "admin" }),
  };
  return {
    rpc: (name: string) => done(name === "consume_ai_quota" ? [{ allowed: true, used: 0 }] : true),
    from: () => ({
      insert: (row: Record<string, unknown>) => {
        usages.push(row);
        return done(null);
      },
      ...query,
    }),
  } as unknown as SupabaseClient;
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return json({ error: "method" }, 405);
  // deno-lint-ignore no-explicit-any
  const body: any = await req.json().catch(() => null);
  if (!body || typeof body.token !== "string" || (await sha256(body.token)) !== TOKEN_SHA256) {
    return json({ error: "forbidden" }, 403);
  }
  // Fournisseur des tâches texte pour cet essai (comparaison Mammouth / Gemini).
  // Les secrets ne sont pas modifiables à l'exécution : réglages en mémoire, remis à zéro après l'essai.
  aiTest.textProvider = PROVIDERS.has(body.provider) ? body.provider : undefined;

  // Délai Mammouth pour cet essai (mesure de la vitesse sur les longues recettes).
  mammouthTest.timeoutMs = Math.min(Number(body.mammouthTimeoutMs) || 0, 120_000);
  mammouthTest.model = typeof body.model === "string" ? body.model : "";
  workersAiTest.model = typeof body.cfModel === "string" ? body.cfModel : "";
  workersAiTest.timeoutMs = typeof body.cfTimeoutMs === "number"
    ? Math.min(body.cfTimeoutMs, 120000)
    : 0;
  const usages: Record<string, unknown>[] = [];
  const deps = { admin: fakeAdmin(usages), userId: TEST_USER, guest: false };
  const started = Date.now();
  try {
    let result: unknown;
    switch (body.fn) {
      case "parse-recipe":
        result = await handleParse(body.payload, deps);
        break;
      case "recipe-ai":
        result = await handleRecipeAi(body.payload, deps);
        break;
      case "tidy-shopping-list":
        result = await handleTidy(body.payload, deps);
        break;
      case "review": {
        const content = body.payload.content as PublicContent;
        const candidates = body.payload.candidates ?? [];
        result = await callAiJson(
          {
            prompt: reviewPrompt(content, candidates, content.language),
            schema: REVIEW_SCHEMA,
            validate: (raw) => validateReview(raw, candidates.length, content.title),
          },
          { admin: deps.admin, userId: TEST_USER, fn: "community-publish", action: "review" },
        );
        break;
      }
      default:
        return json({ error: "bad_fn" }, 400);
    }
    return json({ ok: true, ms: Date.now() - started, usages, result });
  } catch (e) {
    const code = e instanceof AppError ? e.code : "UNEXPECTED";
    const hint = e instanceof AppError ? String(e.extras.hint ?? "") : String(e).slice(0, 300);
    return json({ ok: false, ms: Date.now() - started, usages, code, hint });
  } finally {
    aiTest.textProvider = undefined;
    mammouthTest.timeoutMs = 0;
    mammouthTest.model = "";
    workersAiTest.model = "";
    workersAiTest.timeoutMs = 0;
  }
});
