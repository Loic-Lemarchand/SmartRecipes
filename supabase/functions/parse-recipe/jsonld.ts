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
    const parsed = parseLoose(raw);
    if (parsed !== undefined) collect(parsed, candidates);
  });

  return candidates;
}

/**
 * JSON d'une page, avec les défauts que les moteurs de recherche tolèrent : retours à la ligne et
 * tabulations dans les textes, virgule finale, bloc entouré d'un commentaire. Illisible : undefined.
 */
function parseLoose(raw: string): unknown {
  for (const repair of [(s: string) => s, repaired]) {
    try {
      return JSON.parse(repair(raw));
    } catch { /* essai suivant, puis bloc ignoré */ }
  }
  return undefined;
}

function repaired(raw: string): string {
  const body = raw.replace(/^\s*(?:<!--|(?:\/\/|\/\*)?\s*<!\[CDATA\[(?:\s*\*\/)?)/, "")
    .replace(/(?:-->|(?:\/\/|\/\*)?\s*\]\]>(?:\s*\*\/)?)\s*$/, "");
  // Textes d'un côté (caractères de contrôle échappés), virgules en trop de l'autre.
  return body.replace(/"(?:[^"\\]|\\[\s\S])*"|,(?=\s*[}\]])/g, (part) =>
    // deno-lint-ignore no-control-regex
    part === "," ? "" : part.replace(/\r?\n/g, "\\n").replace(/[\u0000-\u001f]/g, " "));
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
