// « Mon frigo », repris de l'application : liste des aliments (FridgeViewModel.withAdded), frigo
// comme placard (Pantry : ce qui y est ne part pas dans les courses, les achats y entrent),
// suggestions de saisie et recettes « presque tout est là ». Tests : fridge_test.ts (cas Kotlin).
import { lowerNoAccents, normalizeIngredientName } from "./ingredients.ts";
import { type FridgeMatch, isInFridge } from "./planning.ts";
import type { Selection } from "./shopping.ts";

/** Ajoute `added` en minuscules, sans entrée vide ni doublon (accents et casse ignorés). */
export function withAdded(current: string[], added: string[]): string[] {
  const seen = new Set<string>();
  return [...current, ...added.map((a) => a.trim().toLowerCase()).filter((a) => a !== "")].filter((entry) => {
    const key = lowerNoAccents(entry);
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
}

/** Clés d'ingrédients des sélections déjà dans le frigo : à passer comme `pantryStaples` à la fusion. */
export function inFridge(selections: Selection[], fridge: string[]): Set<string> {
  if (fridge.length === 0) return new Set();
  return new Set(
    selections.flatMap((s) => s.ingredients)
      .map((i) => (i.normalized_name?.trim() ? i.normalized_name : normalizeIngredientName(i.name)))
      .filter((key) => key.trim() !== "" && isInFridge(key, fridge)),
  );
}

/** Frigo après rangement des courses : achats ajoutés à la fin, sans doublon. */
export function withBought(fridge: string[], bought: string[]): string[] {
  const known = new Set(fridge.map(normalizeIngredientName));
  const added = bought.map((b) => b.trim()).filter((b) => {
    if (!b) return false;
    const key = normalizeIngredientName(b);
    if (known.has(key)) return false;
    known.add(key);
    return true;
  });
  return [...fridge, ...added];
}

/** Presque tout est là : au plus 2 manquants et au moins 60 % des ingrédients. */
export function goodMatch(m: FridgeMatch): boolean {
  const total = m.matchedCount + m.missingCount;
  return m.missingCount <= 2 && total > 0 && m.matchedCount * 10 >= total * 6;
}

/** Ingrédients de la bibliothèque qui contiennent la saisie (début du mot d'abord, puis les plus fréquents). */
export function fridgeSuggestions(ingredientNames: string[], typed: string, fridge: string[], max = 6): string[] {
  const needle = lowerNoAccents(typed.trim());
  if (needle.length < 2) return [];
  const have = new Set(fridge.map(lowerNoAccents));
  const counts = new Map<string, number>();
  for (const raw of ingredientNames) {
    const name = raw.trim().toLowerCase();
    const key = lowerNoAccents(name);
    if (name.length < 2 || name.length > 40 || !key.includes(needle) || have.has(key)) continue;
    counts.set(name, (counts.get(name) ?? 0) + 1);
  }
  return [...counts.entries()]
    .sort((a, b) =>
      Number(!lowerNoAccents(a[0]).startsWith(needle)) - Number(!lowerNoAccents(b[0]).startsWith(needle)) ||
      b[1] - a[1] || a[0].length - b[0].length
    )
    .slice(0, max)
    .map(([name]) => name);
}
