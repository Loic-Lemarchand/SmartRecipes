// functions/parse-recipe/microdata.ts
// Extraction schema.org/Recipe depuis les microdata (design §6.2).

import { parseHTML } from "linkedom";
import type { JsonLdNode } from "./jsonld.ts";

/** Premier élément [itemtype$="schema.org/Recipe"] complet de la page, ou null. */
export function findMicrodataRecipe(html: string): JsonLdNode | null {
  return findMicrodataRecipes(html)[0] ?? null;
}

/** Toutes les recettes complètes décrites en microdata. */
export function findMicrodataRecipes(html: string): JsonLdNode[] {
  const { document } = parseHTML(html);
  const doc = document as unknown as Document;
  return [...doc.querySelectorAll('[itemtype$="schema.org/Recipe"]')]
    .map(readRecipe)
    .filter((n): n is JsonLdNode => n !== null);
}

function readRecipe(root: Element): JsonLdNode | null {
  const props: JsonLdNode = {};
  const multi: Record<string, string[]> = {};
  root.querySelectorAll("[itemprop]").forEach((el) => {
    const name = el.getAttribute("itemprop");
    // Champ d'un objet imbriqué (nom de l'auteur, note moyenne) : pas un champ de la recette.
    if (!name || el.parentElement?.closest("[itemscope]") !== root) return;
    const value = el.getAttribute("content") ?? el.getAttribute("datetime") ??
      el.getAttribute("src") ?? el.getAttribute("href") ?? el.textContent?.trim() ?? "";
    if (name === "recipeIngredient" || name === "ingredients" || name === "recipeInstructions") {
      const items = name === "recipeInstructions" ? [...el.querySelectorAll("li")].map((li) => li.textContent?.trim() ?? "") : [];
      (multi[name] ??= []).push(...(items.length > 0 ? items : [value]));
    } else if (!(name in props)) {
      props[name] = value;
    }
  });

  if (multi.recipeIngredient) props.recipeIngredient = multi.recipeIngredient;
  if (multi.ingredients && !props.recipeIngredient) props.recipeIngredient = multi.ingredients;
  if (multi.recipeInstructions) props.recipeInstructions = multi.recipeInstructions;

  const ingredients = props.recipeIngredient;
  const instructions = props.recipeInstructions;
  const complete = !!props.name &&
    Array.isArray(ingredients) && ingredients.length > 0 &&
    Array.isArray(instructions) && instructions.length > 0;
  return complete ? props : null;
}
