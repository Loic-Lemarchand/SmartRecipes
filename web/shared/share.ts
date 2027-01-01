// Recette en texte simple (PlainTextShare de l'application) et règles de « Mes notes »
// (PersonalNotes). Tests : share_test.ts, mêmes cas que PlainTextShareTest.
import { ingredientLine, type Lang, readIngredient, type UnitSystem } from "./ingredients.ts";
import { stepWithQuantities } from "./stepQuantities.ts";

export interface RecipeLabels {
  servings: (n: number) => string;
  ingredients: string;
  steps: string;
  notes: string;
  source: (s: string) => string;
}

export interface TextRecipe {
  title: string;
  servings: number | null;
  source_url: string | null;
  source_name: string | null;
  ingredients: { position: number; group_name: string | null; quantity: number | null; unit: string | null; name: string; note: string | null }[];
  steps: { position: number; text: string }[];
  /** Conseils, astuces, variantes, conservation : hors des étapes. */
  notes: string | null;
}

/** Titre, portions, ingrédients (à l'échelle de `servings`) par groupe, étapes numérotées, notes de la recette, source. */
export function recipeText(
  recipe: TextRecipe,
  servings: number | null,
  labels: RecipeLabels,
  lang: Lang = "fr",
  system: UnitSystem = "METRIC",
): string {
  const wanted = servings !== null && servings > 0 ? servings : recipe.servings;
  const quantities = { lang, system, recipeServings: recipe.servings, requestedServings: wanted };
  const lines = [recipe.title.trim()];
  if (wanted !== null && wanted > 0) lines.push(labels.servings(wanted));
  if (recipe.ingredients.length > 0) {
    lines.push("", labels.ingredients);
    let group: string | null = null;
    for (const ing of [...recipe.ingredients].sort((a, b) => a.position - b.position)) {
      const current = ing.group_name?.trim() || null;
      if (current !== null && current !== group) lines.push(current);
      group = current;
      lines.push("- " + ingredientLine(readIngredient(ing), quantities));
    }
  }
  const steps = [...recipe.steps].sort((a, b) => a.position - b.position)
    .map((s) => stepWithQuantities(s.text.trim(), recipe.ingredients, quantities)).filter((s) => s !== "");
  if (steps.length > 0) {
    lines.push("", labels.steps);
    steps.forEach((text, i) => lines.push(`${i + 1}. ${text}`));
  }
  const notes = recipe.notes?.trim();
  if (notes) lines.push("", labels.notes, notes);
  const source = recipe.source_url?.trim() || recipe.source_name?.trim();
  if (source) lines.push("", labels.source(source));
  return lines.join("\n");
}

/** Limite de la base (`personal_notes`, 10 000 caractères). */
export const NOTES_MAX = 10_000;

/** Toucher l'étoile déjà choisie retire la note ; hors 1..5 : aucune note. */
export function nextRating(current: number | null, touched: number): number | null {
  if (touched < 1 || touched > 5) return null;
  return touched === current ? null : touched;
}

/** Texte vide → pas de note ; coupé à la limite. */
export function cleanNotes(text: string): string | null {
  const clean = text.trim().slice(0, NOTES_MAX);
  return clean === "" ? null : clean;
}
