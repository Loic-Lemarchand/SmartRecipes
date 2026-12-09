// Accès aux données de l'espace connecté (site-web.md §3) : mêmes tables et mêmes règles que
// l'application. Chaque écriture pose `updated_at` (le déclencheur LWW ignore une écriture plus
// ancienne ou égale) ; une suppression pose `deleted_at` (jamais de `delete`) ; les identifiants
// sont créés ici (UUID). La sécurité reste dans la base (RLS).
import type { SupabaseClient } from "@supabase/supabase-js";
import aisleDictionary from "../../../../shared/src/main/resources/aisles_fr_en.json";
import { clampRecipe, cut, type RecipeDraft } from "@shared/bounds.ts";
import { makeAisleClassifier, normalizeIngredientName, type Aisle, type UnitSystem } from "@shared/ingredients.ts";

export const classifyAisle = makeAisleClassifier(aisleDictionary);

const now = () => new Date().toISOString();
const uuid = () => crypto.randomUUID();
const PAGE = 1000;
const BUCKET = "recipe-images";
const SIGNED_URL_SECONDS = 3600;

function check<T>(result: { data: T; error: unknown }): T {
  if (result.error) throw result.error;
  return result.data;
}

/** Toutes les lignes d'une requête, par pages (PostgREST plafonne une réponse). */
async function all<T>(query: (from: number, to: number) => PromiseLike<{ data: T[] | null; error: unknown }>) {
  const rows: T[] = [];
  for (let from = 0; ; from += PAGE) {
    const page = check(await query(from, from + PAGE - 1)) ?? [];
    rows.push(...page);
    if (page.length < PAGE) return rows;
  }
}

// ---------------------------------------------------------------------------------------------
// Recettes

export interface RecipeSummary {
  id: string;
  title: string;
  tags: string[];
  thumb_path: string | null;
  image_path: string | null;
  total_time: number | null;
  prep_time: number | null;
  cook_time: number | null;
  servings: number | null;
  updated_at: string;
}

export interface Ingredient {
  id: string;
  position: number;
  group_name: string | null;
  quantity: number | null;
  quantity_max: number | null;
  unit: string | null;
  name: string;
  normalized_name: string;
  note: string | null;
  original_text: string | null;
}

export interface Step {
  id: string;
  position: number;
  text: string;
  timer_seconds: number | null;
}

export interface Recipe extends RecipeSummary {
  description: string | null;
  cuisine: string | null;
  source_url: string | null;
  source_name: string | null;
  language: string | null;
  origin: string;
  ingredients: Ingredient[];
  steps: Step[];
}

const SUMMARY = "id,title,tags,thumb_path,image_path,total_time,prep_time,cook_time,servings,updated_at";

export function listRecipes(db: SupabaseClient): Promise<RecipeSummary[]> {
  return all<RecipeSummary>((from, to) =>
    db.from("recipes").select(SUMMARY).is("deleted_at", null).order("title").order("id").range(from, to)
  );
}

export async function getRecipe(db: SupabaseClient, id: string): Promise<Recipe | null> {
  const recipe = check(
    await db.from("recipes")
      .select(`${SUMMARY},description,cuisine,source_url,source_name,language,origin`)
      .eq("id", id).is("deleted_at", null).maybeSingle(),
  );
  if (!recipe) return null;
  const [ingredients, steps] = await Promise.all([
    db.from("ingredients")
      .select("id,position,group_name,quantity,quantity_max,unit,name,normalized_name,note,original_text")
      .eq("recipe_id", id).is("deleted_at", null).order("position"),
    db.from("steps").select("id,position,text,timer_seconds").eq("recipe_id", id).is("deleted_at", null)
      .order("position"),
  ]);
  return { ...(recipe as Omit<Recipe, "ingredients" | "steps">), ingredients: check(ingredients) ?? [], steps: check(steps) ?? [] };
}

/** Adresses signées de courte durée des photos (bucket privé). */
export async function signedUrls(db: SupabaseClient, paths: string[]): Promise<Record<string, string>> {
  const unique = [...new Set(paths.filter(Boolean))];
  if (unique.length === 0) return {};
  const { data, error } = await db.storage.from(BUCKET).createSignedUrls(unique, SIGNED_URL_SECONDS);
  if (error || !data) return {};
  const out: Record<string, string> = {};
  for (const entry of data) if (entry.path && entry.signedUrl) out[entry.path] = entry.signedUrl;
  return out;
}

export interface EditableRecipe {
  draft: RecipeDraft;
  /** Identifiants des lignes gardées, dans l'ordre (null pour une ligne nouvelle). */
  ingredientIds: (string | null)[];
  stepIds: (string | null)[];
}

/**
 * Crée ou met à jour une recette avec ses ingrédients et ses étapes. Les lignes retirées sont
 * supprimées (`deleted_at`) ; les autres gardent leur identifiant (la synchronisation de
 * l'application les reconnaît).
 */
export async function saveRecipe(
  db: SupabaseClient,
  owner: string,
  edit: EditableRecipe,
  existing: Recipe | null,
  origin: "CREATED" | "IMPORTED",
  untitled: string,
): Promise<string> {
  const id = existing?.id ?? uuid();
  const stamp = now();
  const r = clampRecipe(edit.draft, untitled);
  // Ce que la borne a retiré n'a plus d'identifiant : on recale par nom de ligne gardée.
  const ingredientIds = edit.draft.ingredients.map((ing, i) => (cut(ing.name, 200) ? edit.ingredientIds[i] : undefined))
    .filter((x) => x !== undefined) as (string | null)[];
  const stepIds = edit.draft.steps.map((s, i) => (cut(s.text, 4000) ? edit.stepIds[i] : undefined))
    .filter((x) => x !== undefined) as (string | null)[];

  const row: Record<string, unknown> = {
    id, owner_id: owner, title: r.title, description: r.description, servings: r.servings,
    prep_time: r.prep_time, cook_time: r.cook_time, total_time: r.total_time, cuisine: r.cuisine, tags: r.tags,
    source_url: r.source_url, source_name: r.source_name, language: r.language, updated_at: stamp,
  };
  if (!existing) {
    row.origin = origin;
    row.visibility = "PRIVATE";
  }
  check(await db.from("recipes").upsert(row));

  const ingredients = r.ingredients.map((ing, position) => ({
    id: ingredientIds[position] ?? uuid(), recipe_id: id, owner_id: owner, position, ...ing,
    normalized_name: normalizeIngredientName(ing.name), updated_at: stamp, deleted_at: null,
  }));
  const steps = r.steps.map((s, position) => ({
    id: stepIds[position] ?? uuid(), recipe_id: id, owner_id: owner, position, ...s, updated_at: stamp,
    deleted_at: null,
  }));
  if (ingredients.length) check(await db.from("ingredients").upsert(ingredients));
  if (steps.length) check(await db.from("steps").upsert(steps));

  if (existing) {
    const keptIngredients = new Set(ingredients.map((i) => i.id));
    const keptSteps = new Set(steps.map((s) => s.id));
    const goneIngredients = existing.ingredients.filter((i) => !keptIngredients.has(i.id)).map((i) => i.id);
    const goneSteps = existing.steps.filter((s) => !keptSteps.has(s.id)).map((s) => s.id);
    const gone = { deleted_at: stamp, updated_at: stamp };
    if (goneIngredients.length) check(await db.from("ingredients").update(gone).in("id", goneIngredients));
    if (goneSteps.length) check(await db.from("steps").update(gone).in("id", goneSteps));
  }
  return id;
}

/** Suppression : la base propage `deleted_at` aux ingrédients, étapes et collections. */
export async function deleteRecipe(db: SupabaseClient, id: string): Promise<void> {
  const stamp = now();
  check(await db.from("recipes").update({ deleted_at: stamp, updated_at: stamp }).eq("id", id));
}

export interface ParsedRecipe {
  title?: string | null;
  description?: string | null;
  servings?: number | null;
  prep_time?: number | null;
  cook_time?: number | null;
  total_time?: number | null;
  cuisine?: string | null;
  tags?: string[];
  source_url?: string | null;
  source_name?: string | null;
  language?: string | null;
  ingredients?: { quantity?: number | null; unit?: string | null; name: string; note?: string | null; group?: string | null }[];
  steps?: { order: number; text: string; timer_seconds?: number | null }[];
}

export class FunctionError extends Error {
  constructor(readonly code: string, readonly retryAfter: number | null = null) {
    super(code);
  }
}

/** Appelle une Edge Function et renvoie le corps JSON, ou lève FunctionError(code). */
async function callFunction<T>(db: SupabaseClient, name: string, body: unknown): Promise<T | null> {
  const { data, error } = await db.functions.invoke(name, { body: body as Record<string, unknown> });
  if (!error) return (data ?? null) as T | null;
  const context = (error as { context?: Response }).context;
  let code = "NETWORK";
  let retry: number | null = null;
  if (context && typeof context.json === "function") {
    const payload = await context.json().catch(() => null) as { error?: string; retry_after_s?: number } | null;
    code = payload?.error ?? `HTTP_${context.status}`;
    retry = payload?.retry_after_s ?? null;
  }
  throw new FunctionError(code, retry);
}

/** Import depuis une adresse web (Edge Function `parse-recipe`, mêmes quotas que l'application). */
export async function parseUrl(db: SupabaseClient, url: string, locale: string): Promise<ParsedRecipe> {
  const result = await callFunction<{ recipe: ParsedRecipe }>(db, "parse-recipe", { kind: "URL", url, locale });
  if (!result?.recipe) throw new FunctionError("NO_RECIPE_FOUND");
  return result.recipe;
}

export async function deleteAccount(db: SupabaseClient): Promise<void> {
  await callFunction(db, "delete-account", {});
}

// ---------------------------------------------------------------------------------------------
// Collections (manuelles ; les collections automatiques restent dans l'application)

export interface Collection {
  id: string;
  name: string;
  emoji: string | null;
  color: string | null;
  position: number;
  recipeIds: string[];
}

export async function listCollections(db: SupabaseClient): Promise<Collection[]> {
  const [collections, links] = await Promise.all([
    all<Omit<Collection, "recipeIds"> & { smart_filter: unknown }>((from, to) =>
      db.from("collections").select("id,name,emoji,color,position,smart_filter").is("deleted_at", null)
        .order("position").order("name").range(from, to)
    ),
    all<{ collection_id: string; recipe_id: string; position: number }>((from, to) =>
      db.from("collection_recipes").select("collection_id,recipe_id,position").is("deleted_at", null)
        .order("position").range(from, to)
    ),
  ]);
  return collections.filter((c) => c.smart_filter === null).map(({ smart_filter: _, ...c }) => ({
    ...c,
    recipeIds: links.filter((l) => l.collection_id === c.id).map((l) => l.recipe_id),
  }));
}

export async function createCollection(db: SupabaseClient, owner: string, name: string, position: number) {
  const id = uuid();
  check(await db.from("collections").insert({ id, owner_id: owner, name: name.trim().slice(0, 60), position, updated_at: now() }));
  return id;
}

export async function renameCollection(db: SupabaseClient, id: string, name: string) {
  check(await db.from("collections").update({ name: name.trim().slice(0, 60), updated_at: now() }).eq("id", id));
}

export async function deleteCollection(db: SupabaseClient, id: string) {
  const stamp = now();
  check(await db.from("collection_recipes").update({ deleted_at: stamp, updated_at: stamp }).eq("collection_id", id).is("deleted_at", null));
  check(await db.from("collections").update({ deleted_at: stamp, updated_at: stamp }).eq("id", id));
}

/** Ajoute ou retire une recette ; une ligne retirée auparavant est reprise (clé unique). */
export async function setInCollection(db: SupabaseClient, owner: string, collectionId: string, recipeId: string, inside: boolean) {
  const stamp = now();
  const existing = check(
    await db.from("collection_recipes").select("id").eq("collection_id", collectionId).eq("recipe_id", recipeId).maybeSingle(),
  ) as { id: string } | null;
  if (!inside) {
    if (existing) check(await db.from("collection_recipes").update({ deleted_at: stamp, updated_at: stamp }).eq("id", existing.id));
    return;
  }
  if (existing) {
    check(await db.from("collection_recipes").update({ deleted_at: null, updated_at: stamp, position: Date.now() }).eq("id", existing.id));
  } else {
    check(await db.from("collection_recipes").insert({
      id: uuid(), owner_id: owner, collection_id: collectionId, recipe_id: recipeId, position: Date.now(), updated_at: stamp,
    }));
  }
}

// ---------------------------------------------------------------------------------------------
// Famille et groupes

export interface Member {
  userId: string;
  pseudo: string | null;
  isOwner: boolean;
  isMe: boolean;
}

export interface Household {
  id: string;
  kind: "FAMILY" | "GROUP";
  name: string;
  members: Member[];
}

export async function listHouseholds(db: SupabaseClient, me: string): Promise<Household[]> {
  const households = check(await db.from("households").select("id,kind,name").is("deleted_at", null).order("created_at")) as
    { id: string; kind: string; name: string }[];
  if (households.length === 0) return [];
  const members = check(
    await db.from("household_members").select("household_id,user_id,role").is("deleted_at", null)
      .in("household_id", households.map((h) => h.id)).order("joined_at"),
  ) as { household_id: string; user_id: string; role: string }[];
  const profiles = check(
    await db.from("profiles").select("id,pseudo").in("id", [...new Set(members.map((m) => m.user_id))]),
  ) as { id: string; pseudo: string | null }[];
  const pseudo = new Map(profiles.map((p) => [p.id, p.pseudo?.trim() || null]));
  return households.map((h) => ({
    id: h.id,
    kind: h.kind === "FAMILY" ? "FAMILY" : "GROUP",
    name: h.name,
    members: members.filter((m) => m.household_id === h.id).map((m) => ({
      userId: m.user_id, pseudo: pseudo.get(m.user_id) ?? null, isOwner: m.role === "OWNER", isMe: m.user_id === me,
    })),
  }));
}

export async function inviteCode(db: SupabaseClient, householdId: string): Promise<string> {
  const code = check(await db.rpc("create_household_invitation", { p_household: householdId })) as unknown;
  return typeof code === "string" ? code : String((code as { code?: string })?.code ?? "");
}

export async function leaveHousehold(db: SupabaseClient, householdId: string): Promise<void> {
  check(await db.rpc("leave_household", { p_household: householdId, p_keep: true }));
}

// ---------------------------------------------------------------------------------------------
// Liste de courses

export interface ShoppingItem {
  id: string;
  list_id: string;
  owner_id: string;
  name: string;
  quantity: number | null;
  unit: string | null;
  aisle: Aisle;
  is_checked: boolean;
  in_pantry: boolean;
  note: string | null;
  position: number;
}

export interface ShoppingList {
  id: string;
  name: string;
  household_id: string | null;
}

/** LA liste : celle de la famille d'abord, sinon la plus ancienne ; créée si aucune (EnsureShoppingList). */
export async function mainList(db: SupabaseClient, owner: string, defaultName: string): Promise<ShoppingList> {
  const lists = check(
    await db.from("shopping_lists").select("id,name,household_id").is("deleted_at", null).order("created_at").order("id"),
  ) as ShoppingList[];
  const main = lists.find((l) => l.household_id !== null) ?? lists[0];
  if (main) return main;
  const created = { id: uuid(), name: defaultName, household_id: null };
  check(await db.from("shopping_lists").insert({ ...created, owner_id: owner, updated_at: now() }));
  return created;
}

export async function listItems(db: SupabaseClient, listId: string): Promise<ShoppingItem[]> {
  return all<ShoppingItem>((from, to) =>
    db.from("shopping_items").select("id,list_id,owner_id,name,quantity,unit,aisle,is_checked,in_pantry,note,position")
      .eq("list_id", listId).is("deleted_at", null).order("position").order("name").range(from, to)
  );
}

export async function addManualItem(db: SupabaseClient, owner: string, listId: string, name: string): Promise<ShoppingItem> {
  const clean = name.trim().slice(0, 120);
  const key = normalizeIngredientName(clean);
  const item: ShoppingItem = {
    id: uuid(), list_id: listId, owner_id: owner, name: clean, quantity: null, unit: null, aisle: classifyAisle(key),
    is_checked: false, in_pantry: false, note: null, position: Date.now(),
  };
  check(await db.from("shopping_items").insert({ ...item, normalized_key: key, is_manual: true, updated_at: now() }));
  return item;
}

export async function setChecked(db: SupabaseClient, id: string, checked: boolean) {
  check(await db.from("shopping_items").update({ is_checked: checked, updated_at: now() }).eq("id", id));
}

export async function removeItems(db: SupabaseClient, ids: string[]) {
  if (ids.length === 0) return;
  const stamp = now();
  check(await db.from("shopping_items").update({ deleted_at: stamp, updated_at: stamp }).in("id", ids));
}

// ---------------------------------------------------------------------------------------------
// Planning

export interface PlanEntry {
  id: string;
  day: string;
  recipe_id: string;
  recipe_title: string;
  servings: number;
  position: number;
  household_id: string | null;
}

export async function familyId(db: SupabaseClient): Promise<string | null> {
  const id = check(await db.rpc("my_family_id")) as string | null;
  return id ?? null;
}

/** Semaine du planning : celui de la famille si l'utilisateur en a une, sinon le sien. */
export async function weekEntries(db: SupabaseClient, monday: string, sunday: string, family: string | null) {
  let query = db.from("meal_plan_entries").select("id,day,recipe_id,recipe_title,servings,position,household_id")
    .gte("day", monday).lte("day", sunday).is("deleted_at", null);
  query = family ? query.eq("household_id", family) : query.is("household_id", null);
  return check(await query.order("day").order("position")) as PlanEntry[];
}

export async function addPlanEntry(
  db: SupabaseClient, owner: string, family: string | null, day: string, recipe: { id: string; title: string },
  servings: number,
) {
  check(await db.from("meal_plan_entries").insert({
    id: uuid(), owner_id: owner, household_id: family, day, recipe_id: recipe.id,
    recipe_title: recipe.title.trim().slice(0, 200), servings: Math.min(100, Math.max(1, servings)),
    position: Date.now(), updated_at: now(),
  }));
}

export async function removePlanEntry(db: SupabaseClient, id: string) {
  const stamp = now();
  check(await db.from("meal_plan_entries").update({ deleted_at: stamp, updated_at: stamp }).eq("id", id));
}

// ---------------------------------------------------------------------------------------------
// Préférences

export interface Preferences {
  id: string | null;
  unit_system: UnitSystem;
  language: "fr" | "en";
  default_servings: number;
}

export async function getPreferences(db: SupabaseClient): Promise<Preferences> {
  const row = check(
    await db.from("user_preferences").select("id,unit_system,language,default_servings").is("deleted_at", null).maybeSingle(),
  ) as Preferences | null;
  return row ?? { id: null, unit_system: "METRIC", language: "fr", default_servings: 4 };
}

export async function savePreferences(db: SupabaseClient, owner: string, p: Preferences): Promise<Preferences> {
  const values = { unit_system: p.unit_system, language: p.language, default_servings: p.default_servings, updated_at: now() };
  if (p.id) {
    check(await db.from("user_preferences").update(values).eq("id", p.id));
    return p;
  }
  const id = uuid();
  check(await db.from("user_preferences").insert({ id, owner_id: owner, ...values }));
  return { ...p, id };
}

// ---------------------------------------------------------------------------------------------
// Export (droit d'accès et de portabilité) : ce que l'utilisateur a écrit (pas les articles des autres).

export async function exportAll(db: SupabaseClient, me: string): Promise<Record<string, unknown>> {
  const table = (name: string) =>
    all<Record<string, unknown>>((from, to) => db.from(name).select("*").eq("owner_id", me).is("deleted_at", null).order("id").range(from, to));
  const [recipes, ingredients, steps, collections, collection_recipes, shopping_lists, shopping_items, meal_plan_entries, user_preferences] =
    await Promise.all([
      table("recipes"), table("ingredients"), table("steps"), table("collections"), table("collection_recipes"),
      table("shopping_lists"), table("shopping_items"), table("meal_plan_entries"), table("user_preferences"),
    ]);
  const strip = (rows: Record<string, unknown>[]) => rows.map(({ search_document: _, synced_at: __, ...r }) => r);
  return {
    exported_at: now(),
    recipes: strip(recipes), ingredients: strip(ingredients), steps: strip(steps), collections: strip(collections),
    collection_recipes: strip(collection_recipes), shopping_lists: strip(shopping_lists),
    shopping_items: strip(shopping_items), meal_plan_entries: strip(meal_plan_entries),
    user_preferences: strip(user_preferences),
  };
}
