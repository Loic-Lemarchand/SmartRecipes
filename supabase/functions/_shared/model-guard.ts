// functions/_shared/model-guard.ts
// Garde-fou de coût (demandé le 2026-11-08 : « bloquer tout appel à un modèle trop cher »).
// SEULS les modèles listés ici peuvent être appelés, quel que soit leur origine : secrets
// (GEMINI_MODEL, GEMINI_MODEL_LIGHT, GEMINI_IMAGE_MODEL, DEEPSEEK_MODEL), valeurs de repli, ou
// modèles proposés par Google. Un nom absent de la liste (alias « latest », nouvelle génération,
// version « pro ») est refusé AVANT tout appel réseau. Ajouter un modèle = modifier ce fichier,
// relire son prix, puis redéployer : jamais par une simple variable d'environnement.

/** Prix en dollars par million de jetons (et par image produite pour les modèles d'image). */
export interface ModelPrice {
  input: number;
  cached: number;
  output: number;
  perImage?: number;
}

/** Plafonds : aucun modèle au-delà ne peut figurer dans la liste (vérifié par les tests). */
export const MAX_INPUT_PER_M = 0.30;
export const MAX_OUTPUT_PER_M = 2.50;
export const MAX_PER_IMAGE = 0.04;

/**
 * Modèles autorisés, nom EXACT → prix (tarifs publics relevés en novembre 2026).
 * Gemini 3.x Flash (0,75 $ / 3,75 $, puis 1,50 $ / 7,50 $ en 2027) et toute version « pro »
 * sont volontairement absents.
 */
export const ALLOWED_MODELS: Readonly<Record<string, ModelPrice>> = {
  "gemini-2.5-flash-lite": { input: 0.10, cached: 0.025, output: 0.40 },
  "gemini-2.5-flash": { input: 0.30, cached: 0.075, output: 2.50 },
  "gemini-2.0-flash": { input: 0.10, cached: 0.025, output: 0.40 },
  "gemini-2.0-flash-lite": { input: 0.075, cached: 0.019, output: 0.30 },
  "gemini-3.1-flash-lite": { input: 0.25, cached: 0.025, output: 1.50 },
  "gemini-3.1-flash-lite-preview": { input: 0.25, cached: 0.025, output: 1.50 },
  // Illustrations : 1 image ≈ 0,039 $.
  "gemini-2.5-flash-image": { input: 0.30, cached: 0.03, output: 2.50, perImage: 0.039 },
  // DeepSeek (inactif tant que la clé n'est pas posée) : tarif de pointe.
  "deepseek-v4-flash": { input: 0.30, cached: 0.006, output: 1.20 },
  // Mammouth AI (2026-11-09), tarif Mammouth = tarif de l'éditeur ; cache non garanti, compté plein tarif.
  "gpt-6-luna": { input: 0.10, cached: 0.10, output: 0.50 },
  "gpt-4.1-nano": { input: 0.10, cached: 0.025, output: 0.40 },
  "mistral-small-3.2-24b-instruct": { input: 0.10, cached: 0.10, output: 0.30 },
  "mistral-small-2603": { input: 0.15, cached: 0.15, output: 0.60 },
  // Cloudflare Workers AI, offre gratuite (dernier secours, 2026-11-09) : 0 $ dans l'allocation du jour ;
  // au-delà l'appel échoue (aucune facturation sans abonnement payant).
  "@cf/mistralai/mistral-small-3.1-24b-instruct": { input: 0, cached: 0, output: 0 },
  "@cf/meta/llama-4-scout-17b-16e-instruct": { input: 0, cached: 0, output: 0 },
  "@cf/meta/llama-3.3-70b-instruct-fp8-fast": { input: 0, cached: 0, output: 0 },
  "@cf/google/gemma-3-12b-it": { input: 0, cached: 0, output: 0 },
  "@cf/qwen/qwen3-30b-a3b-fp8": { input: 0, cached: 0, output: 0 },
};

export function isAllowedModel(model: string): boolean {
  return Object.hasOwn(ALLOWED_MODELS, model);
}

/** Garde les seuls modèles autorisés, dans l'ordre ; les refusés sont renvoyés pour le journal. */
export function allowedOnly(models: string[]): { allowed: string[]; blocked: string[] } {
  const allowed: string[] = [];
  const blocked: string[] = [];
  for (const model of models) (isAllowedModel(model) ? allowed : blocked).push(model);
  return { allowed, blocked };
}

/** Dernier rempart, juste avant l'appel réseau : lève si le modèle n'est pas autorisé. */
export function assertAllowedModel(model: string): void {
  if (!isAllowedModel(model)) throw new Error(`model_blocked:${model.slice(0, 60)}`);
}
