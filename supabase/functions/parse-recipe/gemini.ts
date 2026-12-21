// functions/parse-recipe/gemini.ts
// Extraction d'une recette par Gemini (design §6.2) : prompt et schéma de recette, nettoyage
// tolérant de la réponse (sanitize.ts). Le moteur robuste (modèles, réglages, délais, diagnostic)
// est partagé : ../_shared/gemini.ts.

import { type GeminiHttp, type InlineImage, type Validation } from "../_shared/gemini.ts";
import { type AiCallContext, callAiJson } from "../_shared/ai.ts";
import { GEMINI_JSON_SCHEMA, ParsedRecipe, ParsedRecipeSchema } from "./schema.ts";
import { systemPrompt, userMessage, type UserMessageParts } from "./prompt.ts";
import { sanitizeRecipe } from "./sanitize.ts";
import { type FoundRecipe, onlyRule, readFound, SEVERAL_RULES, withFound } from "./several.ts";
import { safeDietFlags, safeDietTags } from "../_shared/diet.ts";

export * from "../_shared/gemini.ts";

export interface GeminiParams {
  locale: string;
  /** Étiquettes déjà employées par l'utilisateur (cohérence des filtres). */
  knownTags?: string[];
  parts: UserMessageParts;
  /** Plusieurs recettes acceptées : la liste des recettes repérées est demandée ([GeminiOutcome.found]). */
  several?: boolean;
  /** Titre de la seule recette à extraire d'une source qui en contient plusieurs. */
  only?: string;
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
  /** Recettes repérées ; vide sans [GeminiParams.several]. */
  found: FoundRecipe[];
  trace: string;
}

/** Réponse quelconque → recette valide (nettoyée champ par champ), ou raison du refus. */
export function validateRecipe(raw: unknown): Validation<ParsedRecipe> {
  const recipe = sanitizeRecipe(raw);
  if (!recipe) return { ok: false, reason: "schema_not_object" };
  const result = ParsedRecipeSchema.safeParse(recipe);
  if (result.success) {
    // Régimes contredits par un ingrédient (quiche aux lardons « sans porc ») : retirés.
    const names = result.data.ingredients.map((i) => `${i.name} ${i.note ?? ""}`);
    const value = { ...result.data, diet_flags: safeDietFlags(result.data.diet_flags, names), tags: safeDietTags(result.data.tags, names) };
    return { ok: true, value };
  }
  const issue = result.error.issues[0];
  return { ok: false, reason: `schema_${issue?.path.join(".") || "root"}_${issue?.code ?? "unknown"}` };
}

export async function callGemini(
  params: GeminiParams,
  http: GeminiHttp = fetch,
  ctx: Omit<AiCallContext, "geminiHttp"> = { fn: "parse-recipe", action: "parse" },
): Promise<GeminiOutcome> {
  const several = !!params.several && !params.only;
  const extraRules = params.only ? onlyRule(params.only) : several ? SEVERAL_RULES : "";
  const { value, trace } = await callAiJson(
    {
      prompt: `${systemPrompt(params.locale, params.knownTags, extraRules)}\n\n${userMessage(params.parts)}`,
      schema: several ? withFound(GEMINI_JSON_SCHEMA) : GEMINI_JSON_SCHEMA,
      validate: (raw: unknown): Validation<{ recipe: ParsedRecipe; found: FoundRecipe[] }> => {
        const recipe = validateRecipe(raw);
        return recipe.ok ? { ok: true, value: { recipe: recipe.value, found: several ? readFound(raw) : [] } } : recipe;
      },
      ...(params.images?.length
        ? { images: params.images, attemptTimeoutMs: IMAGE_ATTEMPT_TIMEOUT_MS, budgetMs: IMAGE_BUDGET_MS }
        : {}),
    },
    { ...ctx, geminiHttp: http },
  );
  return { ...value, trace };
}
