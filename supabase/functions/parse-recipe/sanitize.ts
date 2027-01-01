// functions/parse-recipe/sanitize.ts
// Nettoyage tolérant de la réponse de l'IA (design §6.2) : plutôt que de rejeter toute la recette
// au premier champ hors schéma (null au lieu d'un entier, texte trop long, tag inconnu…), chaque
// champ est ramené dans ses bornes ou mis à null. Seule l'absence totale d'objet est un échec.

import { joinNotes, splitNotes } from "./notes.ts";
import { DIET_FLAGS, type ParsedRecipe } from "./schema.ts";

type Obj = Record<string, unknown>;

const isObj = (v: unknown): v is Obj => typeof v === "object" && v !== null && !Array.isArray(v);

export { stripFences } from "../_shared/gemini.ts";

function str(v: unknown, max: number): string | null {
  if (typeof v === "number" && Number.isFinite(v)) v = String(v);
  if (typeof v !== "string") return null;
  const t = v.replace(/\s+/g, " ").trim();
  return t ? t.slice(0, max) : null;
}

function num(v: unknown, min: number, max: number): number | null {
  let n: number;
  if (typeof v === "number") n = v;
  else if (typeof v === "string") {
    const m = v.replace(",", ".").match(/\d+(?:\.\d+)?/);
    if (!m) return null;
    n = Number(m[0]);
  } else return null;
  return Number.isFinite(n) && n >= min && n <= max ? n : null;
}

function int(v: unknown, min: number, max: number): number | null {
  const n = num(v, min, max);
  return n === null ? null : Math.round(n);
}

function ingredient(v: unknown): ParsedRecipe["ingredients"][number] | null {
  if (typeof v === "string") v = { name: v };
  if (!isObj(v)) return null;
  const name = str(v.name ?? v.text ?? v.ingredient ?? v.original_text, 200);
  if (!name) return null;
  const quantity = num(v.quantity ?? v.amount, 0, 100_000);
  const unit = str(v.unit, 20);
  const note = str(v.note ?? v.notes ?? v.comment, 500);
  // L'application n'affiche pas une unité sans quantité (« quelques brins ») : gardée en note.
  const lone = quantity === null && unit !== null;
  return {
    quantity,
    unit: lone ? null : unit,
    name,
    note: lone ? [unit, note].filter(Boolean).join(", ") : note,
    group: str(v.group ?? v.section, 80),
  };
}

function step(v: unknown, index: number): ParsedRecipe["steps"][number] | null {
  if (typeof v === "string") v = { text: v };
  if (!isObj(v)) return null;
  const text = str(v.text ?? v.instruction ?? v.description ?? v.step, 4000);
  if (!text) return null;
  const timer = int(v.timer_seconds, 1, 86_400);
  return timer === null ? { order: index + 1, text } : { order: index + 1, text, timer_seconds: timer };
}

function list<T>(v: unknown, map: (item: unknown, index: number) => T | null, max: number): T[] {
  const arr = Array.isArray(v) ? v : typeof v === "string" ? v.split("\n") : [];
  const out: T[] = [];
  for (const item of arr) {
    const mapped = map(item, out.length);
    if (mapped !== null) out.push(mapped);
    if (out.length >= max) break;
  }
  return out;
}

/** Ramène une réponse quelconque à une `ParsedRecipe` valide ; null s'il n'y a aucun objet. */
export function sanitizeRecipe(raw: unknown): ParsedRecipe | null {
  let o: unknown = Array.isArray(raw) ? raw[0] : raw;
  if (isObj(o) && isObj(o.recipe)) o = o.recipe;
  if (!isObj(o)) return null;

  const difficulty = typeof o.difficulty === "string" ? o.difficulty.toUpperCase() : null;
  const language = typeof o.language === "string" ? o.language.trim().toLowerCase().slice(0, 2) : null;
  let confidence = num(o.confidence, 0, 100) ?? 0.5;
  if (confidence > 1) confidence = confidence / 100;

  // Un conseil rendu malgré tout comme une étape (« Astuce : … ») rejoint les notes.
  const { steps, notes } = splitNotes(list(o.steps ?? o.instructions, step, 100), (s) => s.text);
  const given = (Array.isArray(o.notes) ? o.notes : [o.notes]).filter((n): n is string => typeof n === "string");

  const tags = list(o.tags, (t) => str(t, 40), 30);
  const dietFlags = list(o.diet_flags, (f) => {
    const flag = typeof f === "string" ? f.trim().toUpperCase() : "";
    return (DIET_FLAGS as readonly string[]).includes(flag) ? flag as typeof DIET_FLAGS[number] : null;
  }, DIET_FLAGS.length);

  return {
    title: str(o.title ?? o.name, 200),
    description: str(o.description, 4000),
    notes: joinNotes([...given, ...notes]),
    servings: int(o.servings ?? o.yield, 1, 100),
    prep_time: int(o.prep_time, 0, 10_080),
    cook_time: int(o.cook_time, 0, 10_080),
    total_time: int(o.total_time, 0, 10_080),
    difficulty: difficulty === "EASY" || difficulty === "MEDIUM" || difficulty === "HARD" ? difficulty : null,
    ingredients: list(o.ingredients, ingredient, 150),
    steps: steps.map((s, i) => ({ ...s, order: i + 1 })),
    tags: [...new Set(tags)],
    cuisine: str(o.cuisine, 60),
    diet_flags: [...new Set(dietFlags)],
    image_url: str(o.image_url, 2048),
    source_url: str(o.source_url, 2048),
    source_name: str(o.source_name, 200),
    language: language && /^[a-z]{2}$/.test(language) ? language : null,
    confidence: Math.min(1, Math.max(0, confidence)),
  };
}
