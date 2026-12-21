// functions/_shared/ai.ts
// Point d'entrée unique des appels IA en JSON (coût de l'IA, 2026-11-07) : choix du fournisseur,
// repli sur l'autre en cas de panne, journalisation des jetons et du coût (`ai_usage`).
//
// Secret AI_TEXT_PROVIDER, pour les tâches sans image :
// - « mammouth » (défaut depuis le 2026-11-09) : Mammouth AI (Gemini 2.5 Flash-Lite) d'abord, Gemini en secours ;
//   sans MAMMOUTH_API_KEY, comme « gemini » ;
// - « gemini » : Gemini (Flash-Lite pour les petites tâches), Mammouth puis DeepSeek en
//   secours si Gemini est indisponible ou trop lent ;
// - « deepseek » : DeepSeek d'abord, Gemini en secours ;
// - « deepseek-offpeak » : DeepSeek hors heures pleines (tarif moitié), Gemini sinon.
// Mammouth et DeepSeek ne sont utilisés que si leur clé est définie. Les tâches avec images vont à Gemini,
// puis (2026-12-13) au modèle de vision gratuit de Cloudflare si Gemini est en panne ou trop lent.
// Dernier secours de toutes les tâches texte (2026-11-09) : Cloudflare Workers AI, offre gratuite
// (CLOUDFLARE_ACCOUNT_ID + CLOUDFLARE_AI_TOKEN), quand tous les autres ont échoué.

import { AppError } from "./errors.ts";
import { callGeminiJson, type GeminiHttp, type JsonOutcome, type JsonTask } from "./gemini.ts";
import { callDeepSeekJson, deepseekAvailable, deepseekPeak } from "./deepseek.ts";
import { callMammouthJson, mammouthAvailable } from "./mammouth.ts";
import { callWorkersAiJson, workersAiAvailable } from "./workersai.ts";
import { logUsage, type UsageContext } from "./usage.ts";

export interface AiCallContext extends UsageContext {
  geminiHttp?: GeminiHttp;
  deepseekHttp?: GeminiHttp;
  mammouthHttp?: GeminiHttp;
  workersAiHttp?: GeminiHttp;
  now?: () => Date;
}

type Route = "gemini" | "deepseek" | "mammouth" | "cloudflare";

/** Fournisseur imposé par le test automatique (ai-selftest) ; jamais en usage normal. */
export const aiTest: { textProvider?: string } = {};

/** Ordre des fournisseurs pour [task] selon AI_TEXT_PROVIDER, la présence de la clé et l'heure. */
export function routeFor(
  task: JsonTask<unknown>,
  mode = aiTest.textProvider || Deno.env.get("AI_TEXT_PROVIDER") || "mammouth",
  hasDeepSeek = deepseekAvailable(),
  at: Date = new Date(),
  hasMammouth = mammouthAvailable(),
  hasWorkersAi = workersAiAvailable(),
): Route[] {
  const textOnly = (task.images?.length ?? 0) === 0 && !task.imageBase64;
  // Test automatique : Cloudflare seul (mesure de sa qualité).
  if (mode === "cloudflare" && hasWorkersAi) return ["cloudflare"];
  const last: Route[] = hasWorkersAi ? ["cloudflare"] : [];
  if (!textOnly) return ["gemini", ...last];
  const deepseekFirst = hasDeepSeek &&
    (mode === "deepseek" || (mode === "deepseek-offpeak" && !deepseekPeak(at)));
  const base: Route[] = !hasDeepSeek
    ? ["gemini"]
    : deepseekFirst
    ? ["deepseek", "gemini"]
    : ["gemini", "deepseek"];
  if (!hasMammouth) return [...base, ...last];
  // Mammouth en tête par défaut ; sinon juste après le fournisseur choisi (secours).
  const ordered: Route[] = mode === "mammouth"
    ? ["mammouth", ...base]
    : [base[0], "mammouth", ...base.slice(1)];
  return [...ordered, ...last];
}

/** Erreurs qui justifient d'essayer l'autre fournisseur. */
function worthFallback(error: unknown, route: Route): boolean {
  if (!(error instanceof AppError)) return false;
  // Gemini → secours : seulement s'il est en panne ou lent (Gemini a déjà épuisé ses modèles).
  if (route === "gemini") return error.code === "AI_UNAVAILABLE" || error.code === "AI_TIMEOUT";
  // Mammouth, DeepSeek ou Cloudflare → suivant : toute erreur (y compris réponse inutilisable).
  return ["AI_UNAVAILABLE", "AI_TIMEOUT", "AI_INVALID_RESPONSE"].includes(error.code);
}

export async function callAiJson<T>(
  task: JsonTask<T>,
  ctx: AiCallContext,
): Promise<JsonOutcome<T>> {
  const routes = routeFor(
    task as JsonTask<unknown>,
    undefined,
    undefined,
    ctx.now?.() ?? new Date(),
  );
  let lastError: unknown;
  const traces: string[] = [];
  for (const [index, route] of routes.entries()) {
    try {
      const outcome = route === "mammouth"
        ? await callMammouthJson(task, ctx.mammouthHttp ?? fetch)
        : route === "cloudflare"
        ? await callWorkersAiJson(task, ctx.workersAiHttp ?? fetch)
        : route === "deepseek"
        ? await callDeepSeekJson(task, ctx.deepseekHttp ?? fetch)
        : await callGeminiJson(task, ctx.geminiHttp ?? fetch);
      if (outcome.usage) await logUsage(ctx, outcome.usage);
      return { ...outcome, trace: [...traces, outcome.trace].join("|") };
    } catch (e) {
      lastError = e;
      if (index === routes.length - 1 || !worthFallback(e, route)) throw e;
      traces.push(
        `${route}:${
          e instanceof AppError ? `${e.code}(${String(e.extras.hint ?? "").slice(0, 80)})` : "error"
        }`,
      );
    }
  }
  throw lastError;
}
