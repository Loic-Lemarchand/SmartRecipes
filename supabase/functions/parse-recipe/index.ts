// functions/parse-recipe/index.ts
// Orchestration de parse-recipe (design §6.2). La logique est dans handleParse (testable) ;
// le serveur Deno n'est démarré que hors test.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { hostOf, logInfo, logWarn, userHash } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { InputSchema, ParsedRecipe } from "./schema.ts";
import { callGemini, type GeminiHttp } from "./gemini.ts";
import { fetchPage, type PageHttp } from "./fetch-page.ts";
import { extractOpenGraph } from "./opengraph.ts";
import { findJsonLdRecipe } from "./jsonld.ts";
import { findMicrodataRecipe } from "./microdata.ts";
import { mapDeterministic } from "./extract.ts";
import { consumeQuota, isSocialDomain, refundQuota, type QuotaState } from "./quota.ts";

const MAX_BODY_BYTES = 2 * 1024 * 1024;

export type Extraction = "JSON_LD" | "MICRODATA" | "OPEN_GRAPH" | "READABILITY" | "TEXT" | "OCR";

export interface ParseDeps {
  admin: SupabaseClient;
  userId: string;
  geminiHttp?: GeminiHttp;
  pageHttp?: PageHttp;
}

export interface ParseOk {
  recipe: ParsedRecipe;
  extraction: Extraction;
  quota: QuotaState | null;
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
      return { recipe, extraction: "JSON_LD", quota: null };
    }
    const micro = findMicrodataRecipe(page.html);
    if (micro) {
      const recipe = applyOgFallbacks(mapDeterministic(micro, og, page.finalUrl, htmlLang(page.html)), og, page.finalUrl, "URL");
      return { recipe, extraction: "MICRODATA", quota: null };
    }

    const host = hostOf(page.finalUrl);
    let content: string;
    if (isSocialDomain(host)) {
      const caption = og.description ?? "";
      if (caption.length < 40) throw new AppError("SOURCE_INACCESSIBLE", { hint: "SCREENSHOT" });
      content = `${og.title ?? ""}\n${caption}`;
    } else {
      content = readableText(page.html);
    }

    const quota = await consumeQuota(deps.admin, deps.userId);
    const recipe = await runGeminiWithRefund(deps, {
      locale: inp.locale,
      parts: { kind: "URL", url: page.finalUrl, ogImage: og.image ?? undefined, ogSiteName: og.siteName ?? undefined, content },
    });
    return { recipe: applyOgFallbacks(recipe, og, page.finalUrl, "URL"), extraction: "READABILITY", quota };
  }

  // Branches TEXT / OCR : quota puis Gemini.
  const quota = await consumeQuota(deps.admin, deps.userId);
  const recipe = await runGeminiWithRefund(deps, {
    locale: inp.locale,
    parts: { kind: inp.kind, content: inp.text! },
    imageBase64: inp.kind === "OCR" ? inp.image?.data_base64 : undefined,
  });
  return { recipe, extraction: inp.kind === "OCR" ? "OCR" : "TEXT", quota };
}

async function runGeminiWithRefund(
  deps: ParseDeps,
  params: Parameters<typeof callGemini>[0],
): Promise<ParsedRecipe> {
  let recipe: ParsedRecipe;
  try {
    recipe = await callGemini(params, deps.geminiHttp);
  } catch (e) {
    await refundQuota(deps.admin, deps.userId);
    throw e;
  }
  // title + au moins 1 ingrédient ou étape, sinon pas de recette (quota remboursé).
  if (!recipe.title || (recipe.ingredients.length === 0 && recipe.steps.length === 0)) {
    await refundQuota(deps.admin, deps.userId);
    throw new AppError("NO_RECIPE_FOUND");
  }
  return recipe;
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
  Deno.serve(async (req: Request) => {
    const started = Date.now();
    try {
      const contentLength = Number(req.headers.get("Content-Length") ?? "0");
      if (contentLength > MAX_BODY_BYTES) return errorResponse("PAYLOAD_TOO_LARGE");

      const user = await requireUser(req);
      const body = await req.json().catch(() => ({}));
      const admin = supabaseAdmin();

      const result = await handleParse(body, { admin, userId: user.id });
      logInfo({
        fn: "parse-recipe",
        event: "parse_ok",
        extraction: result.extraction,
        durationMs: Date.now() - started,
        userHash: await userHash(user.id),
      });
      return jsonResponse(result);
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "parse-recipe", event: "parse_error", code: e.code, durationMs: Date.now() - started });
        return errorResponse(e.code, e.extras);
      }
      logWarn({ fn: "parse-recipe", event: "parse_error", code: "UNEXPECTED", durationMs: Date.now() - started });
      return errorResponse("AI_INVALID_RESPONSE");
    }
  });
}
