// Communauté (W15) : mêmes RPC que l'application (SupabaseCommunityRepository) pour chercher,
// découvrir, lire une fiche publique, l'ajouter à mes recettes (copie privée FORKED), la noter, la
// signaler, vérifier les recettes des autres (« À vérifier ») et publier (`community-publish`).
import { FunctionsHttpError, type SupabaseClient } from "@supabase/supabase-js";
import type { RecipeDraft } from "@shared/bounds.ts";
import {
  card, categoryRows, type CategoryRow, type CommunityCard, type CommunityError, copyAttribution, discoverFeed, type DiscoverFeed,
  errorFromDatabase, errorFromFunction, MAX_REPORT_NOTE, publicContent, type PublicContent, type ReportReason,
} from "@shared/community.ts";
import { DIET_FLAGS } from "@shared/library.ts";
import { resolveUnit } from "@shared/ingredients.ts";
import { saveRecipe } from "./data.ts";
import { storePhoto } from "./detail.ts";
import { canEncodeWebp, fromUrl } from "./photos.ts";

export class CommunityFailure extends Error {
  constructor(readonly error: CommunityError, readonly retryAfterS: number | null = null) {
    super(error);
  }
}

async function rpc<T>(db: SupabaseClient, fn: string, args?: Record<string, unknown>): Promise<T> {
  let result;
  try {
    result = args ? await db.rpc(fn, args) : await db.rpc(fn);
  } catch {
    throw new CommunityFailure("NETWORK");
  }
  if (result.error) {
    const e = result.error as { message?: string; details?: string; code?: string };
    if (!e.code && !e.message) throw new CommunityFailure("NETWORK");
    throw new CommunityFailure(errorFromDatabase(`${e.code ?? ""} ${e.message ?? ""} ${e.details ?? ""}`));
  }
  return result.data as T;
}

const cards = (rows: unknown): CommunityCard[] => (Array.isArray(rows) ? rows : []).map((r) => card(r as Record<string, unknown>));

export interface SearchFilters {
  query: string | null;
  tag: string | null;
  maxMinutes: number | null;
  difficulty: string | null;
  minStars: number | null;
  includeUnverified: boolean;
}

export const NO_FILTERS: SearchFilters = { query: null, tag: null, maxMinutes: null, difficulty: null, minStars: null, includeUnverified: false };

export function filtersEmpty(f: SearchFilters): boolean {
  return !f.query && !f.tag && f.maxMinutes === null && f.difficulty === null && f.minStars === null;
}

export async function search(db: SupabaseClient, f: SearchFilters, limit = 30, offset = 0): Promise<CommunityCard[]> {
  return cards(await rpc(db, "community_search", {
    ...(f.query?.trim() ? { p_query: f.query.trim() } : {}),
    ...(f.tag ? { p_tag: f.tag } : {}),
    ...(f.maxMinutes !== null ? { p_max_minutes: f.maxMinutes } : {}),
    ...(f.difficulty ? { p_difficulty: f.difficulty } : {}),
    ...(f.minStars !== null ? { p_min_stars: f.minStars } : {}),
    p_include_unverified: f.includeUnverified, p_limit: limit, p_offset: offset,
  }));
}

export async function browse(db: SupabaseClient, includeUnverified: boolean, perCategory = 10): Promise<CategoryRow[]> {
  return categoryRows(cards(await rpc(db, "community_browse", { p_per_category: perCategory, p_include_unverified: includeUnverified })));
}

export async function discover(db: SupabaseClient, perSection = 10): Promise<DiscoverFeed> {
  return discoverFeed(cards(await rpc(db, "community_discover", { p_per_section: perSection })));
}

export interface CommunityMe {
  is_admin: boolean;
  can_review: boolean;
  pseudo: string | null;
  pending_reviews: number;
}

export async function me(db: SupabaseClient): Promise<CommunityMe | null> {
  const rows = await rpc<CommunityMe[] | null>(db, "community_me");
  return rows?.[0] ?? null;
}

export interface PublicRecipe {
  variant_id: string;
  family_id: string;
  family_title: string;
  variant_count: number;
  version_id: string;
  version_number: number;
  status: string | null;
  official: boolean;
  mine: boolean;
  content: PublicContent;
  image_path: string | null;
  author_pseudo: string | null;
  rating_avg: number | null;
  rating_count: number;
  my_stars: number | null;
  saved: boolean;
  can_rate: boolean;
  reported: boolean;
  published_at: string | null;
}

export async function variant(db: SupabaseClient, variantId: string): Promise<PublicRecipe> {
  const rows = await rpc<Record<string, unknown>[] | null>(db, "community_variant", { p_variant: variantId });
  const r = rows?.[0];
  if (!r) throw new CommunityFailure("NOT_FOUND");
  return {
    ...(r as unknown as PublicRecipe),
    variant_count: typeof r.variant_count === "number" ? r.variant_count : 1,
    version_number: typeof r.version_number === "number" ? r.version_number : 1,
    rating_count: typeof r.rating_count === "number" ? r.rating_count : 0,
    official: r.official === true, mine: r.mine === true, saved: r.saved === true, can_rate: r.can_rate === true,
    reported: r.reported === true,
    content: publicContent(r.content, String(r.family_title ?? "")),
  };
}

export interface FamilyVariant {
  family_title: string;
  variant_id: string;
  title: string;
  author_pseudo: string | null;
  is_official: boolean;
  is_mine: boolean;
  rating_avg: number | null;
  rating_count: number;
  public_state: string | null;
  match_kind: string | null;
}

export async function familyVariants(db: SupabaseClient, familyId: string): Promise<FamilyVariant[]> {
  return (await rpc<FamilyVariant[] | null>(db, "community_family_variants", { p_family: familyId })) ?? [];
}

/** URL publique d'une image du bucket `community-images`. */
export function publicImageUrl(db: SupabaseClient, path: string): string {
  return db.storage.from("community-images").getPublicUrl(path).data.publicUrl;
}

/**
 * « Ajouter à mes recettes » : le serveur retient l'ajout (ce qui permet de noter), la copie privée
 * (FORKED, « D'après @pseudo ») est écrite comme une recette du site, puis la photo publique est
 * recopiée dans le bucket privé sans faire attendre (CommunitySaver).
 */
export async function saveCopy(db: SupabaseClient, owner: string, variantId: string, lang: "fr" | "en", untitled: string): Promise<string> {
  const recipeId = crypto.randomUUID();
  const rows = await rpc<{ content: unknown; image_path: string | null; author_pseudo: string | null }[] | null>(
    db, "community_save", { p_variant: variantId, p_recipe: recipeId },
  );
  const copy = rows?.[0];
  if (!copy) throw new CommunityFailure("NOT_FOUND");
  const c = publicContent(copy.content, untitled);
  const draft: RecipeDraft = {
    title: c.title, description: c.description, notes: c.notes, servings: c.servings, prep_time: c.prep_time, cook_time: c.cook_time,
    total_time: c.total_time, cuisine: c.cuisine, tags: c.tags, source_url: c.source_url,
    source_name: copyAttribution(copy.author_pseudo, c.source_name, lang), language: c.language,
    ingredients: c.ingredients.map((i) => ({
      name: i.name, quantity: i.quantity, quantity_max: i.quantity_max, unit: i.unit ? resolveUnit(i.unit) ?? i.unit : null,
      note: i.note, group_name: i.group, original_text: null,
    })),
    steps: c.steps.map((s) => ({ text: s.text, timer_seconds: s.timer_seconds })),
  };
  const nulls = (n: number) => Array.from({ length: n }, () => null);
  await saveRecipe(db, owner, { draft, ingredientIds: nulls(draft.ingredients.length), stepIds: nulls(draft.steps.length) },
    null, "FORKED", untitled, recipeId);
  // Difficulté et régimes reconnus : hors du brouillon de l'éditeur, écrits à part.
  const diets = c.diet_flags.filter((f) => (DIET_FLAGS as readonly string[]).includes(f));
  const difficulty = c.difficulty && ["EASY", "MEDIUM", "HARD"].includes(c.difficulty) ? c.difficulty : null;
  if (diets.length || difficulty) {
    await db.from("recipes").update({ diet_flags: diets, difficulty }).eq("id", recipeId);
  }
  if (copy.image_path && canEncodeWebp()) {
    const url = publicImageUrl(db, copy.image_path);
    void fromUrl(url)
      .then(({ photo, thumb }) => storePhoto(db, owner, recipeId, photo, thumb, { source: "WEB", url }))
      .catch(() => undefined);
  }
  return recipeId;
}

export async function rate(db: SupabaseClient, variantId: string, stars: number): Promise<{ rating_avg: number | null; rating_count: number }> {
  const rows = await rpc<{ rating_avg: number | null; rating_count: number }[] | null>(db, "community_rate", { p_variant: variantId, p_stars: stars });
  return rows?.[0] ?? { rating_avg: null, rating_count: 0 };
}

/** @return vrai si la recette est masquée tout de suite (assez de signalements). */
export async function report(db: SupabaseClient, variantId: string, reason: ReportReason, note: string): Promise<boolean> {
  const trimmed = note.trim().slice(0, MAX_REPORT_NOTE);
  return (await rpc<boolean>(db, "community_report", { p_variant: variantId, p_reason: reason, ...(trimmed ? { p_note: trimmed } : {}) })) === true;
}

export interface ReviewItem {
  version_id: string;
  variant_id: string;
  family_title: string;
  version_number: number;
  title: string;
  content: PublicContent;
  image_path: string | null;
  ai_score: number | null;
  approve_count: number;
  reject_count: number;
}

export async function reviewQueue(db: SupabaseClient, limit = 10): Promise<ReviewItem[]> {
  const rows = (await rpc<Record<string, unknown>[] | null>(db, "community_review_queue", { p_limit: limit })) ?? [];
  return rows.map((r) => ({
    ...(r as unknown as ReviewItem),
    version_number: typeof r.version_number === "number" ? r.version_number : 1,
    approve_count: typeof r.approve_count === "number" ? r.approve_count : 0,
    reject_count: typeof r.reject_count === "number" ? r.reject_count : 0,
    content: publicContent(r.content, String(r.title ?? "")),
  }));
}

/** @return le statut de la version après cet avis (VERIFIED, REJECTED…). */
export async function review(db: SupabaseClient, versionId: string, approve: boolean, reasons: string[]): Promise<string> {
  return String(await rpc(db, "community_review", { p_version: versionId, p_approve: approve, p_reasons: reasons }));
}

// --- Publier ------------------------------------------------------------------------------------

export interface PublishResult {
  variant_id: string;
  version_id: string;
  status: string;
  ai?: { score?: number | null; reasons?: unknown } | null;
  family?: { title?: string | null } | null;
  approvals_needed?: number | null;
}

/** Publication (ou nouvelle version) de ma recette ; le serveur relit la recette telle qu'elle est enregistrée. */
export async function publish(db: SupabaseClient, recipeId: string, updatedAt: string, forkedFromVariant: string | null): Promise<PublishResult> {
  let result;
  try {
    result = await db.functions.invoke("community-publish", {
      body: { recipe_id: recipeId, updated_at: updatedAt, ...(forkedFromVariant ? { forked_from_variant_id: forkedFromVariant } : {}) },
    });
  } catch {
    throw new CommunityFailure("NETWORK");
  }
  if (result.error) {
    if (result.error instanceof FunctionsHttpError) {
      const body = await (result.error.context as Response).json().catch(() => null) as
        | { error?: string; hint?: string; retry_after_s?: number } | null;
      throw new CommunityFailure(errorFromFunction(body?.error, body?.hint), body?.retry_after_s ?? null);
    }
    // Fonction injoignable (réseau, ou CORS pas encore déployé pour le site).
    throw new CommunityFailure("NETWORK");
  }
  return result.data as PublishResult;
}
