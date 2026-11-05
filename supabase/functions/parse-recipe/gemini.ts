// functions/parse-recipe/gemini.ts
// Extraction d'une recette par Gemini (design §6.2) : prompt et schéma de recette, nettoyage
// tolérant de la réponse (sanitize.ts). Le moteur robuste (modèles, réglages, délais, diagnostic)
// est partagé : ../_shared/gemini.ts.

import { callGeminiJson, type GeminiHttp, type InlineImage, type Validation } from "../_shared/gemini.ts";
import { GEMINI_JSON_SCHEMA, ParsedRecipe, ParsedRecipeSchema } from "./schema.ts";
import { systemPrompt, userMessage, type UserMessageParts } from "./prompt.ts";
import { sanitizeRecipe } from "./sanitize.ts";

export * from "../_shared/gemini.ts";

export interface GeminiParams {
  locale: string;
  /** Étiquettes déjà employées par l'utilisateur (cohérence des filtres). */
  knownTags?: string[];
  parts: UserMessageParts;
  /** Photos ou captures d'écran de la recette, dans l'ordre. */
  images?: InlineImage[];
}

// Lire des images prend plus de temps qu'un texte : 35 s par essai, 50 s au total (le téléphone
// attend 60 s, la fonction peut tourner 150 s).
const IMAGE_ATTEMPT_TIMEOUT_MS = 35_000;
const IMAGE_BUDGET_MS = 50_000;

/** Recette et trace des essais (« d:… » modèles découverts, puis « modèle:résultat@ms »). */
export interface GeminiOutcome {
  recipe: ParsedRecipe;
  trace: string;
}

/** Réponse quelconque → recette valide (nettoyée champ par champ), ou raison du refus. */
export function validateRecipe(raw: unknown): Validation<ParsedRecipe> {
  const recipe = sanitizeRecipe(raw);
  if (!recipe) return { ok: false, reason: "schema_not_object" };
  const result = ParsedRecipeSchema.safeParse(recipe);
  if (result.success) return { ok: true, value: result.data };
  const issue = result.error.issues[0];
  return { ok: false, reason: `schema_${issue?.path.join(".") || "root"}_${issue?.code ?? "unknown"}` };
}

export async function callGemini(
  params: GeminiParams,
  http: GeminiHttp = fetch,
  now: () => number = Date.now,
): Promise<GeminiOutcome> {
  const { value, trace } = await callGeminiJson(
    {
      prompt: `${systemPrompt(params.locale, params.knownTags)}\n\n${userMessage(params.parts)}`,
      schema: GEMINI_JSON_SCHEMA,
      validate: validateRecipe,
      ...(params.images?.length
        ? { images: params.images, attemptTimeoutMs: IMAGE_ATTEMPT_TIMEOUT_MS, budgetMs: IMAGE_BUDGET_MS }
        : {}),
    },
    http,
    now,
  );
  return { recipe: value, trace };
}
