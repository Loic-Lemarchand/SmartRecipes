// Ajout de recettes à la liste de courses, repris de l'application (RecipeShopping,
// ShoppingListMerger, AddRecipesToShoppingList.plan du module shared) : mêmes regroupements
// (nom normalisé + grandeur), même mise à l'échelle des portions, même fusion avec les articles déjà
// dans la liste. Tests : shopping_test.ts (cas de ShoppingListMergerTest et RecipeShoppingTest).
import { type Aisle, normalizeIngredientName, UNITS, type UnitCode } from "./ingredients.ts";

export interface ShoppingIngredient {
  id: string;
  name: string;
  normalized_name?: string | null;
  quantity: number | null;
  unit: UnitCode | null;
  note: string | null;
}

export interface Selection {
  recipeId: string;
  /** Portions de la recette (null : inconnues). */
  recipeServings: number | null;
  ingredients: ShoppingIngredient[];
  /** Portions demandées. */
  servings: number;
}

/** Article déjà dans la liste, tel que la fusion le lit. */
export interface ExistingItem {
  id: string;
  name: string;
  normalizedName: string;
  quantity: number | null;
  unit: UnitCode | null;
  isChecked: boolean;
  isManual: boolean;
  sourceRecipeIds: string[];
}

export interface MergedItem {
  name: string;
  normalizedName: string;
  dimKey: string;
  quantity: number | null;
  unit: UnitCode | null;
  aisle: Aisle;
  note: string | null;
  sourceRecipeIds: string[];
}

/** Ligne à écrire : un article existant complété (`id` connu) ou un nouvel article. */
export interface PlannedItem extends MergedItem {
  /** Identifiant de l'article existant complété ; null : nouvel article. */
  existingId: string | null;
}

/**
 * « Ajouter aux courses » depuis la fiche : les ingrédients cochés sont déjà à la maison, seuls les
 * autres partent, pour le nombre de personnes affiché. Null s'il ne reste rien.
 */
export function recipeSelection(
  recipe: { id: string; servings: number | null; ingredients: ShoppingIngredient[] },
  have: Set<string>,
  servings: number,
): Selection | null {
  const wanted = recipe.ingredients.filter((i) => !have.has(i.id) && i.name.trim() !== "");
  if (wanted.length === 0) return null;
  const people = servings > 0 ? servings : recipe.servings ?? 1;
  return { recipeId: recipe.id, recipeServings: recipe.servings, ingredients: wanted, servings: people };
}

/** Clé de grandeur : masse et volume se cumulent, les comptes par unité. */
export function dimensionKey(unit: UnitCode | null, quantity: number | null): string {
  if (quantity === null || unit === null) return "NONE";
  const dimension = UNITS[unit][0];
  if (dimension === "MASS") return "MASS";
  if (dimension === "VOLUME") return "VOLUME";
  return `COUNT:${unit}`;
}

export function display(dimKey: string, totalBase: number, fallback: UnitCode | null): [number | null, UnitCode | null] {
  if (dimKey === "MASS") return totalBase >= 1000 ? [totalBase / UNITS.KG[1], "KG"] : [totalBase, "G"];
  if (dimKey === "VOLUME") return totalBase >= 1000 ? [totalBase / UNITS.L[1], "L"] : [totalBase, "ML"];
  return [totalBase, fallback];
}

interface Accumulator {
  totalBase: number | null;
  nameCounts: Map<string, number>;
  notes: Set<string>;
  recipeIds: Set<string>;
  unit: UnitCode | null;
}

/** Fusionne les ingrédients des sélections en articles (design §11.6), puis avec la liste existante. */
export function mergeSelections(
  selections: Selection[],
  classify: (normalizedKey: string) => Aisle,
  existing: ExistingItem[] = [],
  pantryStaples: Set<string> = new Set(),
): MergedItem[] {
  const groups = new Map<string, { key: string; dimKey: string; acc: Accumulator }>();
  for (const s of selections) {
    const factor = s.recipeServings === null || s.recipeServings <= 0 ? 1 : s.servings / s.recipeServings;
    for (const ing of s.ingredients) {
      const key = ing.normalized_name?.trim() ? ing.normalized_name : normalizeIngredientName(ing.name);
      if (!key.trim() || pantryStaples.has(key)) continue;
      const scaled = ing.quantity === null ? null : ing.quantity * factor;
      const dimKey = dimensionKey(ing.unit, scaled);
      const base = scaled === null || ing.unit === null ? null : scaled * UNITS[ing.unit][1];
      const id = `${key}\u0000${dimKey}`;
      let group = groups.get(id);
      if (!group) {
        group = { key, dimKey, acc: { totalBase: null, nameCounts: new Map(), notes: new Set(), recipeIds: new Set(), unit: ing.unit } };
        groups.set(id, group);
      }
      const acc = group.acc;
      if (base !== null) {
        acc.totalBase = (acc.totalBase ?? 0) + base;
        if (acc.unit === null) acc.unit = ing.unit;
      }
      const shown = ing.name.trim();
      if (shown) acc.nameCounts.set(shown, (acc.nameCounts.get(shown) ?? 0) + 1);
      if (ing.note?.trim()) acc.notes.add(ing.note.trim());
      acc.recipeIds.add(s.recipeId);
    }
  }
  const merged: MergedItem[] = [...groups.values()].map(({ key, dimKey, acc }) => {
    let name = key;
    let best = 0;
    for (const [n, count] of acc.nameCounts) if (count > best) [name, best] = [n, count];
    let quantity: number | null = null;
    let unit: UnitCode | null = null;
    if (acc.totalBase !== null && dimKey !== "NONE") [quantity, unit] = display(dimKey, acc.totalBase, acc.unit);
    return {
      name, normalizedName: key, dimKey, quantity, unit, aisle: classify(key),
      note: acc.notes.size > 0 ? [...acc.notes].join(" ; ") : null, sourceRecipeIds: [...acc.recipeIds],
    };
  });
  if (existing.length === 0) return merged;
  // Étape 6 : un article existant, non coché et non saisi à la main, de même nom et même grandeur
  // reçoit le total ; un article coché reste tel quel (nouvelle ligne pour le complément).
  return merged.map((item) => {
    const target = findTarget(existing, item);
    if (!target || item.quantity === null || target.quantity === null || target.unit === null) return item;
    const added = item.quantity * (item.unit ? UNITS[item.unit][1] : 1) + target.quantity * UNITS[target.unit][1];
    const [quantity, unit] = display(item.dimKey, added, item.unit);
    return { ...item, quantity, unit };
  });
}

function findTarget(existing: ExistingItem[], item: { normalizedName: string; dimKey: string }) {
  return existing.find((e) =>
    !e.isManual && !e.isChecked && e.normalizedName === item.normalizedName &&
    dimensionKey(e.unit, e.quantity) === item.dimKey
  );
}

/** Associe chaque article calculé à la ligne existante qu'il complète, ou à une nouvelle ligne. */
export function planItems(existing: ExistingItem[], merged: MergedItem[]): PlannedItem[] {
  return merged.map((item) => {
    const target = findTarget(existing, item);
    if (!target) return { ...item, existingId: null };
    return {
      ...item,
      quantity: item.quantity ?? target.quantity,
      unit: item.unit ?? target.unit,
      sourceRecipeIds: [...new Set([...target.sourceRecipeIds, ...item.sourceRecipeIds])],
      existingId: target.id,
    };
  });
}
