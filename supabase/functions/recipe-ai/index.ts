// functions/recipe-ai/index.ts
// Fonctions IA lourdes du mode IA avancée (future offre payante), par-dessus l'analyse des imports :
// - illustrate : dessin simple façon logo pour une recette sans photo → { image: {mime, data_base64} }
// - ask : assistant du mode cuisine → { answer, actions } (actions : minuteurs à lancer en un geste)
// - revise : atelier de la recette (avis, modifications en discutant) → { answer, proposal, suggestions }
// - enrich : étiquettes, régimes, cuisine, difficulté → { enrichment }
// - nutrition : estimation par personne → { nutrition }
// - keywords : requêtes anglaises de recherche de photos libres de droits → { queries }
// Chaque appel consomme une unité du quota IA, remboursée en cas d'échec.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { logInfo, logWarn, userHash } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { withSiteCors } from "../_shared/cors.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { type GeminiHttp, type JsonTask } from "../_shared/gemini.ts";
import { callAiJson } from "../_shared/ai.ts";
import { emptyUsage, logUsage } from "../_shared/usage.ts";
import { generateImage } from "../_shared/gemini-image.ts";
import { cleanTags, withDerivedTags } from "../_shared/tags.ts";
import { safeDietFlags, safeDietTags } from "../_shared/diet.ts";
import { GEMINI_JSON_SCHEMA, type ParsedRecipe } from "../parse-recipe/schema.ts";
import { validateRecipe } from "../parse-recipe/gemini.ts";
import type { Action } from "../_shared/actions.ts";
import { type Proposal, REVISE_SCHEMA, validateRevise } from "./revise.ts";
import { SVG_SCHEMA, svgPrompt, validateSvg } from "./svg.ts";
import { generatePrompt, PANTRY_SCHEMA, type PantryItem, pantryPrompt, validatePantry } from "./pantry.ts";
import { consumeQuota, refundQuota } from "../parse-recipe/quota.ts";
import {
  askPrompt,
  askSchema,
  ENRICH_SCHEMA,
  type Enrichment,
  enrichPrompt,
  illustratePrompt,
  InputSchema,
  KEYWORDS_SCHEMA,
  keywordsPrompt,
  type Nutrition,
  NUTRITION_SCHEMA,
  nutritionPrompt,
  reviseTaskPrompt,
  validateAsk,
  validateEnrich,
  validateKeywords,
  validateNutrition,
} from "./tasks.ts";

// Jusqu'à 4 photos de 2 Mo (base64) pour « pantry ».
const MAX_BODY_BYTES = 12 * 1024 * 1024;
// Lire des photos prend plus de temps qu'un texte (comme parse-recipe).
const IMAGE_ATTEMPT_TIMEOUT_MS = 35_000;
const IMAGE_BUDGET_MS = 50_000;
// Illustration : 20 s pour un modèle d'image, puis 25 s pour le dessin SVG (le téléphone attend 60 s).
const IMAGE_TRY_BUDGET_MS = 20_000;
const SVG_BUDGET_MS = 25_000;

export interface RecipeAiDeps {
  admin: SupabaseClient;
  userId: string;
  /** Invité sans compte : quota d'IA réduit. */
  guest?: boolean;
  geminiHttp?: GeminiHttp;
}

export type RecipeAiOk =
  & { action: string; diagnostics: string }
  & (
    | { image: { mime: string; data_base64: string } }
    | { svg: string }
    | { answer: string; actions: Action[] }
    | { answer: string; proposal: Proposal | null; suggestions: string[] }
    | { enrichment: Enrichment }
    | { nutrition: Nutrition }
    | { items: PantryItem[] }
    | { recipe: ParsedRecipe }
    | { queries: string[] }
  );

/**
 * Coût de l'IA : images générées limitées par jour et par utilisateur (AI_DAILY_IMAGE_LIMIT, 3 par
 * défaut ; 0 = jamais) ; au-delà, l'illustration est dessinée en SVG (bien moins cher). En cas
 * d'erreur du compteur, l'image est permise (le quota général reste appliqué).
 */
async function imageAllowed(deps: RecipeAiDeps): Promise<boolean> {
  const limit = Number(Deno.env.get("AI_DAILY_IMAGE_LIMIT") ?? "3");
  if (!(limit > 0)) return false;
  const { data, error } = await deps.admin.rpc("consume_ai_image", { p_user: deps.userId, p_limit: limit });
  return error ? true : data !== false;
}

/**
 * IA avancée (2026-11-08, « je peux encore utiliser l'IA avancée une fois déconnecté de mon compte
 * admin ») : illustrations, assistant de cuisine, atelier de la recette, étiquettes proposées, nutrition, photo du frigo et
 * recette inventée sont vérifiés ICI, côté serveur ; l'interface ne fait que les masquer.
 * Accès selon AI_ADVANCED_ACCESS : « accounts » (défaut, comptes connectés, jamais les invités),
 * « admins » (administrateurs seulement), « premium » (abonnés Faitout Premium, offre-payante.md :
 * `has_premium`, administrateurs compris), « everyone ». Un administrateur y a toujours droit.
 * Les mots-clés de photo libre restent ouverts à tous (fonction de base).
 */
export const ADVANCED_ACTIONS: ReadonlySet<string> = new Set([
  "illustrate",
  "ask",
  "enrich",
  "nutrition",
  "pantry",
  "generate",
  "revise",
]);

export async function requireAdvancedAccess(
  action: string,
  deps: Pick<RecipeAiDeps, "admin" | "userId" | "guest">,
  policy = Deno.env.get("AI_ADVANCED_ACCESS") ?? "accounts",
): Promise<void> {
  if (!ADVANCED_ACTIONS.has(action) || policy === "everyone") return;
  if (deps.guest) throw new AppError("ACCOUNT_REQUIRED", { hint: "advanced_ai" });
  if (policy === "premium") {
    const { data, error } = await deps.admin.rpc("has_premium", { p_user: deps.userId });
    // Erreur de lecture : refus (l'accès n'est jamais donné par défaut).
    if (error || data !== true) throw new AppError("ACCOUNT_REQUIRED", { hint: "advanced_ai_premium" });
    return;
  }
  if (policy !== "admins") return;
  const { data, error } = await deps.admin.from("profiles").select("role").eq("id", deps.userId).maybeSingle();
  // Erreur de lecture : refus (l'accès n'est jamais donné par défaut).
  if (error || data?.role !== "admin") throw new AppError("ACCOUNT_REQUIRED", { hint: "advanced_ai_admins" });
}

/** Cœur de la fonction, indépendant du transport (testable avec un Gemini simulé). */
export async function handleRecipeAi(body: unknown, deps: RecipeAiDeps): Promise<RecipeAiOk> {
  const parsed = InputSchema.safeParse(body);
  if (!parsed.success) throw new AppError("INVALID_INPUT");
  const input = parsed.data;

  // Avant le quota : un refus ne consomme rien.
  await requireAdvancedAccess(input.action, deps);
  await consumeQuota(deps.admin, deps.userId, deps.guest);
  // Coût de l'IA : chaque appel passe par le routeur (fournisseur, gamme, journal des jetons).
  const ai = <T>(task: JsonTask<T>) =>
    callAiJson(task, { admin: deps.admin, userId: deps.userId, fn: "recipe-ai", action: input.action, geminiHttp: deps.geminiHttp });
  try {
    switch (input.action) {
      case "illustrate": {
        // Modèles d'image d'abord (rendu plus riche), puis repli : le modèle texte dessine un SVG.
        let imageTrace = "img:none";
        try {
          if (!(await imageAllowed(deps))) throw new AppError("QUOTA_EXCEEDED", { hint: "image_daily_limit" });
          const image = await generateImage(illustratePrompt(input), deps.geminiHttp, Date.now, IMAGE_TRY_BUDGET_MS);
          await logUsage(
            { admin: deps.admin, userId: deps.userId, fn: "recipe-ai", action: "illustrate" },
            { ...emptyUsage("gemini", image.model), images: 1 },
          );
          return { action: input.action, image: { mime: image.mime, data_base64: image.data }, diagnostics: image.trace };
        } catch (e) {
          if (!(e instanceof AppError)) throw e;
          imageTrace = `img:${e.code}:${String(e.extras.hint ?? "").slice(0, 60)}`;
        }
        const { value, trace } = await ai(
          { prompt: svgPrompt(input), schema: SVG_SCHEMA, validate: validateSvg, budgetMs: SVG_BUDGET_MS, tier: "light" },
        );
        return { action: input.action, svg: value, diagnostics: `${imageTrace}|svg:${trace}` };
      }
      case "ask": {
        const { value, trace } = await ai({ prompt: askPrompt(input), schema: askSchema(input.accepts), validate: validateAsk(input.accepts, {
          ingredientCount: input.recipe!.ingredients.length,
          stepCount: input.recipe!.steps.length,
        }), tier: "light" });
        return { action: input.action, answer: value.answer, actions: value.actions, diagnostics: trace };
      }
      case "revise": {
        // Gamme « standard » : réécrire une recette de façon cohérente dépasse le petit modèle.
        const { value, trace } = await ai({ prompt: reviseTaskPrompt(input), schema: REVISE_SCHEMA, validate: validateRevise(input.recipe!) });
        return { action: input.action, ...value, diagnostics: trace };
      }
      case "enrich": {
        const { value, trace } = await ai({ prompt: enrichPrompt(input), schema: ENRICH_SCHEMA, validate: validateEnrich, tier: "light" });
        // Régimes contredits par un ingrédient (quiche aux lardons « sans porc ») : retirés.
        const names = input.recipe!.ingredients;
        const enrichment = { ...value, diet_flags: safeDietFlags(value.diet_flags, names), tags: safeDietTags(value.tags, names) };
        return { action: input.action, enrichment, diagnostics: trace };
      }
      case "pantry": {
        const { value, trace } = await ai(
          {
            prompt: pantryPrompt(input),
            schema: PANTRY_SCHEMA,
            validate: validatePantry,
            images: (input.images ?? []).map((data) => ({ mime: "image/jpeg", data })),
            attemptTimeoutMs: IMAGE_ATTEMPT_TIMEOUT_MS,
            budgetMs: IMAGE_BUDGET_MS,
          },
        );
        return { action: input.action, items: value, diagnostics: trace };
      }
      case "generate": {
        const { value, trace } = await ai({ prompt: generatePrompt(input), schema: GEMINI_JSON_SCHEMA, validate: validateRecipe });
        if (value.ingredients.length === 0 || value.steps.length === 0) {
          throw new AppError("NO_RECIPE_FOUND", { hint: "generate_empty" });
        }
        const steps = [...value.steps].sort((a, b) => a.order - b.order).map((s, i) => ({ ...s, order: i + 1 }));
        const recipe = { ...value, steps, image_url: null, source_url: null, tags: withDerivedTags(cleanTags(value.tags), value, input.locale) };
        return { action: input.action, recipe, diagnostics: trace };
      }
      case "nutrition": {
        const { value, trace } = await ai({
          prompt: nutritionPrompt(input),
          schema: NUTRITION_SCHEMA,
          validate: (raw) => validateNutrition(raw, input),
          tier: "light",
        });
        return { action: input.action, nutrition: value, diagnostics: trace };
      }
      case "keywords": {
        const { value, trace } = await ai({ prompt: keywordsPrompt(input), schema: KEYWORDS_SCHEMA, validate: validateKeywords, tier: "light" });
        return { action: input.action, queries: value, diagnostics: trace };
      }
    }
  } catch (e) {
    await refundQuota(deps.admin, deps.userId);
    throw e;
  }
}

if (import.meta.main) {
  // CORS : le site (fiche, bibliothèque) appelle aussi cette fonction (site-web.md §3 bis).
  Deno.serve(withSiteCors(async (req: Request) => {
    const started = Date.now();
    try {
      const contentLength = Number(req.headers.get("Content-Length") ?? "0");
      if (contentLength > MAX_BODY_BYTES) return errorResponse("PAYLOAD_TOO_LARGE");
      const user = await requireUser(req);
      const body = await req.json().catch(() => ({}));
      const result = await handleRecipeAi(body, { admin: supabaseAdmin(), userId: user.id, guest: user.anonymous });
      logInfo({
        fn: "recipe-ai",
        event: `${result.action}_ok`,
        reason: result.diagnostics,
        durationMs: Date.now() - started,
        userHash: await userHash(user.id),
      });
      return jsonResponse(result);
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "recipe-ai", event: "ai_error", code: e.code, reason: e.extras.hint, durationMs: Date.now() - started });
        return errorResponse(e.code, e.extras);
      }
      const reason = `unexpected_${e instanceof Error ? e.name : typeof e}`.replace(/[^A-Za-z0-9_]/g, "");
      logWarn({ fn: "recipe-ai", event: "ai_error", code: "UNEXPECTED", reason });
      return errorResponse("AI_INVALID_RESPONSE", { hint: reason });
    }
  }));
}
