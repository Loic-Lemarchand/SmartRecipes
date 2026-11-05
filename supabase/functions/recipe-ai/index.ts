// functions/recipe-ai/index.ts
// Fonctions IA lourdes du mode IA avancée (future offre payante), par-dessus l'analyse des imports :
// - illustrate : dessin simple façon logo pour une recette sans photo → { image: {mime, data_base64} }
// - ask : assistant du mode cuisine → { answer }
// - enrich : étiquettes, régimes, cuisine, difficulté → { enrichment }
// - nutrition : estimation par personne → { nutrition }
// Chaque appel consomme une unité du quota IA, remboursée en cas d'échec.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { logInfo, logWarn, userHash } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { callGeminiJson, type GeminiHttp } from "../_shared/gemini.ts";
import { generateImage } from "../_shared/gemini-image.ts";
import { cleanTags, withDerivedTags } from "../_shared/tags.ts";
import { GEMINI_JSON_SCHEMA, type ParsedRecipe } from "../parse-recipe/schema.ts";
import { validateRecipe } from "../parse-recipe/gemini.ts";
import { SVG_SCHEMA, svgPrompt, validateSvg } from "./svg.ts";
import { generatePrompt, PANTRY_SCHEMA, type PantryItem, pantryPrompt, validatePantry } from "./pantry.ts";
import { consumeQuota, refundQuota } from "../parse-recipe/quota.ts";
import {
  ASK_SCHEMA,
  askPrompt,
  ENRICH_SCHEMA,
  type Enrichment,
  enrichPrompt,
  illustratePrompt,
  InputSchema,
  type Nutrition,
  NUTRITION_SCHEMA,
  nutritionPrompt,
  validateAsk,
  validateEnrich,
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
  geminiHttp?: GeminiHttp;
}

export type RecipeAiOk =
  & { action: string; diagnostics: string }
  & (
    | { image: { mime: string; data_base64: string } }
    | { svg: string }
    | { answer: string }
    | { enrichment: Enrichment }
    | { nutrition: Nutrition }
    | { items: PantryItem[] }
    | { recipe: ParsedRecipe }
  );

/** Cœur de la fonction, indépendant du transport (testable avec un Gemini simulé). */
export async function handleRecipeAi(body: unknown, deps: RecipeAiDeps): Promise<RecipeAiOk> {
  const parsed = InputSchema.safeParse(body);
  if (!parsed.success) throw new AppError("INVALID_INPUT");
  const input = parsed.data;

  await consumeQuota(deps.admin, deps.userId);
  try {
    switch (input.action) {
      case "illustrate": {
        // Modèles d'image d'abord (rendu plus riche), puis repli : le modèle texte dessine un SVG.
        let imageTrace = "img:none";
        try {
          const image = await generateImage(illustratePrompt(input), deps.geminiHttp, Date.now, IMAGE_TRY_BUDGET_MS);
          return { action: input.action, image: { mime: image.mime, data_base64: image.data }, diagnostics: image.trace };
        } catch (e) {
          if (!(e instanceof AppError)) throw e;
          imageTrace = `img:${e.code}:${String(e.extras.hint ?? "").slice(0, 60)}`;
        }
        const { value, trace } = await callGeminiJson(
          { prompt: svgPrompt(input), schema: SVG_SCHEMA, validate: validateSvg, budgetMs: SVG_BUDGET_MS },
          deps.geminiHttp,
        );
        return { action: input.action, svg: value, diagnostics: `${imageTrace}|svg:${trace}` };
      }
      case "ask": {
        const { value, trace } = await callGeminiJson(
          { prompt: askPrompt(input), schema: ASK_SCHEMA, validate: validateAsk },
          deps.geminiHttp,
        );
        return { action: input.action, answer: value.answer, diagnostics: trace };
      }
      case "enrich": {
        const { value, trace } = await callGeminiJson(
          { prompt: enrichPrompt(input), schema: ENRICH_SCHEMA, validate: validateEnrich },
          deps.geminiHttp,
        );
        return { action: input.action, enrichment: value, diagnostics: trace };
      }
      case "pantry": {
        const { value, trace } = await callGeminiJson(
          {
            prompt: pantryPrompt(input),
            schema: PANTRY_SCHEMA,
            validate: validatePantry,
            images: (input.images ?? []).map((data) => ({ mime: "image/jpeg", data })),
            attemptTimeoutMs: IMAGE_ATTEMPT_TIMEOUT_MS,
            budgetMs: IMAGE_BUDGET_MS,
          },
          deps.geminiHttp,
        );
        return { action: input.action, items: value, diagnostics: trace };
      }
      case "generate": {
        const { value, trace } = await callGeminiJson(
          { prompt: generatePrompt(input), schema: GEMINI_JSON_SCHEMA, validate: validateRecipe },
          deps.geminiHttp,
        );
        if (value.ingredients.length === 0 || value.steps.length === 0) {
          throw new AppError("NO_RECIPE_FOUND", { hint: "generate_empty" });
        }
        const steps = [...value.steps].sort((a, b) => a.order - b.order).map((s, i) => ({ ...s, order: i + 1 }));
        const recipe = { ...value, steps, image_url: null, source_url: null, tags: withDerivedTags(cleanTags(value.tags), value, input.locale) };
        return { action: input.action, recipe, diagnostics: trace };
      }
      case "nutrition": {
        const { value, trace } = await callGeminiJson(
          { prompt: nutritionPrompt(input), schema: NUTRITION_SCHEMA, validate: (raw) => validateNutrition(raw, input) },
          deps.geminiHttp,
        );
        return { action: input.action, nutrition: value, diagnostics: trace };
      }
    }
  } catch (e) {
    await refundQuota(deps.admin, deps.userId);
    throw e;
  }
}

if (import.meta.main) {
  Deno.serve(async (req: Request) => {
    const started = Date.now();
    try {
      const contentLength = Number(req.headers.get("Content-Length") ?? "0");
      if (contentLength > MAX_BODY_BYTES) return errorResponse("PAYLOAD_TOO_LARGE");
      const user = await requireUser(req);
      const body = await req.json().catch(() => ({}));
      const result = await handleRecipeAi(body, { admin: supabaseAdmin(), userId: user.id });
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
  });
}
