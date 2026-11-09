// functions/_shared/gemini-image.ts
// Génération d'une image par Gemini (mode IA avancée) : modèles « image » découverts pour la clé
// (ListModels, cache 1 h), puis valeurs de repli ; un modèle retiré (404), saturé (429) ou en
// erreur (5xx) passe au suivant ; un réglage refusé (400) est retiré (format carré, puis réponse
// texte + image). Erreurs avec une raison courte et sans contenu (`hint`).

import { AppError } from "./errors.ts";
import { classifyHttpError, type GeminiHttp, geminiBaseUrl, invalid } from "./gemini.ts";
import { allowedOnly } from "./model-guard.ts";

export const IMAGE_FALLBACK_MODELS = ["gemini-2.5-flash-image"];
const ATTEMPT_TIMEOUT_MS = 40_000;
const BUDGET_MS = 55_000;
/** Plus de découverte de modèles (garde-fou de coût) ; gardé pour les tests. */
export function resetImageModelDiscovery(): void {}

/** Réglages essayés dans l'ordre pour un même modèle. */
export const IMAGE_MODES = [
  { modalities: ["IMAGE"], square: true },
  { modalities: ["TEXT", "IMAGE"], square: false },
] as const;

/**
 * Modèles Gemini capables de produire une image (nom contenant « image », generateContent) :
 * « flash » avant « pro » (plus rapides), versions récentes d'abord, prévisualisations ensuite.
 */
export function rankImageModels(models: unknown): string[] {
  if (!Array.isArray(models)) return [];
  const score = (name: string): number => {
    const version = Number(name.match(/gemini-(\d+(?:\.\d+)?)/)?.[1] ?? "0");
    return version * 10 + (name.includes("flash") ? 2 : 0) - (/preview/.test(name) ? 0.5 : 0);
  };
  return models
    // deno-lint-ignore no-explicit-any
    .filter((m: any) => typeof m?.name === "string" && m.supportedGenerationMethods?.includes?.("generateContent"))
    // deno-lint-ignore no-explicit-any
    .map((m: any) => String(m.name).replace(/^models\//, ""))
    .filter((name: string) => name.startsWith("gemini-") && name.includes("image") && !/(tts|audio|live|edit)/.test(name))
    .sort((a: string, b: string) => score(b) - score(a));
}

/**
 * Garde-fou de coût (2026-11-08) : GEMINI_IMAGE_MODEL puis les valeurs de repli, AUTORISÉS seulement
 * (model-guard.ts) ; plus de modèles découverts chez Google (versions « pro » jusqu'à 4 fois plus chères).
 */
export function imageModelChain(env = Deno.env.get("GEMINI_IMAGE_MODEL")): string[] {
  const configured = (env ?? "").split(",").map((m) => m.trim()).filter(Boolean);
  const { allowed, blocked } = allowedOnly([...new Set([...configured, ...IMAGE_FALLBACK_MODELS])]);
  if (blocked.length > 0) console.warn(JSON.stringify({ event: "model_blocked", models: blocked.slice(0, 5) }));
  return allowed;
}

export interface GeneratedImage {
  mime: string;
  data: string;
  /** Modèle qui a produit l'image (coût de l'IA). */
  model: string;
  trace: string;
}

/** Première image d'une réponse generateContent (champ camelCase ou snake_case). */
export function extractImage(body: unknown): { mime: string; data: string } | null {
  // deno-lint-ignore no-explicit-any
  const parts = (body as any)?.candidates?.[0]?.content?.parts;
  if (!Array.isArray(parts)) return null;
  for (const part of parts) {
    const inline = part?.inlineData ?? part?.inline_data;
    const mime = inline?.mimeType ?? inline?.mime_type;
    if (typeof inline?.data === "string" && typeof mime === "string" && mime.startsWith("image/")) {
      return { mime, data: inline.data };
    }
  }
  return null;
}

export async function generateImage(
  prompt: string,
  http: GeminiHttp = fetch,
  now: () => number = Date.now,
  budgetMs: number = BUDGET_MS,
): Promise<GeneratedImage> {
  const apiKey = Deno.env.get("GEMINI_API_KEY");
  if (!apiKey) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: "gemini_key_missing" });
  const deadline = now() + budgetMs;
  const trail: string[] = [];
  let lastReason = "no_attempt";
  let allTransient = true;

  for (const model of imageModelChain()) {
    for (const mode of IMAGE_MODES) {
      const remaining = deadline - now();
      if (remaining <= 0) break;
      const started = now();
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), Math.min(ATTEMPT_TIMEOUT_MS, remaining));
      const generationConfig: Record<string, unknown> = { responseModalities: mode.modalities, temperature: 0.8 };
      if (mode.square) generationConfig.imageConfig = { aspectRatio: "1:1" };
      let decision: "ok" | "relax" | "next" = "next";
      try {
        const response = await http(
          `${geminiBaseUrl()}/v1beta/models/${model}:generateContent`,
          {
            method: "POST",
            headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey },
            body: JSON.stringify({ contents: [{ role: "user", parts: [{ text: prompt }] }], generationConfig }),
            signal: controller.signal,
          },
        );
        const body = await response.json().catch(() => null);
        if (response.ok) {
          const image = extractImage(body);
          if (image) {
            trail.push(`${model.replace(/^gemini-/, "")}:ok@${Math.round(now() - started)}`);
            return { ...image, model, trace: trail.join(",") };
          }
          lastReason = "no_image";
          allTransient = false;
        } else {
          const outcome = classifyHttpError(response.status, body);
          if (outcome.kind === "fatal") throw outcome.error;
          if (outcome.kind === "ok") continue;
          lastReason = outcome.reason;
          if (outcome.kind === "relax") decision = "relax";
          else if (outcome.kind === "next") allTransient &&= outcome.transient;
        }
      } catch (e) {
        if (e instanceof AppError) throw e;
        lastReason = controller.signal.aborted ? "timeout" : "network";
      } finally {
        clearTimeout(timer);
      }
      trail.push(`${model.replace(/^gemini-/, "")}:${lastReason.replace(/^gemini_http_/, "").slice(0, 24)}@${Math.round(now() - started)}`);
      if (decision !== "relax") break; // modèle suivant
    }
  }
  const trace = trail.join(",");
  if (allTransient && lastReason !== "no_image") {
    throw new AppError("AI_UNAVAILABLE", { retryAfterS: 30, hint: trace.slice(0, 160) });
  }
  throw invalid(trace);
}
