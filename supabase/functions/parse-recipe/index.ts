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
import { type FetchedPage, fetchPage, type PageHttp } from "./fetch-page.ts";
import { extractOpenGraph, type OpenGraph } from "./opengraph.ts";
import { completeRecipes, type JsonLdNode, jsonLdNodes } from "./jsonld.ts";
import { findMicrodataRecipes } from "./microdata.ts";
import { findCardRecipes, ingredientHeadings, withCards } from "./cards.ts";
import { pageNotes } from "./notes.ts";
import { mapDeterministic } from "./extract.ts";
import { cleanText } from "./html.ts";
import { plainText } from "./text.ts";
import { consumeQuota, isSocialDomain, refundQuota, type QuotaState } from "./quota.ts";
import { isYouTube, youtubeContent } from "./youtube.ts";
import {
  choicesOf,
  chunks,
  focus,
  LIST_SCHEMA,
  listedLinks,
  listPrompt,
  MAX_CONTENT,
  readableWithLinks,
  readFound,
  type FoundRecipe,
  type RecipeChoice,
  sameTitle,
  segments,
  severalFound,
  validateFound,
} from "./several.ts";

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
  /** Quota déjà compté pour cette demande (seconde lecture de la même page). */
  quota?: QuotaState;
}

export interface ParseOk {
  /** Null quand la source contient plusieurs recettes ([choices], requêtes `multi` seulement). */
  recipe: ParsedRecipe | null;
  /** Recettes à proposer dans un menu ; chacune se demande ensuite à part (several.ts). */
  choices?: RecipeChoice[];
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
  // Une recette déjà choisie (`only`) n'ouvre jamais un nouveau menu.
  const several = inp.multi && !inp.only;

  // Branche URL : extraction structurée prioritaire, sans quota si déterministe (D-9).
  if (inp.kind === "URL") {
    const page = await fetchPage(inp.url!, deps.pageHttp);
    const og = extractOpenGraph(page.html, page.finalUrl);

    const nodes = jsonLdNodes(page.html);
    const structured = [
      { recipes: completeRecipes(nodes), extraction: "JSON_LD" as const },
      { recipes: findMicrodataRecipes(page.html), extraction: "MICRODATA" as const },
    ];
    if (several || inp.only) {
      // Souvent, seule la première fiche de la page est décrite en JSON-LD : les autres sont lues à part.
      const first = structured.find((s) => s.recipes.length > 0) ?? structured[0];
      first.recipes = withCards(withCards(first.recipes, structured[1].recipes), findCardRecipes(page.html));
    }
    for (const { recipes, extraction } of structured) {
      if (several && recipes.length > 1) {
        return { recipe: null, choices: recipes.map((r) => ({ title: nameOf(r) })), extraction, quota: null };
      }
      const node = inp.only ? recipes.find((r) => sameTitle(nameOf(r), inp.only!)) : recipes[0];
      if (!node) continue;
      if (several && ingredientHeadings(page.html) > 1) {
        // Une seule fiche décrite, mais plusieurs listes d'ingrédients : l'IA vérifie. Si elle échoue
        // (quota épuisé, panne), la fiche décrite reste importée comme avant.
        try {
          const read = await readPage(page, og, [], inp, deps);
          const onPage = read.choices?.every((c) => !c.url);
          if (onPage || (read.recipe && !sameTitle(read.recipe.title ?? "", nameOf(node)))) return read;
        } catch (e) {
          if (!(e instanceof AppError)) throw e;
        }
      }
      // La photo de la page n'est pas forcément celle de la recette choisie.
      const cover = inp.only ? { ...og, image: null } : og;
      const recipe = applyOgFallbacks(mapDeterministic(withNotes(node, recipes, page.html), cover, page.finalUrl, htmlLang(page.html)), cover, page.finalUrl, "URL");
      return { recipe: await tagDeterministic(recipe, inp, deps), extraction, quota: null };
    }
    return await readPage(page, og, nodes, inp, deps);
  }

  // Branches TEXT / OCR (photos, captures d'écran, texte reconnu) : quota puis Gemini.
  const images = inp.kind === "OCR"
    ? [...(inp.image ? [inp.image] : []), ...(inp.images ?? [])].map((i) => ({ mime: i.mime, data: i.data_base64 }))
    : [];
  const quota = await consumeQuota(deps.admin, deps.userId, deps.guest);
  const extraction = inp.kind === "OCR" ? "OCR" : "TEXT";
  const text = inp.text ?? "";

  // Long texte (livre, carnet) : les recettes sont d'abord repérées, morceau par morceau.
  let passage = { content: focus(text, inp.only), only: inp.only };
  if (several && images.length === 0 && text.length > MAX_CONTENT) {
    const choices = await listRecipes(text, deps);
    if (choices.length > 1) return { recipe: null, choices, extraction, quota };
    const { title, start, end } = choices[0];
    passage = { content: focus(start === undefined ? text : text.slice(start, end), title), only: title };
  }

  const outcome = await runGeminiWithRefund(deps, {
    locale: inp.locale,
    knownTags: knownTags(inp.known_tags),
    several,
    only: passage.only,
    parts: { kind: inp.kind, content: passage.content, imageCount: images.length },
    images,
  });
  if (outcome.several) {
    const choices = images.length > 0
      ? choicesOf(outcome.several, [], images.length)
      : segments(text, outcome.several);
    return { recipe: null, choices, extraction, quota, diagnostics: outcome.trace };
  }
  const read = images.length > 0 ? { ...outcome.recipe, image_url: null, source_url: null } : outcome.recipe;
  const recipe = finalizeTags(read, inp.locale);
  return { recipe, extraction, quota, diagnostics: outcome.trace };
}

/** Page sans fiche exploitable : liste de liens décrite par schema.org, sinon lecture par l'IA (quota). */
async function readPage(
  page: FetchedPage,
  og: OpenGraph,
  nodes: JsonLdNode[],
  inp: ParseInput,
  deps: ParseDeps,
): Promise<ParseOk> {
  const several = inp.multi && !inp.only;
  if (several) {
    const listed = listedLinks(nodes, page.finalUrl);
    if (listed.length > 0) return { recipe: null, choices: listed, extraction: "JSON_LD", quota: null };
  }

  const host = hostOf(page.finalUrl);
  let content: string;
  let links: string[] = [];
  // YouTube : description complète et transcription plutôt que la légende coupée (2026-12-07).
  const video = isYouTube(host) ? await youtubeContent(page.html, inp.locale, deps.pageHttp ?? fetch) : null;
  if (video) {
    content = video;
  } else if (isSocialDomain(host)) {
    const caption = og.description ?? "";
    if (caption.length < 40) throw new AppError("SOURCE_INACCESSIBLE", { hint: "SCREENSHOT" });
    content = `${og.title ?? ""}\n${caption}`;
  } else if (several) {
    ({ text: content, links } = readableWithLinks(page.html, page.finalUrl));
  } else {
    content = plainText(page.html);
  }
  content = focus(content, inp.only);

  const quota = deps.quota ?? await consumeQuota(deps.admin, deps.userId, deps.guest);
  const outcome = await runGeminiWithRefund(deps, {
    locale: inp.locale,
    knownTags: knownTags(inp.known_tags),
    several,
    only: inp.only,
    parts: { kind: "URL", url: page.finalUrl, ogImage: og.image ?? undefined, ogSiteName: og.siteName ?? undefined, content },
  }, links);
  // Une seule recette repérée sur la page (le reste : des liens vers d'autres pages) : relue seule, pas de menu.
  const here = outcome.several?.filter((f) => f.link === null) ?? [];
  if (here.length === 1) {
    return await readPage(page, og, [], { ...inp, only: here[0].title }, { ...deps, quota });
  }
  if (outcome.several) {
    return {
      recipe: null,
      choices: choicesOf(outcome.several, links),
      extraction: "READABILITY",
      quota,
      diagnostics: outcome.trace,
    };
  }
  // `deps.quota` : seule recette de la page, relue sans ses suggestions ; la photo est bien la sienne.
  const cover = inp.only && !deps.quota ? { ...og, image: null } : og;
  return {
    recipe: finalizeTags(applyOgFallbacks(outcome.recipe, cover, page.finalUrl, "URL"), inp.locale),
    extraction: "READABILITY",
    quota,
    diagnostics: outcome.trace,
  };
}

/** Notes de la fiche affichée ; sinon, sur une page d'une seule recette, sa rubrique « Conseils ». */
function withNotes(node: JsonLdNode, recipes: JsonLdNode[], html: string): JsonLdNode {
  const cards = findCardRecipes(html);
  const card = cards.find((c) => sameTitle(nameOf(c), nameOf(node))) ?? (cards.length === 1 && recipes.length === 1 ? cards[0] : undefined);
  const own = (card?.notes ?? []) as string[];
  if (own.length > 0) return { ...node, notes: own };
  return recipes.length === 1 && cards.length < 2 ? { ...node, notes: pageNotes(html) } : node;
}

const nameOf = (node: JsonLdNode): string => cleanText(String(node.name)).slice(0, 200);

/** Recettes d'un long texte (au moins une), repérées par morceaux lus en parallèle ; un seul quota. */
async function listRecipes(text: string, deps: ParseDeps): Promise<RecipeChoice[]> {
  try {
    const lists = await Promise.all(chunks(text).map((chunk) =>
      callAiJson(
        { tier: "light", prompt: listPrompt(chunk), schema: LIST_SCHEMA, validate: validateFound },
        { admin: deps.admin, userId: deps.userId, fn: "parse-recipe", action: "list", geminiHttp: deps.geminiHttp },
      )
    ));
    const found = readFound(lists.flatMap((l) => l.value));
    if (found.length === 0) throw new AppError("NO_RECIPE_FOUND");
    return segments(text, found);
  } catch (e) {
    await refundQuota(deps.admin, deps.userId);
    throw e;
  }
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
  links: string[] = [],
): Promise<GeminiOutcome & { several: FoundRecipe[] | null }> {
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
  const empty = recipe.ingredients.length === 0 && recipe.steps.length === 0;
  const several = severalFound(outcome.found, links, !empty);
  if (empty && !several) {
    await refundQuota(deps.admin, deps.userId);
    throw new AppError("NO_RECIPE_FOUND", { hint: outcome.trace.slice(0, 160) });
  }
  return { ...outcome, several };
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
