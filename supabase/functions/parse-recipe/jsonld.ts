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

/** Premier Recipe complet de la page, ou null. */
export function findJsonLdRecipe(html: string): JsonLdNode | null {
  return completeRecipes(jsonLdNodes(html))[0] ?? null;
}

/** Tous les Recipe complets, sans doublon de titre (une page peut répéter le même bloc). */
export function completeRecipes(nodes: JsonLdNode[]): JsonLdNode[] {
  const seen = new Set<string>();
  return nodes.filter((n) => {
    if (!typeContainsRecipe(n) || !isComplete(n)) return false;
    const name = String(n.name).trim().toLowerCase();
    return !seen.has(name) && !!seen.add(name);
  });
}

/** Tous les nœuds JSON-LD de la page (@graph, listes et contenus imbriqués compris). */
export function jsonLdNodes(html: string): JsonLdNode[] {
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

  return candidates;
}

const NESTED = ["@graph", "mainEntity", "hasPart", "itemListElement", "item"];

function collect(value: unknown, out: JsonLdNode[]): void {
  if (Array.isArray(value)) {
    value.forEach((v) => collect(v, out));
    return;
  }
  if (value && typeof value === "object") {
    const node = value as JsonLdNode;
    out.push(node);
    if (typeContainsRecipe(node)) return;
    for (const key of NESTED) if (node[key]) collect(node[key], out);
  }
}
