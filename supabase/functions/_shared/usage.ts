// functions/_shared/usage.ts
// Coût de l'IA (demandé le 2026-11-07) : jetons consommés par appel et coût estimé, journalisés dans
// `ai_usage` (vue `ai_cost_per_user_month`). Prix publics en dollars par million de jetons, relevés le
// 2026-11-07 ; à mettre à jour quand Google ou DeepSeek changent leurs tarifs (le journal garde les
// jetons : le coût peut être recalculé).

import type { SupabaseClient } from "@supabase/supabase-js";
import { logWarn } from "./log.ts";
import { ALLOWED_MODELS } from "./model-guard.ts";

export type Provider = "gemini" | "deepseek" | "mammouth" | "cloudflare";

/** Jetons d'un appel (tous essais compris : un essai refusé mais répondu est facturé aussi). */
export interface Usage {
  provider: Provider;
  model: string;
  inputTokens: number;
  /** Jetons d'entrée servis par le cache du fournisseur (moins chers). */
  cachedTokens: number;
  outputTokens: number;
  /** Images générées (facturées à l'image). */
  images: number;
}

export function emptyUsage(provider: Provider, model = ""): Usage {
  return { provider, model, inputTokens: 0, cachedTokens: 0, outputTokens: 0, images: 0 };
}

/** Additionne [extra] à [into] (essais successifs d'un même appel). */
export function addUsage(into: Usage, extra: Partial<Usage>): void {
  into.inputTokens += extra.inputTokens ?? 0;
  into.cachedTokens += extra.cachedTokens ?? 0;
  into.outputTokens += extra.outputTokens ?? 0;
  into.images += extra.images ?? 0;
  if (extra.model) into.model = extra.model;
}

interface Price {
  input: number;
  cached: number;
  output: number;
  perImage?: number;
}

/**
 * Prix par million de jetons (entrée, entrée en cache, sortie). Le premier préfixe qui correspond
 * au nom du modèle l'emporte : du plus précis au plus général. DeepSeek : tarif de pointe (le plus
 * cher) pour ne jamais sous-estimer.
 */
const PRICES: Array<[string, Price]> = [
  ["gemini-2.5-flash-image", { input: 0.30, cached: 0.03, output: 30, perImage: 0.039 }],
  ["gemini-2.5-flash-lite", { input: 0.10, cached: 0.025, output: 0.40 }],
  ["gemini-2.5-flash", { input: 0.30, cached: 0.075, output: 2.50 }],
  ["gemini-2.0-flash", { input: 0.10, cached: 0.025, output: 0.40 }],
  ["gemini-3", { input: 0.50, cached: 0.05, output: 3.00 }],
  ["deepseek", { input: 0.30, cached: 0.006, output: 1.20 }],
  ["gpt-6-luna", { input: 0.10, cached: 0.10, output: 0.50 }],
];
/** Modèle inconnu (nouvelle génération, alias « latest ») : estimation prudente. */
const UNKNOWN: Price = { input: 1.50, cached: 0.15, output: 9.00, perImage: 0.067 };

export function priceOf(model: string): Price {
  // Modèles autorisés : leur prix exact (model-guard.ts).
  if (Object.hasOwn(ALLOWED_MODELS, model)) return ALLOWED_MODELS[model];
  return PRICES.find(([prefix]) => model.startsWith(prefix))?.[1] ??
    (model.includes("image") ? { ...UNKNOWN, perImage: UNKNOWN.perImage } : UNKNOWN);
}

/** Coût estimé en dollars. */
export function costUsd(usage: Usage): number {
  const p = priceOf(usage.model);
  const fresh = Math.max(0, usage.inputTokens - usage.cachedTokens);
  const tokens = (fresh * p.input + usage.cachedTokens * p.cached) / 1e6;
  const output = usage.images > 0 && p.perImage !== undefined
    ? usage.images * p.perImage
    : usage.outputTokens * p.output / 1e6;
  return Math.round((tokens + output) * 1e6) / 1e6;
}

/** Contexte d'un appel : qui, quelle fonction, quelle action (journalisation du coût). */
export interface UsageContext {
  admin?: SupabaseClient;
  userId?: string;
  fn: string;
  action: string;
}

/** Journalise un appel ; sans effet en test (pas de client) ; un échec n'interrompt jamais l'appel. */
export async function logUsage(ctx: UsageContext | undefined, usage: Usage): Promise<void> {
  if (!ctx?.admin || !usage.model) return;
  try {
    const { error } = await ctx.admin.from("ai_usage").insert({
      user_id: ctx.userId ?? null,
      fn: ctx.fn.slice(0, 40),
      action: ctx.action.slice(0, 40),
      provider: usage.provider,
      model: usage.model.slice(0, 80),
      input_tokens: usage.inputTokens,
      cached_tokens: usage.cachedTokens,
      output_tokens: usage.outputTokens,
      images: usage.images,
      cost_usd: costUsd(usage),
    });
    if (error) logWarn({ fn: ctx.fn, event: "ai_usage_log_failed", code: error.code ?? "unknown" });
  } catch {
    logWarn({ fn: ctx.fn, event: "ai_usage_log_failed", code: "exception" });
  }
}
