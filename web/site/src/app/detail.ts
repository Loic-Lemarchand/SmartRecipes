// Données de la fiche d'une recette (W7, site-web.md §3 bis) : état personnel (favori, note, mes
// notes), ajout aux courses, photo, IA avancée, signalement d'un résultat de l'IA, Communauté. Mêmes
// tables, mêmes fonctions serveur et mêmes règles que l'application.
import type { SupabaseClient } from "@supabase/supabase-js";
import { readUnit } from "@shared/ingredients.ts";
import { userRecipeStateId } from "@shared/ids.ts";
import { ACCEPTED, type AssistantAction, type AssistantExchange, historyFor, replyActions } from "@shared/assistant.ts";
import { type ExistingItem, mergeSelections, planItems, type Selection, type ShoppingIngredient } from "@shared/shopping.ts";
import {
  aiRecipe, callFunction, classifyAisle, FunctionError, mainList, type Recipe, type RecipeState, STATE_COLUMNS,
} from "./data.ts";

const BUCKET = "recipe-images";
const now = () => new Date().toISOString();

function check<T>(result: { data: T; error: unknown }): T {
  if (result.error) throw result.error;
  return result.data;
}

// ---------------------------------------------------------------------------------------------
// État personnel (user_recipe_state) : une ligne par compte et par recette, identifiant déterministe.

export async function getRecipeState(db: SupabaseClient, recipeId: string): Promise<RecipeState | null> {
  return check(
    await db.from("user_recipe_state").select(STATE_COLUMNS).eq("recipe_id", recipeId).is("deleted_at", null).maybeSingle(),
  ) as RecipeState | null;
}

/** Colonnes de user_recipe_state écrites par le site. */
export type StateColumn =
  | "is_favorite" | "personal_rating" | "personal_notes" | "last_cooked_at"
  | "cooking_active" | "cooking_step" | "cooking_servings" | "pinned_at";

/**
 * Crée la ligne si besoin et n'écrit que les colonnes données (ENSURE_THEN_PATCH de l'application) :
 * l'upsert de PostgREST ne met à jour que les colonnes envoyées.
 */
export async function patchRecipeState(
  db: SupabaseClient,
  owner: string,
  recipeId: string,
  columns: Partial<Pick<RecipeState, StateColumn>>,
): Promise<void> {
  const id = await userRecipeStateId(owner, recipeId);
  check(await db.from("user_recipe_state").upsert({ id, owner_id: owner, recipe_id: recipeId, ...columns, updated_at: now() }));
}

// ---------------------------------------------------------------------------------------------
// « Ajouter aux courses »

interface ItemRow {
  id: string;
  name: string;
  normalized_key: string;
  quantity: number | null;
  unit: string | null;
  is_checked: boolean;
  is_manual: boolean;
  source_recipe_ids: string[];
}

/**
 * Ajoute une ou plusieurs recettes à LA liste (fusion des quantités) ; renvoie le nom de la liste et
 * le nombre d'articles écrits.
 */
export async function addToShopping(
  db: SupabaseClient,
  owner: string,
  selection: Selection | Selection[],
  defaultListName: string,
  /** Clés d'ingrédients déjà dans Mon frigo, à ne pas ajouter. */
  pantry: Set<string> = new Set(),
): Promise<{ list: string; count: number }> {
  const selections = Array.isArray(selection) ? selection : [selection];
  const list = await mainList(db, owner, defaultListName);
  const rows = check(
    await db.from("shopping_items")
      .select("id,name,normalized_key,quantity,unit,is_checked,is_manual,source_recipe_ids")
      .eq("list_id", list.id).is("deleted_at", null),
  ) as ItemRow[];
  const existing: ExistingItem[] = rows.map((r) => ({
    id: r.id, name: r.name, normalizedName: r.normalized_key, quantity: r.quantity === null ? null : Number(r.quantity),
    unit: readUnit(r.unit).unit, isChecked: r.is_checked, isManual: r.is_manual, sourceRecipeIds: r.source_recipe_ids ?? [],
  }));
  const planned = planItems(existing, mergeSelections(selections, classifyAisle, existing, pantry));
  const stamp = now();
  let position = Date.now();
  for (const item of planned) {
    if (item.existingId) {
      check(await db.from("shopping_items").update({
        quantity: item.quantity, unit: item.unit, source_recipe_ids: item.sourceRecipeIds, updated_at: stamp,
      }).eq("id", item.existingId));
    } else {
      check(await db.from("shopping_items").insert({
        id: crypto.randomUUID(), list_id: list.id, owner_id: owner, name: item.name.slice(0, 120),
        normalized_key: item.normalizedName, quantity: item.quantity, unit: item.unit, aisle: item.aisle,
        is_checked: false, is_manual: false, in_pantry: false, note: item.note?.slice(0, 200) ?? null,
        source_recipe_ids: item.sourceRecipeIds, position: position++, updated_at: stamp,
      }));
    }
  }
  return { list: list.name, count: planned.length };
}

/** Ingrédients de plusieurs recettes (ajout depuis la liste de courses), par recette. */
export async function recipesIngredients(db: SupabaseClient, ids: string[]): Promise<Map<string, ShoppingIngredient[]>> {
  const out = new Map<string, ShoppingIngredient[]>();
  for (let start = 0; start < ids.length; start += 50) {
    const rows = check(
      await db.from("ingredients").select("id,recipe_id,position,name,normalized_name,quantity,unit,note")
        .in("recipe_id", ids.slice(start, start + 50)).is("deleted_at", null).order("position"),
    ) as { id: string; recipe_id: string; name: string; normalized_name: string | null; quantity: number | null; unit: string | null; note: string | null }[];
    for (const r of rows) {
      const ingredient: ShoppingIngredient = {
        id: r.id, name: r.name, normalized_name: r.normalized_name,
        quantity: r.quantity === null ? null : Number(r.quantity), unit: readUnit(r.unit).unit, note: r.note,
      };
      const list = out.get(r.recipe_id);
      if (list) list.push(ingredient);
      else out.set(r.recipe_id, [ingredient]);
    }
  }
  return out;
}

// ---------------------------------------------------------------------------------------------
// Photo : WebP 1600 px + miniature 480 px dans `recipe-images/{uid}/{recette}/…`, ancienne supprimée.

export interface ImageCredit {
  source: "OWN" | "WEB" | "FREE" | "AI";
  author?: string | null;
  license?: string | null;
  url?: string | null;
}

export function readCredit(raw: string | null): ImageCredit | null {
  if (!raw?.trim()) return null;
  try {
    const c = JSON.parse(raw) as ImageCredit;
    return ["OWN", "WEB", "FREE", "AI"].includes(c.source) ? c : null;
  } catch {
    return null;
  }
}

/** Même forme que `ImageCredit.encode()` de l'application (champs bornés, absents si vides). */
export function encodeCredit(c: ImageCredit): string {
  const out: Record<string, string> = { source: c.source };
  if (c.author) out.author = c.author.slice(0, 120);
  if (c.license) out.license = c.license.slice(0, 120);
  if (c.url && c.url.length <= 600) out.url = c.url;
  return JSON.stringify(out);
}

export async function storePhoto(
  db: SupabaseClient,
  owner: string,
  recipeId: string,
  photo: Blob,
  thumb: Blob,
  credit: ImageCredit,
): Promise<void> {
  const name = crypto.randomUUID();
  const photoPath = `${owner}/${recipeId}/${name}.webp`;
  const thumbPath = `${owner}/${recipeId}/${name}_thumb.webp`;
  const storage = db.storage.from(BUCKET);
  check(await storage.upload(photoPath, photo, { contentType: "image/webp", upsert: false }));
  check(await storage.upload(thumbPath, thumb, { contentType: "image/webp", upsert: false }));
  // Relue juste avant l'écriture : elle a pu changer pendant l'envoi.
  const current = check(
    await db.from("recipes").select("image_path,thumb_path").eq("id", recipeId).is("deleted_at", null).maybeSingle(),
  ) as { image_path: string | null; thumb_path: string | null } | null;
  if (!current) {
    await storage.remove([photoPath, thumbPath]);
    throw new Error("RECIPE_GONE");
  }
  check(await db.from("recipes").update({
    image_path: photoPath, thumb_path: thumbPath, image_credit: encodeCredit(credit), updated_at: now(),
  }).eq("id", recipeId));
  await cleanUp(db, [current.image_path, current.thumb_path]);
}

export async function removePhoto(db: SupabaseClient, recipeId: string): Promise<void> {
  const current = check(
    await db.from("recipes").select("image_path,thumb_path").eq("id", recipeId).maybeSingle(),
  ) as { image_path: string | null; thumb_path: string | null } | null;
  if (!current) return;
  check(await db.from("recipes").update({ image_path: null, thumb_path: null, image_credit: null, updated_at: now() }).eq("id", recipeId));
  await cleanUp(db, [current.image_path, current.thumb_path]);
}

async function cleanUp(db: SupabaseClient, paths: (string | null)[]) {
  const old = paths.filter((p): p is string => !!p);
  if (old.length) await db.storage.from(BUCKET).remove(old).catch(() => {});
}

// ---------------------------------------------------------------------------------------------
// IA avancée (Edge Function `recipe-ai`, quota du jour)

export interface Nutrition {
  servings: number;
  kcal: number;
  protein_g: number;
  carbs_g: number;
  fat_g: number;
  fiber_g: number;
  confidence: number;
  note: string | null;
}

export async function estimateNutrition(db: SupabaseClient, recipe: Recipe, locale: string): Promise<Nutrition> {
  const result = await callFunction<{ nutrition: Nutrition }>(db, "recipe-ai", { action: "nutrition", recipe: aiRecipe(recipe), locale });
  if (!result?.nutrition) throw new FunctionError("AI_INVALID_RESPONSE");
  return result.nutrition;
}

/** Illustration : dessin SVG ou image (base64). */
export async function illustrate(
  db: SupabaseClient,
  recipe: Recipe,
  locale: string,
): Promise<{ svg: string } | { mime: string; data: string }> {
  const result = await callFunction<{ svg?: string; image?: { mime: string; data_base64: string } }>(
    db, "recipe-ai", { action: "illustrate", recipe: aiRecipe(recipe), locale },
  );
  if (result?.svg) return { svg: result.svg };
  if (result?.image?.data_base64) return { mime: result.image.mime, data: result.image.data_base64 };
  throw new FunctionError("AI_NO_RESULT");
}

type CachedRecipe = { id: string; updated_at: string } | Recipe;

/** Ce dont dépend la nutrition par personne : ingrédients et nombre de personnes (null : liste sans ingrédients). */
function nutritionBasis(recipe: CachedRecipe): string | null {
  if (!("ingredients" in recipe && "steps" in recipe)) return null;
  const { servings, ingredients } = aiRecipe(recipe);
  return JSON.stringify([servings ?? 0, ...ingredients]);
}

/**
 * Nutrition déjà estimée (comme AiResultsCache) : valable tant que les ingrédients et les portions ne
 * changent pas. Le planning, qui n'a pas les ingrédients, se fie à la date de modification, remise à
 * jour ici quand seule une étiquette ou une photo a changé.
 */
export function cachedNutrition(recipe: CachedRecipe): Nutrition | null {
  try {
    const raw = localStorage.getItem(`faitout.nutrition.${recipe.id}`);
    const stored = raw ? JSON.parse(raw) as { updatedAt: string; basis?: string | null; value: Nutrition } : null;
    if (!stored) return null;
    const sameDate = stored.updatedAt === recipe.updated_at;
    const basis = nutritionBasis(recipe);
    if (!basis || !stored.basis) return sameDate ? stored.value : null;
    if (stored.basis !== basis) return null;
    if (!sameDate) keepNutrition(recipe, stored.value);
    return stored.value;
  } catch {
    return null;
  }
}

export function keepNutrition(recipe: CachedRecipe, value: Nutrition) {
  try {
    localStorage.setItem(`faitout.nutrition.${recipe.id}`, JSON.stringify({ updatedAt: recipe.updated_at, basis: nutritionBasis(recipe), value }));
  } catch {
    // Stockage refusé : l'estimation vaut pour cette visite.
  }
}

export type AiReportReason = "OFFENSIVE" | "DANGEROUS" | "WRONG" | "OTHER";

/** Signale un résultat de l'IA (illustration, recette mise en forme). */
export async function reportAi(
  db: SupabaseClient,
  kind: "ILLUSTRATION" | "RECIPE" | "ANSWER",
  reason: AiReportReason,
  recipeId: string,
  excerpt: string,
  note: string | null,
): Promise<void> {
  check(await db.rpc("report_ai_result", {
    p_kind: kind, p_reason: reason, p_recipe: recipeId, p_excerpt: excerpt.slice(0, 2000), p_note: note?.trim() || null,
  }));
}

// ---------------------------------------------------------------------------------------------
// Communauté : état de la publication de la recette et variantes publiques du plat

export interface PublishQuota {
  allowed: boolean;
  max_count: number | null;
  used: number;
  window_hours: number | null;
  unlimited: boolean;
  next_at: string | null;
}

export interface MyPublication {
  variant_id: string;
  family_title: string;
  variant_count: number;
  hidden: boolean;
  current_number: number | null;
  latest_number: number;
  latest_status: string | null;
  latest_ai_reasons: unknown;
  latest_submitted_at: string;
  approve_count: number;
  rating_avg: number | null;
  rating_count: number;
  latest_source_updated_at: string | null;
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

export async function myPublication(db: SupabaseClient, recipeId: string): Promise<{ publication: MyPublication | null; quota: PublishQuota | null }> {
  const [publication, quota] = await Promise.all([
    db.rpc("community_my_publication", { p_recipe: recipeId }),
    db.rpc("community_my_quota"),
  ]);
  const p = check(publication) as MyPublication[] | null;
  const q = check(quota) as PublishQuota[] | null;
  return { publication: p?.[0] ?? null, quota: q?.[0] ?? null };
}

export async function recipeVariants(db: SupabaseClient, recipeId: string, title: string): Promise<FamilyVariant[]> {
  const sent = title.trim().slice(0, 200);
  const first = await db.rpc("community_recipe_variants", { p_recipe: recipeId, ...(sent ? { p_title: sent } : {}) });
  return (check(first) ?? []) as FamilyVariant[];
}

/** Remarques de l'IA de la dernière version (`latest_ai_reasons`). */
export function reviewNotes(raw: unknown): string[] {
  if (!Array.isArray(raw)) return [];
  return raw.map((r) => (typeof r === "string" ? r : typeof r?.message === "string" ? r.message : null))
    .filter((m): m is string => !!m && m.trim() !== "");
}

// ---------------------------------------------------------------------------------------------
// Mode cuisine (W8) : progression, « Terminer », assistant

/** Recette réalisée (MarkCooked) : un cook_event (compteur tenu par le serveur) et last_cooked_at. */
export async function markCooked(db: SupabaseClient, owner: string, recipeId: string): Promise<void> {
  const at = now();
  // `device` n'accepte que PHONE ou WEAR : le site compte comme le téléphone.
  check(await db.from("cook_events").insert({
    id: crypto.randomUUID(), owner_id: owner, recipe_id: recipeId, cooked_at: at, device: "PHONE", updated_at: at,
  }));
  await patchRecipeState(db, owner, recipeId, {
    last_cooked_at: at, cooking_active: false, cooking_step: null, cooking_servings: null,
  });
}

/** Question libre sur la recette ou l'étape en cours (recipe-ai « ask »), réponse courte. */
/**
 * Question à l'assistant du mode cuisine : [history] pour les questions de suite, `accepts` annonce
 * les gestes que le site sait afficher (contrat : docs/contrat-ia.md).
 */
export async function askAssistant(
  db: SupabaseClient,
  recipe: Recipe,
  question: string,
  stepIndex: number | null,
  locale: string,
  history: AssistantExchange[] = [],
): Promise<{ answer: string; actions: AssistantAction[] }> {
  const past = historyFor(history).map((e) => ({ question: e.question.slice(0, 500), answer: e.answer.slice(0, 800) }));
  const result = await callFunction<{ answer?: string; actions?: unknown }>(db, "recipe-ai", {
    action: "ask", recipe: aiRecipe(recipe), question: question.trim(), locale, accepts: ACCEPTED,
    // Sans étape : question posée depuis la fiche, recette pas commencée.
    ...(stepIndex !== null ? { step_index: stepIndex } : {}),
    ...(past.length ? { history: past } : {}),
  });
  if (!result?.answer) throw new FunctionError("AI_INVALID_RESPONSE");
  return { answer: result.answer, actions: replyActions(result.answer, result.actions) };
}
