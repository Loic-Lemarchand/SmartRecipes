// Bornes d'une recette avant écriture, reprises de RecipeBounds (application) : mêmes limites que les
// contraintes CHECK de la base. Un texte trop long est coupé, une valeur impossible retirée ; une
// recette valide n'est pas modifiée.

export interface IngredientDraft {
  group_name: string | null;
  quantity: number | null;
  quantity_max: number | null;
  unit: string | null;
  name: string;
  note: string | null;
  original_text: string | null;
}

export interface StepDraft {
  text: string;
  timer_seconds: number | null;
}

export interface RecipeDraft {
  title: string;
  description: string | null;
  /** Conseils, astuces, variantes, conservation : hors des étapes. */
  notes: string | null;
  servings: number | null;
  prep_time: number | null;
  cook_time: number | null;
  total_time: number | null;
  cuisine: string | null;
  tags: string[];
  source_url: string | null;
  source_name: string | null;
  language: string | null;
  ingredients: IngredientDraft[];
  steps: StepDraft[];
}

const LIMITS = {
  title: 200, description: 4000, notes: 4000, servingsMax: 100, time: 10_080, cuisine: 60, tags: 30, tag: 40,
  sourceUrl: 2048, sourceName: 200, ingredients: 150, name: 200, group: 80, unit: 20, note: 500,
  quantity: 100_000, steps: 100, step: 4000, timer: 86_400,
};

/** Coupe et nettoie ; null si vide. */
export function cut(text: string | null | undefined, max: number): string | null {
  const trimmed = text?.trim().slice(0, max).trim();
  return trimmed ? trimmed : null;
}

function within(value: number | null | undefined, min: number, max: number): number | null {
  return value !== null && value !== undefined && Number.isInteger(value) && value >= min && value <= max
    ? value
    : null;
}

function clampIngredient(i: IngredientDraft): IngredientDraft | null {
  const name = cut(i.name, LIMITS.name);
  if (!name) return null;
  const q = i.quantity;
  const quantity = q !== null && Number.isFinite(q) && q >= 0 && q <= LIMITS.quantity ? q : null;
  const m = i.quantity_max;
  const quantityMax = quantity !== null && m !== null && Number.isFinite(m) && m >= quantity && m <= LIMITS.quantity
    ? m
    : null;
  return {
    name,
    group_name: cut(i.group_name, LIMITS.group),
    quantity,
    quantity_max: quantityMax,
    unit: cut(i.unit, LIMITS.unit),
    note: cut(i.note, LIMITS.note),
    original_text: cut(i.original_text, LIMITS.note),
  };
}

function clampStep(s: StepDraft): StepDraft | null {
  const text = cut(s.text, LIMITS.step);
  return text ? { text, timer_seconds: within(s.timer_seconds, 1, LIMITS.timer) } : null;
}

/** Ramène une recette dans les bornes de la base. `untitled` remplace un titre vide. */
export function clampRecipe(r: RecipeDraft, untitled: string): RecipeDraft {
  const url = r.source_url?.trim();
  const tags = [...new Set(r.tags.map((t) => cut(t, LIMITS.tag)).filter((t): t is string => t !== null))];
  return {
    title: cut(r.title, LIMITS.title) ?? untitled,
    description: cut(r.description, LIMITS.description),
    notes: cut(r.notes, LIMITS.notes),
    servings: within(r.servings, 1, LIMITS.servingsMax),
    prep_time: within(r.prep_time, 0, LIMITS.time),
    cook_time: within(r.cook_time, 0, LIMITS.time),
    total_time: within(r.total_time, 0, LIMITS.time),
    cuisine: cut(r.cuisine, LIMITS.cuisine),
    tags: tags.slice(0, LIMITS.tags),
    source_url: url && url.length <= LIMITS.sourceUrl && /^https?:\/\//i.test(url) ? url : null,
    source_name: cut(r.source_name, LIMITS.sourceName),
    language: r.language && /^[a-z]{2}$/.test(r.language) ? r.language : null,
    ingredients: r.ingredients.map(clampIngredient).filter((i): i is IngredientDraft => i !== null)
      .slice(0, LIMITS.ingredients),
    steps: r.steps.map(clampStep).filter((s): s is StepDraft => s !== null).slice(0, LIMITS.steps),
  };
}
