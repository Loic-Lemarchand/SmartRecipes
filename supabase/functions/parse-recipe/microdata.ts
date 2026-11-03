// functions/parse-recipe/microdata.ts
// Extraction schema.org/Recipe depuis les microdata (design §6.2).

import { parseHTML } from "linkedom";
import type { JsonLdNode } from "./jsonld.ts";

/** Lit un élément [itemtype$="schema.org/Recipe"] et renvoie ses propriétés, ou null si absent/incomplet. */
export function findMicrodataRecipe(html: string): JsonLdNode | null {
  const { document } = parseHTML(html);
  const doc = document as unknown as Document;
  const root = doc.querySelector('[itemtype$="schema.org/Recipe"]');
  if (!root) return null;

  const props: JsonLdNode = {};
  const multi: Record<string, string[]> = {};
  root.querySelectorAll("[itemprop]").forEach((el) => {
    const name = el.getAttribute("itemprop");
    if (!name) return;
    const value = el.getAttribute("content") ?? el.getAttribute("datetime") ??
      el.getAttribute("src") ?? el.getAttribute("href") ?? el.textContent?.trim() ?? "";
    if (name === "recipeIngredient" || name === "ingredients" || name === "recipeInstructions") {
      (multi[name] ??= []).push(value);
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
