// functions/_shared/deepseek.ts
// DeepSeek (demandé le 2026-11-07), fournisseur de secours ou au choix pour les tâches TEXTE :
// API compatible OpenAI (`/chat/completions`), mode JSON (`response_format: json_object`), schéma
// décrit dans le prompt et réponse nettoyée par la même validation tolérante que Gemini. Pas
// d'images (photos, frigo, illustration) : celles-ci restent chez Gemini.
// Secrets : DEEPSEEK_API_KEY (obligatoire pour l'utiliser), DEEPSEEK_MODEL (défaut deepseek-v4-flash).
// Les données envoyées (texte de la recette, question) sont traitées par DeepSeek, en Chine.

import { AppError } from "./errors.ts";
import { stripFences, type GeminiHttp, invalid, type JsonOutcome, type JsonTask } from "./gemini.ts";
import { addUsage, emptyUsage } from "./usage.ts";
import { isAllowedModel } from "./model-guard.ts";

export const DEFAULT_DEEPSEEK_MODEL = "deepseek-v4-flash";
const BASE_URL = "https://api.deepseek.com";
const ATTEMPT_TIMEOUT_MS = 25_000;

export function deepseekAvailable(): boolean {
  return !!Deno.env.get("DEEPSEEK_API_KEY");
}

/**
 * Heures pleines de DeepSeek (tarif doublé) : 01:00–04:00 et 06:00–10:00 UTC, du lundi au vendredi.
 */
export function deepseekPeak(at: Date = new Date()): boolean {
  const day = at.getUTCDay();
  if (day === 0 || day === 6) return false;
  const hour = at.getUTCHours();
  return (hour >= 1 && hour < 4) || (hour >= 6 && hour < 10);
}

export async function callDeepSeekJson<T>(
  task: JsonTask<T>,
  http: GeminiHttp = fetch,
): Promise<JsonOutcome<T>> {
  const apiKey = Deno.env.get("DEEPSEEK_API_KEY");
  if (!apiKey) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: "deepseek_key_missing" });
  if ((task.images?.length ?? 0) > 0 || task.imageBase64) {
    throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: "deepseek_no_images" });
  }
  // Garde-fou de coût : un DEEPSEEK_MODEL non autorisé (model-guard.ts) est ignoré.
  const wanted = Deno.env.get("DEEPSEEK_MODEL") || DEFAULT_DEEPSEEK_MODEL;
  const model = isAllowedModel(wanted) ? wanted : DEFAULT_DEEPSEEK_MODEL;
  const usage = emptyUsage("deepseek", model);
  const trail: string[] = [];
  // Mode sans réflexion d'abord (moins de jetons facturés) ; si l'API refuse ce réglage, sans.
  for (const noThinking of [true, false]) {
    const started = Date.now();
    const result = await attempt(http, apiKey, model, task, noThinking, usage);
    const ms = Math.round(Date.now() - started);
    trail.push(`ds-${model.replace(/^deepseek-/, "")}${noThinking ? "" : "~t"}:${result.ok ? "ok" : result.reason}@${ms}`);
    if (result.ok) return { value: result.value, trace: trail.join(","), usage };
    if (!(result.reason === "400" && noThinking)) {
      const reason = `${result.reason}|${trail.join(",")}`;
      if (result.reason === "timeout") throw new AppError("AI_TIMEOUT", { hint: reason.slice(0, 160) });
      if (result.transient) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: reason.slice(0, 160) });
      throw invalid(reason);
    }
  }
  throw invalid(`deepseek_exhausted|${trail.join(",")}`);
}

type DsAttempt<T> = { ok: true; value: T } | { ok: false; reason: string; transient: boolean };

async function attempt<T>(
  http: GeminiHttp,
  apiKey: string,
  model: string,
  task: JsonTask<T>,
  noThinking: boolean,
  usage: ReturnType<typeof emptyUsage>,
): Promise<DsAttempt<T>> {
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
    stream: false,
  };
  if (noThinking) body.thinking = { type: "disabled" };

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), task.attemptTimeoutMs ?? ATTEMPT_TIMEOUT_MS);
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
    return { ok: false, reason: String(status), transient: status === 429 || status >= 500 || status === 402 };
  }
  // deno-lint-ignore no-explicit-any
  const json: any = await response.json().catch(() => null);
  const u = json?.usage;
  const n = (v: unknown) => (typeof v === "number" && Number.isFinite(v) && v > 0 ? Math.round(v) : 0);
  addUsage(usage, {
    inputTokens: n(u?.prompt_tokens),
    cachedTokens: n(u?.prompt_cache_hit_tokens),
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
