// functions/parse-recipe/jsonld.ts
// Extraction schema.org/Recipe depuis les blocs JSON-LD (design §6.2).

import { parseHTML } from "linkedom";

// deno-lint-ignore no-explicit-any
export type JsonLdNode = Record<string, any>;

function typeContainsRecipe(node: JsonLdNode): boolean {
  const t = node["@type"];
  if (typeof t === "string") return t.toLowerCase().includes("recipe");
  if (Array.isArray(t)) return t.some((x) => typeof x === "string" && x.toLowerCase().includes("recipe"));
  return false;
}

function isComplete(node: JsonLdNode): boolean {
  const ingredients = node.recipeIngredient;
  const instructions = node.recipeInstructions;
  return !!node.name &&
    Array.isArray(ingredients) && ingredients.length > 0 &&
    !!instructions && (!Array.isArray(instructions) || instructions.length > 0);
}

/** Parcourt les nœuds JSON-LD (y compris @graph et tableaux) et renvoie le premier Recipe complet. */
export function findJsonLdRecipe(html: string): JsonLdNode | null {
  const { document } = parseHTML(html);
  const doc = document as unknown as Document;
  const scripts = doc.querySelectorAll('script[type="application/ld+json"]');

  const candidates: JsonLdNode[] = [];
  scripts.forEach((s) => {
    const raw = s.textContent;
    if (!raw) return;
    let parsed: unknown;
    try {
      parsed = JSON.parse(raw);
    } catch {
      return; // bloc invalide ignoré
    }
    collect(parsed, candidates);
  });

  return candidates.find((n) => typeContainsRecipe(n) && isComplete(n)) ?? null;
}

function collect(value: unknown, out: JsonLdNode[]): void {
  if (Array.isArray(value)) {
    value.forEach((v) => collect(v, out));
    return;
  }
  if (value && typeof value === "object") {
    const node = value as JsonLdNode;
    out.push(node);
    if (node["@graph"]) collect(node["@graph"], out);
  }
}
