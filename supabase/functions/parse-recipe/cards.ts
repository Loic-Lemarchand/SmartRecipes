// functions/parse-recipe/cards.ts
// Fiches recette des extensions WordPress courantes (2026-12-21) : une page peut en afficher
// plusieurs (deux sauces et un plat) et n'en décrire qu'une seule, la première, en JSON-LD.

import { parseHTML } from "linkedom";
import type { JsonLdNode } from "./jsonld.ts";
import { cleanLines, cleanText } from "./html.ts";
import { sameTitle } from "./several.ts";

interface CardFormat {
  card: string;
  name: string;
  ingredient: string;
  step: string;
  servings: string;
  notes: string;
}

const FORMATS: readonly CardFormat[] = [
  { // WP Recipe Maker
    card: ".wprm-recipe-container",
    name: ".wprm-recipe-name",
    ingredient: ".wprm-recipe-ingredient",
    step: ".wprm-recipe-instruction",
    servings: ".wprm-recipe-servings",
    notes: ".wprm-recipe-notes",
  },
  { // Tasty Recipes
    card: ".tasty-recipes",
    name: ".tasty-recipes-title",
    ingredient: ".tasty-recipes-ingredients li",
    step: ".tasty-recipes-instructions li",
    servings: ".tasty-recipes-yield",
    notes: ".tasty-recipes-notes",
  },
  { // Create (Mediavine)
    card: ".mv-create-card",
    name: ".mv-create-title",
    ingredient: ".mv-create-ingredients li",
    step: ".mv-create-instructions li",
    servings: ".mv-create-yield",
    notes: ".mv-create-notes",
  },
];

/** Texte d'un élément, sans la case à cocher que ces fiches mettent devant chaque ligne. */
const textOf = (el: Element | null): string =>
  (el?.textContent ?? "").replace(/[▢☐□]/g, " ").replace(/\s+/g, " ").trim();

const parse = (html: string): Document => parseHTML(html).document as unknown as Document;

/** Fiches complètes de la page, dans l'ordre, sans doublon de titre. */
export function findCardRecipes(html: string): JsonLdNode[] {
  const doc = parse(html);
  const out: JsonLdNode[] = [];
  for (const format of FORMATS) {
    for (const card of doc.querySelectorAll(format.card)) {
      const lines = (selector: string) => [...card.querySelectorAll(selector)].map(textOf).filter(Boolean);
      const name = textOf(card.querySelector(format.name));
      const recipeIngredient = lines(format.ingredient);
      const recipeInstructions = lines(format.step);
      if (!name || recipeIngredient.length === 0 || recipeInstructions.length === 0) continue;
      if (out.some((r) => sameTitle(r.name, name))) continue;
      out.push({
        name,
        recipeIngredient,
        recipeInstructions,
        recipeYield: textOf(card.querySelector(format.servings)) || undefined,
        image: imageOf(card),
        notes: cleanLines(card.querySelector(format.notes)?.innerHTML ?? ""),
      });
    }
  }
  return out;
}

/** Photo de la fiche ; l'adresse réelle est souvent dans `data-…src` (chargement différé). */
function imageOf(card: Element): string | undefined {
  const img = card.querySelector("img");
  return ["data-lazy-src", "data-src", "src"].map((a) => img?.getAttribute(a) ?? "").find((u) => /^https?:/.test(u));
}

/** Fiches de la page dans l'ordre ; la version décrite par schema.org, plus complète, est préférée. */
export function withCards(described: JsonLdNode[], cards: JsonLdNode[]): JsonLdNode[] {
  const same = (a: JsonLdNode) => (b: JsonLdNode) => sameTitle(cleanText(String(a.name)), cleanText(String(b.name)));
  return [
    // Les notes ne sont que dans la fiche affichée : schema.org n'a pas de champ pour elles.
    ...cards.map((card) => {
      const full = described.find(same(card));
      return full ? { ...full, notes: full.notes ?? card.notes } : card;
    }),
    ...described.filter((d) => !cards.some(same(d))),
  ];
}

/** Nombre de titres « Ingrédients » seuls : plus d'un laisse penser à plusieurs recettes. */
export function ingredientHeadings(html: string): number {
  return [...parse(html).querySelectorAll("h2, h3, h4, h5")]
    .filter((h) => /^(les )?ingr[ée]dients?\s*:?$/i.test(textOf(h))).length;
}
