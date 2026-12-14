// functions/_shared/mammouth.ts
// Mammouth AI (choisi le 2026-11-09 après l'essai maison) : fournisseur par défaut des tâches TEXTE
// quand MAMMOUTH_API_KEY est défini. API compatible OpenAI (`/v1/chat/completions`), mode JSON,
// schéma décrit dans le prompt, réponse nettoyée par la même validation tolérante que Gemini.
// Modèle par défaut : Gemini 2.5 Flash-Lite (essais du 2026-11-09 sur 13 recettes, deux passes, chemin
// réel : 26/26 réponses, 98 % de justesse, ~0,0005 $ par import, 1,9 s en médiane et 3,8 s au pire ;
// GPT-6 Luna : réponses JSON parfois cassées et jusqu'à 23 s sur une longue recette ; GPT-4.1 nano :
// étapes inventées ; Mistral Small 3.2 : 8 réponses sur 26 au-delà de 10 s).
// Pas d'images (photos, frigo, illustration) : elles restent chez Gemini.
// Secrets : MAMMOUTH_API_KEY (obligatoire pour l'utiliser), MAMMOUTH_MODEL (défaut gemini-2.5-flash-lite),
// MAMMOUTH_MODEL_LIGHT (petites tâches, défaut gpt-6-luna).
// Les données envoyées (texte de la recette, question) sont traitées par Mammouth (France) et par
// l'éditeur du modèle (Google pour Gemini, OpenAI pour Luna ; États-Unis).

import { AppError } from "./errors.ts";
import { type GeminiHttp, invalid, type JsonOutcome, type JsonTask, stripFences } from "./gemini.ts";
import { addUsage, emptyUsage } from "./usage.ts";
import { isAllowedModel } from "./model-guard.ts";

export const DEFAULT_MAMMOUTH_MODEL = "gemini-2.5-flash-lite";
/**
 * Petites tâches (gamme « light » : étiquettes, nutrition, assistant, mots-clés, courses) : GPT-6 Luna,
 * plus juste que Flash-Lite sur ces jugements (essai : quiche aux lardons « sans porc », 550 kcal) et
 * rapide sur les réponses courtes (0,6 à 2,2 s).
 */
export const DEFAULT_MAMMOUTH_LIGHT_MODEL = "gpt-6-luna";
const BASE_URL = "https://api.mammouth.ai/v1";
/** Délai par essai (MAMMOUTH_TIMEOUT_MS) : une longue recette (30 ingrédients) demande ~2 000 jetons. */
const ATTEMPT_TIMEOUT_MS = 15_000;
/** Réglages modifiables par le test automatique (ai-selftest) ; jamais en usage normal. */
export const mammouthTest = { timeoutMs: 0, model: "" };
const attemptTimeout = () =>
  mammouthTest.timeoutMs || Number(Deno.env.get("MAMMOUTH_TIMEOUT_MS")) || ATTEMPT_TIMEOUT_MS;

export function mammouthAvailable(): boolean {
  return !!Deno.env.get("MAMMOUTH_API_KEY");
}

/**
 * Pause après un refus (2026-11-09, essai de charge : Mammouth refuse parfois des appels simultanés
 * à Flash-Lite, et le refus 429 n'arrive qu'après 5 à 11 s). Après un refus, une panne ou un délai
 * dépassé, le modèle est sauté pendant [PAUSE_MS] : les appels suivants vont tout de suite chez Google
 * (Gemini en direct) au lieu d'attendre un nouveau refus. Mémoire de l'instance de la fonction.
 */
export const PAUSE_MS = 30_000;
const pausedUntil = new Map<string, number>();

export function mammouthPaused(model: string, now = Date.now()): boolean {
  return (pausedUntil.get(model) ?? 0) > now;
}

export function pauseMammouth(model: string, now = Date.now()): void {
  pausedUntil.set(model, now + PAUSE_MS);
}

/** Pour les tests. */
export function resetMammouthPauses(): void {
  pausedUntil.clear();
}

export async function callMammouthJson<T>(
  task: JsonTask<T>,
  http: GeminiHttp = fetch,
): Promise<JsonOutcome<T>> {
  const apiKey = Deno.env.get("MAMMOUTH_API_KEY");
  if (!apiKey) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: "mammouth_key_missing" });
  if ((task.images?.length ?? 0) > 0 || task.imageBase64) {
    throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: "mammouth_no_images" });
  }
  // Garde-fou de coût : un MAMMOUTH_MODEL non autorisé (model-guard.ts) est ignoré.
  const light = task.tier === "light";
  const fallback = light ? DEFAULT_MAMMOUTH_LIGHT_MODEL : DEFAULT_MAMMOUTH_MODEL;
  const wanted = mammouthTest.model ||
    (light ? Deno.env.get("MAMMOUTH_MODEL_LIGHT") : Deno.env.get("MAMMOUTH_MODEL")) || fallback;
  const model = isAllowedModel(wanted) ? wanted : fallback;
  // Refus récent : Google tout de suite (l'erreur fait passer à Gemini en direct sans attendre).
  if (mammouthPaused(model)) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 30, hint: `mm-${model}:paused` });
  const usage = emptyUsage("mammouth", model);
  const trail: string[] = [];
  // Réflexion coupée d'abord (moins de jetons, deux fois plus rapide) ; si l'API refuse ce réglage, sans.
  for (const noReasoning of [true, false]) {
    const started = Date.now();
    const result = await attempt(http, apiKey, model, task, noReasoning, usage);
    const ms = Math.round(Date.now() - started);
    trail.push(`mm-${model}${noReasoning ? "" : "~r"}:${result.ok ? "ok" : result.reason}@${ms}`);
    if (result.ok) return { value: result.value, trace: trail.join(","), usage };
    if (!(result.reason === "400" && noReasoning)) {
      const reason = `${result.reason}|${trail.join(",")}`;
      // Refus (429), crédit épuisé (402), panne (5xx), délai dépassé : pause du modèle.
      if (result.transient && !mammouthTest.timeoutMs) pauseMammouth(model);
      if (result.reason === "timeout") throw new AppError("AI_TIMEOUT", { hint: reason.slice(0, 160) });
      if (result.transient) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: reason.slice(0, 160) });
      throw invalid(reason);
    }
  }
  throw invalid(`mammouth_exhausted|${trail.join(",")}`);
}

type MmAttempt<T> = { ok: true; value: T } | { ok: false; reason: string; transient: boolean };

async function attempt<T>(
  http: GeminiHttp,
  apiKey: string,
  model: string,
  task: JsonTask<T>,
  noReasoning: boolean,
  usage: ReturnType<typeof emptyUsage>,
): Promise<MmAttempt<T>> {
  const body: Record<string, unknown> = {
    model,
    messages: [
      { role: "system", content: "Réponds uniquement par un objet JSON valide, sans texte autour." },
      {
        role: "user",
        content: `${task.prompt}\n\nSchéma JSON attendu (respecte exactement ces clés) :\n${JSON.stringify(task.schema)}`,
      },
    ],
    response_format: { type: "json_object" },
    temperature: 0.2,
    max_tokens: 8192,
  };
  // Réglage propre aux modèles à réflexion d'OpenAI ; les autres n'en ont pas (évite un essai refusé).
  if (noReasoning && /^gpt-[56]/.test(model)) body.reasoning_effort = "none";

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), task.attemptTimeoutMs ?? attemptTimeout());
  let response: Response;
  try {
    response = await http(`${BASE_URL}/chat/completions`, {
      method: "POST",
      headers: { "Content-Type": "application/json", "Authorization": `Bearer ${apiKey}` },
      body: JSON.stringify(body),
      signal: controller.signal,
    });
  } catch (e) {
    const aborted = e instanceof DOMException && e.name === "AbortError";
    return { ok: false, reason: aborted ? "timeout" : "network", transient: true };
  } finally {
    clearTimeout(timer);
  }
  if (!response.ok) {
    await response.body?.cancel().catch(() => {});
    const status = response.status;
    // 402 : crédit Mammouth épuisé ; 429 : trop de requêtes ; 5xx : panne. Gemini prend le relais.
    return { ok: false, reason: String(status), transient: status === 429 || status >= 500 || status === 402 };
  }
  // deno-lint-ignore no-explicit-any
  const json: any = await response.json().catch(() => null);
  const u = json?.usage;
  const n = (v: unknown) => (typeof v === "number" && Number.isFinite(v) && v > 0 ? Math.round(v) : 0);
  addUsage(usage, {
    inputTokens: n(u?.prompt_tokens),
    cachedTokens: n(u?.prompt_tokens_details?.cached_tokens),
    outputTokens: n(u?.completion_tokens),
  });
  const text = json?.choices?.[0]?.message?.content;
  if (typeof text !== "string") return { ok: false, reason: "no_text", transient: false };
  let parsed: unknown;
  try {
    parsed = JSON.parse(stripFences(text));
  } catch {
    return { ok: false, reason: "json_parse", transient: false };
  }
  const result = task.validate(parsed);
  return result.ok ? { ok: true, value: result.value } : { ok: false, reason: result.reason, transient: false };
}
