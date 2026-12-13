// functions/_shared/workersai.ts
// Cloudflare Workers AI (2026-11-09) : DERNIER secours des tâches TEXTE, après Mammouth puis Gemini
// (et DeepSeek s'il est actif). Offre gratuite (Workers Free) : 10 000 « Neurons » par jour, remis à
// zéro à 00:00 UTC, soit ≈ 75 imports de recette par jour ; au-delà, l'appel échoue (jamais facturé
// sans abonnement payant). Cloudflare n'entraîne pas de modèle sur les contenus et ne les garde pas
// après la réponse (developers.cloudflare.com/workers-ai/platform/data-usage/).
// API compatible OpenAI : https://api.cloudflare.com/client/v4/accounts/{compte}/ai/v1/chat/completions
// Images (2026-12-13, secours du frigo et des photos de recette quand Gemini est en panne) : modèle de
// vision distinct (WORKERS_AI_VISION_MODEL, défaut ci-dessous), images en parties `image_url` (data URL).
// Secrets : CLOUDFLARE_ACCOUNT_ID et CLOUDFLARE_AI_TOKEN (les deux pour l'utiliser), WORKERS_AI_MODEL
// (défaut ci-dessous).

import { AppError } from "./errors.ts";
import {
  type GeminiHttp,
  type InlineImage,
  invalid,
  type JsonOutcome,
  type JsonTask,
  stripFences,
} from "./gemini.ts";
import { addUsage, emptyUsage } from "./usage.ts";
import { isAllowedModel } from "./model-guard.ts";

export const DEFAULT_WORKERS_AI_MODEL = "@cf/mistralai/mistral-small-3.1-24b-instruct";
/** Modèle des tâches avec images : Cloudflare le marque « Vision : oui » (doc lue le 2026-12-13). */
export const DEFAULT_WORKERS_AI_VISION_MODEL = "@cf/meta/llama-4-scout-17b-16e-instruct";
// Essai du 2026-11-09 (13 recettes, une à la fois) : Mistral Small 3.1 répond en 16 s en médiane et
// 34 s au pire (longue recette OCR), 98 % de justesse ; Qwen3 30B : 97 %, oublie des ingrédients en
// anglais ; Gemma 3 12B : refusé (403) ; Llama 3.3 70B : trop lent. 38 s : sous les 60 s qu'attend
// l'application, même après un délai Mammouth dépassé (15 s).
const ATTEMPT_TIMEOUT_MS = 38_000;

/** Réglages modifiables par le test automatique (ai-selftest) ; jamais en usage normal. */
export const workersAiTest = { model: "", timeoutMs: 0 };

export function workersAiAvailable(): boolean {
  return !!Deno.env.get("CLOUDFLARE_ACCOUNT_ID") && !!Deno.env.get("CLOUDFLARE_AI_TOKEN");
}

export async function callWorkersAiJson<T>(
  task: JsonTask<T>,
  http: GeminiHttp = fetch,
): Promise<JsonOutcome<T>> {
  const account = Deno.env.get("CLOUDFLARE_ACCOUNT_ID");
  const token = Deno.env.get("CLOUDFLARE_AI_TOKEN");
  if (!account || !token) {
    throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: "workers_ai_key_missing" });
  }
  const vision = imagesOf(task).length > 0;
  const fallback = vision ? DEFAULT_WORKERS_AI_VISION_MODEL : DEFAULT_WORKERS_AI_MODEL;
  const wanted = workersAiTest.model ||
    Deno.env.get(vision ? "WORKERS_AI_VISION_MODEL" : "WORKERS_AI_MODEL") || fallback;
  const model = isAllowedModel(wanted) ? wanted : fallback;
  const url = `https://api.cloudflare.com/client/v4/accounts/${
    encodeURIComponent(account)
  }/ai/v1/chat/completions`;
  const usage = emptyUsage("cloudflare", model);
  const trail: string[] = [];
  const short = model.replace(/^@cf\/[^/]+\//, "");
  // Mode JSON d'abord ; certains modèles ne l'acceptent pas (400) : sans.
  for (const jsonMode of [true, false]) {
    const started = Date.now();
    const result = await attempt(http, url, token, model, task, jsonMode, usage);
    const ms = Math.round(Date.now() - started);
    trail.push(`cf-${short}${jsonMode ? "" : "~nojson"}:${result.ok ? "ok" : result.reason}@${ms}`);
    if (result.ok) return { value: result.value, trace: trail.join(","), usage };
    if (!(result.reason === "400" && jsonMode)) {
      const reason = `${result.reason}|${trail.join(",")}`;
      if (result.reason === "timeout") {
        throw new AppError("AI_TIMEOUT", { hint: reason.slice(0, 160) });
      }
      if (result.transient) {
        throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: reason.slice(0, 160) });
      }
      throw invalid(reason);
    }
  }
  throw invalid(`workers_ai_exhausted|${trail.join(",")}`);
}

/** Images de la tâche, dans l'ordre (ancien champ `imageBase64` compris). */
function imagesOf(task: JsonTask<unknown>): InlineImage[] {
  return [
    ...(task.imageBase64 ? [{ mime: "image/jpeg", data: task.imageBase64 }] : []),
    ...(task.images ?? []),
  ];
}

type CfAttempt<T> = { ok: true; value: T } | { ok: false; reason: string; transient: boolean };

async function attempt<T>(
  http: GeminiHttp,
  url: string,
  token: string,
  model: string,
  task: JsonTask<T>,
  jsonMode: boolean,
  usage: ReturnType<typeof emptyUsage>,
): Promise<CfAttempt<T>> {
  const body: Record<string, unknown> = {
    model,
    messages: [
      {
        role: "system",
        content: "Réponds uniquement par un objet JSON valide, sans texte autour.",
      },
      { role: "user", content: userContent(task) },
    ],
    temperature: 0.2,
    max_tokens: 4096,
  };
  if (jsonMode) body.response_format = { type: "json_object" };

  const controller = new AbortController();
  const timer = setTimeout(
    () => controller.abort(),
    workersAiTest.timeoutMs || task.attemptTimeoutMs || ATTEMPT_TIMEOUT_MS,
  );
  let response: Response;
  try {
    response = await http(url, {
      method: "POST",
      headers: { "Content-Type": "application/json", "Authorization": `Bearer ${token}` },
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
    // 429 : allocation du jour épuisée ou trop de requêtes ; 403 : modèle réservé à l'offre payante.
    return {
      ok: false,
      reason: String(status),
      transient: status === 429 || status >= 500 || status === 403,
    };
  }
  // deno-lint-ignore no-explicit-any
  const json: any = await response.json().catch(() => null);
  const u = json?.usage;
  const n = (
    v: unknown,
  ) => (typeof v === "number" && Number.isFinite(v) && v > 0 ? Math.round(v) : 0);
  addUsage(usage, { inputTokens: n(u?.prompt_tokens), outputTokens: n(u?.completion_tokens) });
  const content = json?.choices?.[0]?.message?.content;
  // Certains modèles renvoient déjà un objet en mode JSON.
  if (content && typeof content === "object") {
    const result = task.validate(content);
    return result.ok
      ? { ok: true, value: result.value }
      : { ok: false, reason: result.reason, transient: false };
  }
  if (typeof content !== "string") return { ok: false, reason: "no_text", transient: false };
  let parsed: unknown;
  try {
    parsed = JSON.parse(stripFences(content));
  } catch {
    return { ok: false, reason: "json_parse", transient: false };
  }
  const result = task.validate(parsed);
  return result.ok
    ? { ok: true, value: result.value }
    : { ok: false, reason: result.reason, transient: false };
}

/** Texte seul, ou images (parties `image_url`, data URL) puis texte, comme l'API d'OpenAI. */
function userContent(task: JsonTask<unknown>): string | unknown[] {
  const text = `${task.prompt}\n\nSchéma JSON attendu (respecte exactement ces clés) :\n${
    JSON.stringify(task.schema)
  }`;
  const images = imagesOf(task);
  if (images.length === 0) return text;
  return [
    ...images.map((image) => ({
      type: "image_url",
      image_url: { url: `data:${image.mime};base64,${image.data}` },
    })),
    { type: "text", text },
  ];
}
