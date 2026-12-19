// functions/community-publish/index.ts
// Publication d'une recette privée dans la communauté (community.md §3.1, §3.2, §6) :
// 1. pseudo public obligatoire ; la recette doit appartenir à l'utilisateur et être à jour sur le
//    serveur (`updated_at` envoyé par le téléphone) ;
// 2. contenu minimal (3 ingrédients, 2 étapes) et limite de publication contrôlés AVANT l'IA ;
// 3. revue IA (score, raisons, plat, étiquettes publiques) : un seul appel Gemini, sans consommer
//    le quota IA personnel ;
// 4. plat : celui de la variante existante (nouvelle version), de la recette copiée, ou choisi par
//    l'IA parmi les plats au titre proche, sinon un nouveau plat ;
// 5. photo copiée dans le bucket public `community-images` (si la revue est passée) ;
// 6. `community_submit_version` (rôle service) fixe le statut et compte la publication.
// Réponse : { variant_id, version_id, status, ai: {score, reasons}, family, image, quota }.

import type { SupabaseClient } from "@supabase/supabase-js";
import { z } from "zod";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { withSiteCors } from "../_shared/cors.ts";
import { logInfo, logWarn, userHash } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { type GeminiHttp } from "../_shared/gemini.ts";
import { callAiJson } from "../_shared/ai.ts";
import { cleanTags, withDerivedTags } from "../_shared/tags.ts";
import { safeDietTags } from "../_shared/diet.ts";
import {
  buildContent,
  imageCreditOf,
  INGREDIENT_COLUMNS,
  missingContent,
  type PrivateIngredient,
  type PrivateRecipe,
  type PrivateStep,
  type PublicContent,
  RECIPE_COLUMNS,
  STEP_COLUMNS,
} from "./content.ts";
import { type FamilyCandidate, normalizeTitle, REVIEW_SCHEMA, reviewPrompt, type ReviewReason, validateReview } from "./review.ts";

const MAX_BODY_BYTES = 4 * 1024;
const CANDIDATES = 5;
/** Un plat existant au nom presque identique au nom proposé par l'IA est le même plat. */
const SAME_FAMILY_SIMILARITY = 0.8;
const DEFAULT_AI_MIN_SCORE = 0.6;

export const InputSchema = z.object({
  recipe_id: z.string().uuid(),
  /** Variante publique dont la recette est une copie (« Ajouter à mes recettes »). */
  forked_from_variant_id: z.string().uuid().nullish(),
  /** `updated_at` de la recette sur le téléphone : la copie du serveur doit être au moins aussi récente. */
  updated_at: z.string().datetime({ offset: true }).optional(),
});

export interface PublishQuota {
  allowed: boolean;
  max_count: number | null;
  used: number;
  window_hours: number | null;
  unlimited: boolean;
  next_at: string | null;
}

export interface SubmitArgs {
  author: string;
  sourceRecipeId: string;
  forkedFrom: string | null;
  familyId: string | null;
  familyTitle: string;
  content: PublicContent;
  imagePath: string | null;
  aiScore: number;
  aiReasons: ReviewReason[];
}

/** Accès aux données et au stockage (Supabase en production, simulé dans les tests). */
export interface PublishBackend {
  pseudo(userId: string): Promise<string | null>;
  /** Compte suspendu par l'administrateur : ne peut plus publier. */
  suspended(userId: string): Promise<boolean>;
  recipe(userId: string, recipeId: string): Promise<PrivateRecipe | null>;
  ingredients(userId: string, recipeId: string): Promise<PrivateIngredient[]>;
  steps(userId: string, recipeId: string): Promise<PrivateStep[]>;
  quota(userId: string): Promise<PublishQuota>;
  aiMinScore(): Promise<number>;
  existingVariant(userId: string, recipeId: string): Promise<{ id: string; family_id: string } | null>;
  variantFamily(variantId: string): Promise<string | null>;
  /** Variante dont la recette privée est la copie (« Ajouter à mes recettes »), s'il y en a une. */
  savedVariant(userId: string, recipeId: string): Promise<string | null>;
  familyCandidates(title: string, limit: number): Promise<FamilyCandidate[]>;
  /** Copie un fichier du bucket privé vers le bucket public ; faux si impossible. */
  copyImage(privatePath: string, publicPath: string): Promise<boolean>;
  removeImages(publicPaths: string[]): Promise<void>;
  submit(args: SubmitArgs): Promise<{ variant_id: string; version_id: string; status: string }>;
  family(variantId: string): Promise<{ id: string; title: string } | null>;
}

export interface PublishDeps {
  backend: PublishBackend;
  userId: string;
  geminiHttp?: GeminiHttp;
  /** Journal des jetons (coût de l'IA) ; absent en test. */
  admin?: SupabaseClient;
  now?: () => number;
  newId?: () => string;
}

export interface PublishOk {
  variant_id: string;
  version_id: string;
  status: string;
  ai: { score: number; reasons: ReviewReason[] };
  family: { id: string | null; title: string; is_new: boolean };
  image: boolean;
  /** Photo gardée privée (prise sur un site ou d'origine inconnue) : « PHOTO_RIGHTS ». */
  image_withheld: string | null;
  quota: PublishQuota;
  diagnostics: string;
}

/** Cœur de la fonction, indépendant du transport (testable avec un Gemini et une base simulés). */
export async function handlePublish(body: unknown, deps: PublishDeps): Promise<PublishOk> {
  const parsed = InputSchema.safeParse(body);
  if (!parsed.success) throw new AppError("INVALID_INPUT");
  const input = parsed.data;
  const { backend, userId } = deps;
  const now = deps.now ?? Date.now;

  if (await backend.suspended(userId)) throw new AppError("SUSPENDED");
  if (!(await backend.pseudo(userId))) throw new AppError("PSEUDO_REQUIRED");
  const recipe = await backend.recipe(userId, input.recipe_id);
  if (!recipe) throw new AppError("NOT_FOUND");
  if (input.updated_at && Date.parse(recipe.updated_at) < Date.parse(input.updated_at)) {
    throw new AppError("NOT_SYNCED", { retryAfterS: 5 });
  }
  const [ingredients, steps] = await Promise.all([
    backend.ingredients(userId, recipe.id),
    backend.steps(userId, recipe.id),
  ]);
  const content = buildContent(recipe, ingredients, steps);
  const missing = missingContent(content);
  if (missing) throw new AppError("CONTENT_INCOMPLETE", { hint: missing });

  const quota = await backend.quota(userId);
  if (!quota.allowed) throw new AppError("PUBLISH_LIMIT", { retryAfterS: secondsUntil(quota.next_at, now()) });

  // Plat imposé : nouvelle version d'une variante, ou copie d'une recette publique.
  const existing = await backend.existingVariant(userId, recipe.id);
  let fixedFamily = existing?.family_id ?? null;
  let forkedFrom: string | null = null;
  // Copie d'une recette publique : variante d'origine envoyée, sinon celle du lien « Ajouter à mes recettes ».
  const forkInput = existing ? null : input.forked_from_variant_id ?? await backend.savedVariant(userId, recipe.id);
  if (forkInput) {
    const forkFamily = await backend.variantFamily(forkInput);
    if (forkFamily) {
      forkedFrom = forkInput;
      fixedFamily = forkFamily;
    }
  }
  const candidates = fixedFamily ? [] : await backend.familyCandidates(content.title, CANDIDATES);

  const locale = content.language;
  const { value: review, trace } = await callAiJson(
    {
      prompt: reviewPrompt(content, candidates, locale),
      schema: REVIEW_SCHEMA,
      validate: (raw) => validateReview(raw, candidates.length, content.title),
    },
    { admin: deps.admin, userId: deps.userId, fn: "community-publish", action: "review", geminiHttp: deps.geminiHttp },
  );

  // Étiquettes publiques : celles de l'IA (vocabulaire commun, catégories), sinon celles de l'auteur.
  const aiTags = safeDietTags(review.tags, content.ingredients.map((i) => i.name));
  const tags = withDerivedTags(aiTags.length > 0 ? aiTags : cleanTags(recipe.tags), content, locale);
  const publicContent: PublicContent = { ...content, tags };

  let familyId = fixedFamily;
  if (!familyId) {
    familyId = review.familyMatch ? candidates[review.familyMatch - 1].id : await sameFamily(backend, review.familyTitle, candidates);
  }

  // Photo : seulement si la revue est passée (une version refusée par l'IA n'est jamais montrée),
  // et seulement un fichier de l'utilisateur (le chemin vient de sa recette).
  const passed = review.score >= await backend.aiMinScore();
  const copied: string[] = [];
  let imagePath: string | null = null;
  // Photo d'un site, reçue ou d'origine inconnue : jamais publiée (droits d'auteur), recette publiée sans.
  const photoRights = imageCreditOf(recipe.image_credit);
  if (passed && photoRights.publishable && ownPath(recipe.image_path, userId)) {
    const name = deps.newId?.() ?? crypto.randomUUID();
    const photo = `v/${name}.webp`;
    if (await backend.copyImage(recipe.image_path!, photo)) {
      imagePath = photo;
      copied.push(photo);
      if (photoRights.credit) publicContent.image_credit = photoRights.credit;
      const thumb = `v/${name}_thumb.webp`;
      if (ownPath(recipe.thumb_path, userId) && await backend.copyImage(recipe.thumb_path!, thumb)) {
        publicContent.thumb_path = thumb;
        copied.push(thumb);
      }
    }
  }

  let submitted;
  try {
    submitted = await backend.submit({
      author: userId,
      sourceRecipeId: recipe.id,
      forkedFrom,
      familyId,
      familyTitle: review.familyTitle,
      content: publicContent,
      imagePath,
      aiScore: review.score,
      aiReasons: review.reasons,
    });
  } catch (e) {
    if (copied.length > 0) await backend.removeImages(copied).catch(() => {});
    throw e;
  }

  const family = await backend.family(submitted.variant_id);
  return {
    ...submitted,
    ai: { score: review.score, reasons: review.reasons },
    family: { id: family?.id ?? familyId, title: family?.title ?? review.familyTitle, is_new: familyId === null },
    image: imagePath !== null,
    image_withheld: photoRights.publishable ? null : (recipe.image_path ? "PHOTO_RIGHTS" : null),
    quota: await backend.quota(userId),
    diagnostics: `${trace}|cand:${candidates.length}|match:${review.familyMatch ?? (familyId ? "title" : "new")}`,
  };
}

/** Plat existant portant (presque) le nom proposé par l'IA, parmi les candidats puis par recherche. */
async function sameFamily(backend: PublishBackend, title: string, candidates: FamilyCandidate[]): Promise<string | null> {
  const wanted = normalizeTitle(title);
  const exact = candidates.find((f) => normalizeTitle(f.title) === wanted);
  if (exact) return exact.id;
  const byTitle = await backend.familyCandidates(title, CANDIDATES);
  const close = byTitle.find((f) => normalizeTitle(f.title) === wanted || f.similarity >= SAME_FAMILY_SIMILARITY);
  return close?.id ?? null;
}

function ownPath(path: string | null, userId: string): boolean {
  return !!path && path.startsWith(`${userId}/`) && !path.includes("..");
}

function secondsUntil(at: string | null, now: number): number | undefined {
  if (!at) return undefined;
  return Math.max(1, Math.ceil((Date.parse(at) - now) / 1000));
}

// --- Supabase ---

const PRIVATE_BUCKET = "recipe-images";
const PUBLIC_BUCKET = "community-images";
const MAX_IMAGE_BYTES = 2 * 1024 * 1024;

function dbError(where: string): never {
  throw new AppError("PUBLISH_FAILED", { hint: `db_${where}` });
}

export function supabaseBackend(admin: SupabaseClient): PublishBackend {
  return {
    async pseudo(userId) {
      const { data, error } = await admin.from("profiles").select("pseudo").eq("id", userId).maybeSingle();
      if (error) dbError("profile");
      return (data?.pseudo as string | null) ?? null;
    },
    async suspended(userId) {
      const { data, error } = await admin.from("profiles").select("suspended_at").eq("id", userId).maybeSingle();
      if (error) dbError("profile");
      return Boolean(data?.suspended_at);
    },
    async recipe(userId, recipeId) {
      const { data, error } = await admin.from("recipes").select(RECIPE_COLUMNS)
        .eq("id", recipeId).eq("owner_id", userId).is("deleted_at", null).maybeSingle();
      if (error) dbError("recipe");
      return data as PrivateRecipe | null;
    },
    async ingredients(userId, recipeId) {
      const { data, error } = await admin.from("ingredients").select(INGREDIENT_COLUMNS)
        .eq("recipe_id", recipeId).eq("owner_id", userId).is("deleted_at", null).order("position");
      if (error) dbError("ingredients");
      return (data ?? []) as PrivateIngredient[];
    },
    async steps(userId, recipeId) {
      const { data, error } = await admin.from("steps").select(STEP_COLUMNS)
        .eq("recipe_id", recipeId).eq("owner_id", userId).is("deleted_at", null).order("position");
      if (error) dbError("steps");
      return (data ?? []) as PrivateStep[];
    },
    async quota(userId) {
      const { data, error } = await admin.rpc("community_publish_quota", { p_user: userId });
      const row = Array.isArray(data) ? data[0] : data;
      if (error || !row) dbError("quota");
      return row as PublishQuota;
    },
    async aiMinScore() {
      const { data } = await admin.from("community_config").select("value").eq("key", "verification").maybeSingle();
      const value = Number(data?.value?.ai_min_score);
      return Number.isFinite(value) ? value : DEFAULT_AI_MIN_SCORE;
    },
    async existingVariant(userId, recipeId) {
      const { data, error } = await admin.from("community_variants").select("id, family_id")
        .eq("author_id", userId).eq("source_recipe_id", recipeId).maybeSingle();
      if (error) dbError("variant");
      return data as { id: string; family_id: string } | null;
    },
    async variantFamily(variantId) {
      const { data, error } = await admin.from("community_variants").select("family_id").eq("id", variantId).maybeSingle();
      if (error) dbError("fork");
      return (data?.family_id as string | undefined) ?? null;
    },
    async savedVariant(userId, recipeId) {
      const { data, error } = await admin.from("community_saves").select("variant_id")
        .eq("user_id", userId).eq("recipe_id", recipeId).maybeSingle();
      if (error) dbError("saved");
      return (data?.variant_id as string | undefined) ?? null;
    },
    async familyCandidates(title, limit) {
      const { data, error } = await admin.rpc("community_family_candidates", { p_title: title, p_limit: limit });
      if (error) dbError("families");
      return ((data ?? []) as FamilyCandidate[]).map((f) => ({ ...f, similarity: Number(f.similarity) }));
    },
    async copyImage(privatePath, publicPath) {
      const { data, error } = await admin.storage.from(PRIVATE_BUCKET).download(privatePath);
      if (error || !data || data.size > MAX_IMAGE_BYTES) return false;
      const upload = await admin.storage.from(PUBLIC_BUCKET)
        .upload(publicPath, await data.arrayBuffer(), { contentType: "image/webp", upsert: false });
      return !upload.error;
    },
    async removeImages(publicPaths) {
      await admin.storage.from(PUBLIC_BUCKET).remove(publicPaths);
    },
    async submit(args) {
      const { data, error } = await admin.rpc("community_submit_version", {
        p_author: args.author,
        p_source_recipe_id: args.sourceRecipeId,
        p_forked_from: args.forkedFrom,
        p_family_id: args.familyId,
        p_family_title: args.familyTitle,
        p_content: args.content,
        p_image_path: args.imagePath,
        p_ai_score: args.aiScore,
        p_ai_reasons: args.aiReasons,
      });
      if (error) {
        if (error.message?.includes("quota_exceeded")) throw new AppError("PUBLISH_LIMIT");
        if (error.message?.includes("content_incomplete")) throw new AppError("CONTENT_INCOMPLETE");
        dbError("submit");
      }
      const row = Array.isArray(data) ? data[0] : data;
      if (!row) dbError("submit_empty");
      return row as { variant_id: string; version_id: string; status: string };
    },
    async family(variantId) {
      const familyId = await this.variantFamily(variantId);
      if (!familyId) return null;
      const { data } = await admin.from("community_families").select("id, title").eq("id", familyId).maybeSingle();
      return data as { id: string; title: string } | null;
    },
  };
}

if (import.meta.main) {
  // CORS : le site appelle aussi cette fonction (site-web.md §3 bis).
  Deno.serve(withSiteCors(async (req: Request) => {
    const started = Date.now();
    try {
      const contentLength = Number(req.headers.get("Content-Length") ?? "0");
      if (contentLength > MAX_BODY_BYTES) return errorResponse("PAYLOAD_TOO_LARGE");
      const user = await requireUser(req);
      // Publier exige un compte (application utilisable sans compte, 2026-11-07).
      if (user.anonymous) throw new AppError("ACCOUNT_REQUIRED");
      const body = await req.json().catch(() => ({}));
      const { diagnostics, ...result } = await handlePublish(body, {
        backend: supabaseBackend(supabaseAdmin()),
        admin: supabaseAdmin(),
        userId: user.id,
      });
      logInfo({
        fn: "community-publish",
        event: `publish_${result.status.toLowerCase()}`,
        reason: diagnostics,
        durationMs: Date.now() - started,
        userHash: await userHash(user.id),
      });
      return jsonResponse(result);
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "community-publish", event: "publish_error", code: e.code, reason: e.extras.hint, durationMs: Date.now() - started });
        return errorResponse(e.code, e.extras);
      }
      const reason = `unexpected_${e instanceof Error ? e.name : typeof e}`.replace(/[^A-Za-z0-9_]/g, "");
      logWarn({ fn: "community-publish", event: "publish_error", code: "UNEXPECTED", reason });
      return errorResponse("PUBLISH_FAILED", { hint: reason });
    }
  }));
}
