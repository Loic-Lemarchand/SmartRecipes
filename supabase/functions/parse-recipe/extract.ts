// functions/parse-recipe/extract.ts
// Mappage déterministe d'un nœud schema.org/Recipe vers ParsedRecipe (design §6.2), sans IA.

import type { JsonLdNode } from "./jsonld.ts";
import type { OpenGraph } from "./opengraph.ts";
import { cleanLines, cleanText, quantityFirst } from "./html.ts";
import { isNotesTitle, joinNotes, splitNotes } from "./notes.ts";
import { DIET_FLAGS, type ParsedRecipe } from "./schema.ts";

/** Durée ISO 8601 (PT1H30M) → minutes, ou null. */
export function isoDurationToMinutes(value: unknown): number | null {
  if (typeof value !== "string") return null;
  const m = value.match(/^P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?/);
  if (!m) return null;
  const days = Number(m[1] ?? 0);
  const hours = Number(m[2] ?? 0);
  const mins = Number(m[3] ?? 0);
  const total = days * 1440 + hours * 60 + mins;
  return total > 0 ? Math.min(total, 10080) : null;
}

function firstInt(value: unknown): number | null {
  if (typeof value === "number") return Math.trunc(value);
  if (typeof value === "string") {
    const m = value.match(/\d+/);
    return m ? Number(m[0]) : null;
  }
  if (Array.isArray(value)) return firstInt(value[0]);
  return null;
}

function toText(value: unknown): string | null {
  if (typeof value === "string") return cleanText(value);
  if (value && typeof value === "object" && "name" in value) return cleanText(String((value as JsonLdNode).name));
  return null;
}

function imageUrl(value: unknown): string | null {
  if (typeof value === "string") return value;
  if (Array.isArray(value)) return imageUrl(value[0]);
  if (value && typeof value === "object") {
    const url = (value as JsonLdNode).url;
    if (typeof url === "string") return url;
  }
  return null;
}

/**
 * Aplati recipeInstructions (HowToStep/HowToSection) en étapes ordonnées. Les conseils qui s'y trouvent
 * (HowToTip, section « Astuces », « Conseil : … ») sont rendus à part.
 */
function instructionsToSteps(value: unknown): { steps: { order: number; text: string }[]; notes: string[] } {
  const steps: string[] = [];
  const tips: string[] = [];
  const visit = (node: unknown, sectionName?: string) => {
    if (typeof node === "string") {
      steps.push(sectionName ? `${sectionName} : ${node}` : node);
      return;
    }
    if (Array.isArray(node)) {
      node.forEach((n) => visit(n));
      return;
    }
    if (node && typeof node === "object") {
      const n = node as JsonLdNode;
      const type = String(n["@type"] ?? "");
      if (type.includes("HowToTip")) {
        tips.push(String(n.text ?? n.name ?? ""));
      } else if (type.includes("HowToSection")) {
        const name = typeof n.name === "string" ? n.name : undefined;
        const items = n.itemListElement ?? n.steps ?? [];
        if (name && isNotesTitle(cleanText(name))) {
          const inner = instructionsToSteps(items);
          tips.push(...inner.steps.map((s) => s.text), ...inner.notes);
          return;
        }
        let first = true;
        const arr = Array.isArray(items) ? items : [items];
        arr.forEach((it) => { visit(it, first ? name : undefined); first = false; });
      } else {
        const text = typeof n.text === "string" ? n.text : (typeof n.name === "string" ? n.name : "");
        if (text) steps.push(sectionName ? `${sectionName} : ${text}` : text);
      }
    }
  };
  // Toute la préparation dans un seul texte : une étape par ligne ou paragraphe.
  if (typeof value === "string") steps.push(...cleanLines(value));
  else visit(value);
  const split = splitNotes(steps.map(cleanText).filter(Boolean), (text) => text);
  return {
    steps: split.steps.map((text, i) => ({ order: i + 1, text })),
    notes: [...split.notes, ...tips.map(cleanText)],
  };
}

type DietFlag = (typeof DIET_FLAGS)[number];

const DIET_MAP: Record<string, DietFlag> = {
  VegetarianDiet: "VEGETARIAN",
  VeganDiet: "VEGAN",
  GlutenFreeDiet: "GLUTEN_FREE",
  LowLactoseDiet: "LACTOSE_FREE",
};

function dietFlags(value: unknown): DietFlag[] {
  const arr = Array.isArray(value) ? value : (value ? [value] : []);
  const out = new Set<DietFlag>();
  for (const v of arr) {
    const key = String(v).split("/").pop() ?? "";
    if (DIET_MAP[key]) out.add(DIET_MAP[key]);
  }
  return [...out];
}

function toArray(value: unknown): string[] {
  if (Array.isArray(value)) return value.map((v) => cleanText(String(v)));
  if (typeof value === "string") return cleanText(value).split(",").map((s) => s.trim()).filter(Boolean);
  return [];
}

/** Construit un ParsedRecipe déterministe. confidence = 0.95 ; replis Open Graph. */
export function mapDeterministic(
  node: JsonLdNode,
  og: OpenGraph,
  finalUrl: string,
  htmlLang: string | null,
): ParsedRecipe {
  const ingredients = (Array.isArray(node.recipeIngredient) ? node.recipeIngredient : [])
    .map((raw: unknown) => ({
      quantity: null,
      unit: null,
      name: quantityFirst(cleanText(String(raw))),
      note: null,
      group: null,
    }))
    .filter((i) => i.name.length > 0)
    .slice(0, 150);

  const { steps, notes } = instructionsToSteps(node.recipeInstructions);

  const image = imageUrl(node.image) ?? og.image;
  const host = (() => {
    try {
      return new URL(finalUrl).hostname.replace(/^www\./, "");
    } catch {
      return null;
    }
  })();

  const lang = (typeof node.inLanguage === "string" ? node.inLanguage : htmlLang)?.slice(0, 2)?.toLowerCase() ?? null;

  return {
    title: toText(node.name),
    description: typeof node.description === "string" ? cleanText(node.description).slice(0, 4000) : null,
    // `node.notes` : lues dans la page (notes.ts), schema.org n'a pas de champ pour elles.
    notes: joinNotes([...notes, ...(Array.isArray(node.notes) ? node.notes.map(String) : [])]),
    servings: firstInt(node.recipeYield),
    prep_time: isoDurationToMinutes(node.prepTime),
    cook_time: isoDurationToMinutes(node.cookTime),
    total_time: isoDurationToMinutes(node.totalTime),
    difficulty: null,
    ingredients,
    steps: steps.slice(0, 100),
    tags: [...toArray(node.keywords), ...toArray(node.recipeCategory)].slice(0, 30),
    cuisine: toText(node.recipeCuisine),
    diet_flags: dietFlags(node.suitableForDiet),
    image_url: image && /^https?:/.test(image) ? image : null,
    source_url: finalUrl,
    source_name: toText(node.author) ?? og.siteName ?? host,
    language: lang && /^[a-z]{2}$/.test(lang) ? lang : null,
    confidence: 0.95,
  };
}
