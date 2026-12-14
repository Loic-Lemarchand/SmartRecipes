// functions/parse-recipe/index.ts
// Orchestration de parse-recipe (design §6.2). La logique est dans handleParse (testable) ;
// le serveur Deno n'est démarré que hors test.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { withSiteCors } from "../_shared/cors.ts";
import { hostOf, logInfo, logWarn, userHash } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { InputSchema, ParsedRecipe, type ParseInput } from "./schema.ts";
import { callGemini, type GeminiHttp, type GeminiOutcome } from "./gemini.ts";
import { callAiJson } from "../_shared/ai.ts";
import { cleanTags, knownTags, TAGS_SCHEMA, tagPrompt, withDerivedTags } from "../_shared/tags.ts";
import { fetchPage, type PageHttp } from "./fetch-page.ts";
import { extractOpenGraph } from "./opengraph.ts";
import { findJsonLdRecipe } from "./jsonld.ts";
import { findMicrodataRecipe } from "./microdata.ts";
import { mapDeterministic } from "./extract.ts";
import { consumeQuota, isSocialDomain, refundQuota, type QuotaState } from "./quota.ts";
import { isYouTube, youtubeContent } from "./youtube.ts";

// 6 images de 2 Mo au plus, en base64 (+33 %), plus le reste du corps.
const MAX_BODY_BYTES = 17 * 1024 * 1024;
// Étiquetage d'une recette lue sans IA : court, pour ne pas retarder l'import.
const TAGGING_TIMEOUT_MS = 8_000;

export type Extraction = "JSON_LD" | "MICRODATA" | "OPEN_GRAPH" | "READABILITY" | "TEXT" | "OCR";

export interface ParseDeps {
  admin: SupabaseClient;
  userId: string;
  /** Invité sans compte : quota d'IA réduit. */
  guest?: boolean;
  geminiHttp?: GeminiHttp;
  pageHttp?: PageHttp;
}

export interface ParseOk {
  recipe: ParsedRecipe;
  extraction: Extraction;
  quota: QuotaState | null;
  /** Trace des essais Gemini (modèle, résultat, durée), sans contenu. */
  diagnostics?: string;
}

/** Cœur de la fonction, indépendant du transport (testable avec HTTP mockés). */
export async function handleParse(input: unknown, deps: ParseDeps): Promise<ParseOk> {
  const parsed = InputSchema.safeParse(input);
  if (!parsed.success) throw new AppError("INVALID_INPUT");
  const inp = parsed.data;

  // Branche URL : extraction structurée prioritaire, sans quota si déterministe (D-9).
  if (inp.kind === "URL") {
    const page = await fetchPage(inp.url!, deps.pageHttp);
    const og = extractOpenGraph(page.html, page.finalUrl);

    const jsonld = findJsonLdRecipe(page.html);
    if (jsonld) {
      const recipe = applyOgFallbacks(mapDeterministic(jsonld, og, page.finalUrl, htmlLang(page.html)), og, page.finalUrl, "URL");
      return { recipe: await tagDeterministic(recipe, inp, deps), extraction: "JSON_LD", quota: null };
    }
    const micro = findMicrodataRecipe(page.html);
    if (micro) {
      const recipe = applyOgFallbacks(mapDeterministic(micro, og, page.finalUrl, htmlLang(page.html)), og, page.finalUrl, "URL");
      return { recipe: await tagDeterministic(recipe, inp, deps), extraction: "MICRODATA", quota: null };
    }

    const host = hostOf(page.finalUrl);
    let content: string;
    // YouTube : description complète et transcription plutôt que la légende coupée (2026-12-07).
    const video = isYouTube(host) ? await youtubeContent(page.html, inp.locale, deps.pageHttp ?? fetch) : null;
    if (video) {
      content = video;
    } else if (isSocialDomain(host)) {
      const caption = og.description ?? "";
      if (caption.length < 40) throw new AppError("SOURCE_INACCESSIBLE", { hint: "SCREENSHOT" });
      content = `${og.title ?? ""}\n${caption}`;
    } else {
      content = readableText(page.html);
    }

    const quota = await consumeQuota(deps.admin, deps.userId, deps.guest);
    const outcome = await runGeminiWithRefund(deps, {
      locale: inp.locale,
      knownTags: knownTags(inp.known_tags),
      parts: { kind: "URL", url: page.finalUrl, ogImage: og.image ?? undefined, ogSiteName: og.siteName ?? undefined, content },
    });
    return {
      recipe: finalizeTags(applyOgFallbacks(outcome.recipe, og, page.finalUrl, "URL"), inp.locale),
      extraction: "READABILITY",
      quota,
      diagnostics: outcome.trace,
    };
  }

  // Branches TEXT / OCR (photos, captures d'écran, texte reconnu) : quota puis Gemini.
  const images = inp.kind === "OCR"
    ? [...(inp.image ? [inp.image] : []), ...(inp.images ?? [])].map((i) => ({ mime: i.mime, data: i.data_base64 }))
    : [];
  const quota = await consumeQuota(deps.admin, deps.userId, deps.guest);
  const outcome = await runGeminiWithRefund(deps, {
    locale: inp.locale,
    knownTags: knownTags(inp.known_tags),
    parts: { kind: inp.kind, content: inp.text ?? "", imageCount: images.length },
    images,
  });
  const read = images.length > 0 ? { ...outcome.recipe, image_url: null, source_url: null } : outcome.recipe;
  const recipe = finalizeTags(read, inp.locale);
  return { recipe, extraction: inp.kind === "OCR" ? "OCR" : "TEXT", quota, diagnostics: outcome.trace };
}

/** Étiquettes nettoyées, complétées de « rapide » et des régimes certains (filtres fiables). */
function finalizeTags(recipe: ParsedRecipe, locale: string): ParsedRecipe {
  return { ...recipe, tags: withDerivedTags(cleanTags(recipe.tags), recipe, locale) };
}

/**
 * Recette lue sans IA (JSON-LD, microdata) : les mots-clés du site sont souvent inutilisables comme
 * filtres (« recette facile », nom du site). Courte demande à Gemini, sans quota ; en cas d'échec,
 * les mots-clés nettoyés sont gardés.
 */
async function tagDeterministic(recipe: ParsedRecipe, inp: ParseInput, deps: ParseDeps): Promise<ParsedRecipe> {
  try {
    const { value } = await callAiJson(
      {
        tier: "light",
        prompt: tagPrompt(
          { title: recipe.title, ingredients: recipe.ingredients.map((i) => i.name), total_time: recipe.total_time },
          inp.locale,
          knownTags(inp.known_tags),
        ),
        schema: TAGS_SCHEMA,
        validate: (raw) => {
          const tags = cleanTags((raw as { tags?: unknown })?.tags);
          return tags.length > 0 ? { ok: true, value: tags } : { ok: false, reason: "schema_tags" };
        },
        attemptTimeoutMs: TAGGING_TIMEOUT_MS,
        budgetMs: TAGGING_TIMEOUT_MS,
      },
      { admin: deps.admin, userId: deps.userId, fn: "parse-recipe", action: "tags", geminiHttp: deps.geminiHttp },
    );
    return finalizeTags({ ...recipe, tags: value }, inp.locale);
  } catch {
    return finalizeTags(recipe, inp.locale);
  }
}

async function runGeminiWithRefund(
  deps: ParseDeps,
  params: Parameters<typeof callGemini>[0],
): Promise<GeminiOutcome> {
  let outcome: GeminiOutcome;
  try {
    outcome = await callGemini(params, deps.geminiHttp, {
      admin: deps.admin,
      userId: deps.userId,
      fn: "parse-recipe",
      action: params.parts.kind,
    });
  } catch (e) {
    await refundQuota(deps.admin, deps.userId);
    throw e;
  }
  // Au moins 1 ingrédient ou étape, sinon pas de recette (quota remboursé). Un titre manquant
  // n'est pas bloquant : l'utilisateur le saisit sur l'écran de validation.
  const recipe = outcome.recipe;
  if (recipe.ingredients.length === 0 && recipe.steps.length === 0) {
    await refundQuota(deps.admin, deps.userId);
    throw new AppError("NO_RECIPE_FOUND", { hint: outcome.trace.slice(0, 160) });
  }
  return outcome;
}

/** Replis Open Graph + normalisations finales (design §6.2). */
function applyOgFallbacks(recipe: ParsedRecipe, og: OpenGraphLike, finalUrl: string, kind: string): ParsedRecipe {
  const host = hostOf(finalUrl);
  const image = recipe.image_url ?? og.image;
  const steps = [...recipe.steps].sort((a, b) => a.order - b.order).map((s, i) => ({ ...s, order: i + 1 }));
  return {
    ...recipe,
    image_url: image && /^https?:/.test(image) ? image : null,
    source_url: kind === "URL" ? finalUrl : recipe.source_url,
    source_name: recipe.source_name ?? og.siteName ?? host,
    steps,
  };
}

interface OpenGraphLike {
  image: string | null;
  siteName: string | null;
}

function htmlLang(html: string): string | null {
  const m = html.match(/<html[^>]*\slang="([a-zA-Z-]{2,})"/);
  return m ? m[1] : null;
}

function readableText(html: string): string {
  // Nettoyage minimal : retire scripts/styles/balises, tronque à 15 000 caractères.
  const stripped = html
    .replace(/<script[\s\S]*?<\/script>/gi, " ")
    .replace(/<style[\s\S]*?<\/style>/gi, " ")
    .replace(/<[^>]+>/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  return stripped.slice(0, 15_000);
}

// --- Transport Deno (ignoré par les tests qui importent handleParse) ---
if (import.meta.main) {
  Deno.serve(withSiteCors(async (req: Request) => {
    const started = Date.now();
    try {
      const contentLength = Number(req.headers.get("Content-Length") ?? "0");
      if (contentLength > MAX_BODY_BYTES) return errorResponse("PAYLOAD_TOO_LARGE");

      const user = await requireUser(req);
      const body = await req.json().catch(() => ({}));
      const admin = supabaseAdmin();

      const result = await handleParse(body, { admin, userId: user.id, guest: user.anonymous });
      logInfo({
        fn: "parse-recipe",
        event: "parse_ok",
        extraction: result.extraction,
        reason: result.diagnostics,
        durationMs: Date.now() - started,
        userHash: await userHash(user.id),
      });
      return jsonResponse(result);
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({
          fn: "parse-recipe",
          event: "parse_error",
          code: e.code,
          reason: e.extras.hint,
          durationMs: Date.now() - started,
        });
        return errorResponse(e.code, e.extras);
      }
      // Type d'erreur seul : son message pourrait contenir des données.
      const reason = `unexpected_${e instanceof Error ? e.name : typeof e}`.replace(/[^A-Za-z0-9_]/g, "");
      logWarn({ fn: "parse-recipe", event: "parse_error", code: "UNEXPECTED", reason, durationMs: Date.now() - started });
      return errorResponse("AI_INVALID_RESPONSE", { hint: reason });
    }
  }));
}
