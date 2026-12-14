// Données du planning (W12) : portions d'un repas, « la liste suit le planning » (meal_plan_weeks,
// même ligne et même contribution que l'application : WeekPlanStore + SyncPlanShopping), étapes des
// recettes de la semaine pour le batch cooking.
import type { SupabaseClient } from "@supabase/supabase-js";
import { planWeekId } from "@shared/ids.ts";
import { readUnit } from "@shared/ingredients.ts";
import {
  type BatchRecipe, EMPTY_CONTRIBUTION, planContribution, type PlanContribution, type PlanListItem, planShoppingChanges,
} from "@shared/planning.ts";
import { inFridge } from "@shared/fridge.ts";
import { mergeSelections, type Selection } from "@shared/shopping.ts";
import { classifyAisle, mainList, type PlanEntry } from "./data.ts";
import { recipesIngredients } from "./detail.ts";

const now = () => new Date().toISOString();

function check<T>(result: { data: T; error: unknown }): T {
  if (result.error) throw result.error;
  return result.data;
}

export async function setPlanServings(db: SupabaseClient, id: string, servings: number) {
  check(await db.from("meal_plan_entries").update({ servings: Math.min(100, Math.max(1, servings)), updated_at: now() }).eq("id", id));
}

export interface PlanWeek {
  id: string;
  list_id: string | null;
  contribution: PlanContribution;
}

/** Contribution enregistrée (JSON de l'application : clés absentes quand elles sont vides). */
function readContribution(raw: unknown): PlanContribution {
  const value = (raw && typeof raw === "object" ? raw : {}) as { amounts?: unknown; recipeIds?: unknown };
  const amounts: Record<string, number | null> = {};
  if (value.amounts && typeof value.amounts === "object") {
    for (const [k, v] of Object.entries(value.amounts)) amounts[k] = typeof v === "number" ? v : null;
  }
  const recipeIds = Array.isArray(value.recipeIds) ? value.recipeIds.filter((r): r is string => typeof r === "string") : [];
  return { amounts, recipeIds };
}

/** Ligne « la liste suit le planning » de la semaine (famille ou personnelle), null si aucune. */
export async function planWeek(db: SupabaseClient, monday: string, family: string | null): Promise<PlanWeek | null> {
  let query = db.from("meal_plan_weeks").select("id,list_id,contribution").eq("monday", monday).is("deleted_at", null);
  query = family ? query.eq("household_id", family) : query.is("household_id", null);
  const rows = check(await query.order("updated_at", { ascending: false }).limit(1)) as { id: string; list_id: string | null; contribution: unknown }[];
  const row = rows[0];
  return row ? { id: row.id, list_id: row.list_id, contribution: readContribution(row.contribution) } : null;
}

interface ItemRow {
  id: string;
  name: string;
  normalized_key: string;
  quantity: number | null;
  unit: string | null;
  is_checked: boolean;
  is_manual: boolean;
  source_recipe_ids: string[] | null;
}

/**
 * Applique à LA liste la différence entre ce que le planning de la semaine y avait mis et ses repas
 * actuels, puis enregistre la nouvelle contribution. Renvoie le nom de la liste et la ligne de semaine.
 */
export async function syncPlanShopping(
  db: SupabaseClient,
  me: string,
  family: string | null,
  monday: string,
  entries: PlanEntry[],
  defaultListName: string,
  /** Aliments de Mon frigo (vide si le réglage « Mon frigo dans les courses » est coupé). */
  fridge: string[] = [],
): Promise<{ list: string; week: PlanWeek }> {
  const list = await mainList(db, me, defaultListName);
  const ids = [...new Set(entries.map((e) => e.recipe_id))];
  const [servingsRows, ingredients, week, items] = await Promise.all([
    ids.length
      ? db.from("recipes").select("id,servings").in("id", ids).is("deleted_at", null).then(check) as Promise<{ id: string; servings: number | null }[]>
      : Promise.resolve([]),
    recipesIngredients(db, ids),
    planWeek(db, monday, family),
    db.from("shopping_items").select("id,name,normalized_key,quantity,unit,is_checked,is_manual,source_recipe_ids")
      .eq("list_id", list.id).is("deleted_at", null).then(check) as Promise<ItemRow[]>,
  ]);
  // Repas dont la recette m'est accessible ; une recette prévue deux fois compte deux fois.
  const recipeServings = new Map(servingsRows.map((r) => [r.id, r.servings]));
  const selections: Selection[] = entries.flatMap((e) =>
    recipeServings.has(e.recipe_id)
      ? [{ recipeId: e.recipe_id, recipeServings: recipeServings.get(e.recipe_id) ?? null, ingredients: ingredients.get(e.recipe_id) ?? [], servings: e.servings }]
      : []
  );
  const target = mergeSelections(selections, classifyAisle, [], inFridge(selections, fridge));
  const previous = week && week.list_id === list.id ? week.contribution : EMPTY_CONTRIBUTION;
  const existing: PlanListItem[] = items.map((r) => ({
    id: r.id, name: r.name, normalizedName: r.normalized_key, quantity: r.quantity === null ? null : Number(r.quantity),
    unit: readUnit(r.unit).unit, isChecked: r.is_checked, isManual: r.is_manual, sourceRecipeIds: r.source_recipe_ids ?? [],
  }));
  const changes = planShoppingChanges(existing, previous, target);
  const stamp = now();
  for (const item of changes.save) {
    check(await db.from("shopping_items").update({
      quantity: item.quantity, unit: item.unit, source_recipe_ids: item.sourceRecipeIds, updated_at: stamp,
    }).eq("id", item.id));
  }
  let position = Date.now();
  for (const item of changes.create) {
    check(await db.from("shopping_items").insert({
      id: item.id, list_id: list.id, owner_id: me, name: item.name.slice(0, 120), normalized_key: item.normalizedName,
      quantity: item.quantity, unit: item.unit, aisle: item.aisle, is_checked: false, is_manual: false, in_pantry: false,
      note: item.note?.slice(0, 200) ?? null, source_recipe_ids: item.sourceRecipeIds, position: position++, updated_at: stamp,
    }));
  }
  if (changes.delete.length > 0) {
    check(await db.from("shopping_items").update({ deleted_at: stamp, updated_at: stamp }).in("id", changes.delete));
  }
  const contribution = planContribution(target);
  const saved: PlanWeek = { id: week?.id ?? planWeekId(family, me, monday), list_id: list.id, contribution };
  if (week) {
    check(await db.from("meal_plan_weeks").update({ list_id: list.id, contribution, updated_at: stamp }).eq("id", week.id));
  } else {
    check(await db.from("meal_plan_weeks").upsert({
      id: saved.id, owner_id: me, household_id: family, monday, list_id: list.id, contribution, updated_at: stamp, deleted_at: null,
    }));
  }
  return { list: list.name, week: saved };
}

/** Recettes de la semaine avec leurs étapes (batch cooking), dans l'ordre du planning. */
export async function batchRecipes(db: SupabaseClient, entries: PlanEntry[]): Promise<BatchRecipe[]> {
  const ids = [...new Set(entries.map((e) => e.recipe_id))];
  if (ids.length === 0) return [];
  const rows = check(
    await db.from("steps").select("recipe_id,position,text,timer_seconds").in("recipe_id", ids).is("deleted_at", null).order("position"),
  ) as { recipe_id: string; position: number; text: string; timer_seconds: number | null }[];
  return ids.flatMap((id) => {
    const steps = rows.filter((r) => r.recipe_id === id);
    const title = entries.find((e) => e.recipe_id === id)?.recipe_title ?? "";
    return steps.length ? [{ id, title, steps }] : [];
  });
}
