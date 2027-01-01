// functions/community-publish/content.ts
// Copie figée d'une recette privée pour la communauté (community.md §3.1) : titre, temps, étiquettes,
// ingrédients, étapes, notes de la recette, source et origine. Jamais les notes personnelles, l'historique ni les chemins
// du bucket privé (la photo est copiée dans `community-images`).

export interface PrivateRecipe {
  id: string;
  owner_id: string;
  origin: string;
  title: string;
  description: string | null;
  /** Conseils, astuces, variantes, conservation : hors des étapes. */
  notes: string | null;
  servings: number | null;
  prep_time: number | null;
  cook_time: number | null;
  total_time: number | null;
  difficulty: string | null;
  cuisine: string | null;
  tags: string[] | null;
  diet_flags: string[] | null;
  language: string | null;
  source_url: string | null;
  source_name: string | null;
  image_path: string | null;
  thumb_path: string | null;
  /** Provenance de la photo (JSON `{source, author, license, url}`), posée par l'application. */
  image_credit?: string | null;
  updated_at: string;
}

export interface PrivateIngredient {
  position: number;
  group_name: string | null;
  quantity: number | null;
  quantity_max: number | null;
  unit: string | null;
  name: string;
  note: string | null;
}

export interface PrivateStep {
  position: number;
  text: string;
  timer_seconds: number | null;
}

/** Colonnes lues (les autres ne sont jamais copiées). */
export const RECIPE_COLUMNS = "id, owner_id, origin, title, description, notes, servings, prep_time, cook_time, " +
  "total_time, difficulty, cuisine, tags, diet_flags, language, source_url, source_name, image_path, thumb_path, image_credit, updated_at";
export const INGREDIENT_COLUMNS = "position, group_name, quantity, quantity_max, unit, name, note";
export const STEP_COLUMNS = "position, text, timer_seconds";

export interface PublicContent {
  format: 1;
  title: string;
  description: string | null;
  notes: string | null;
  servings: number | null;
  prep_time: number | null;
  cook_time: number | null;
  total_time: number | null;
  difficulty: string | null;
  cuisine: string | null;
  tags: string[];
  diet_flags: string[];
  language: string;
  origin: string;
  source_url: string | null;
  source_name: string | null;
  ingredients: {
    group_name: string | null;
    quantity: number | null;
    quantity_max: number | null;
    unit: string | null;
    name: string;
    note: string | null;
  }[];
  steps: { text: string; timer_seconds: number | null }[];
  /** Miniature dans `community-images` (la photo est `image_path` de la version). */
  thumb_path: string | null;
  /** Crédit d'une photo libre (auteur, licence, lien), affiché sous la photo publique. */
  image_credit?: { author: string | null; license: string | null; url: string | null } | null;
  /** `updated_at` de la recette privée publiée : l'app sait si elle a changé depuis (même horloge). */
  source_updated_at: string;
}

/** Minimum pour publier (identique à community_submit_version). */
export const MIN_INGREDIENTS = 3;
export const MIN_STEPS = 2;

const text = (value: string | null | undefined): string | null => {
  const t = (value ?? "").trim();
  return t.length > 0 ? t : null;
};
const num = (value: unknown): number | null => (value == null || value === "" ? null : Number(value));

export function buildContent(recipe: PrivateRecipe, ingredients: PrivateIngredient[], steps: PrivateStep[]): PublicContent {
  return {
    format: 1,
    title: recipe.title.trim(),
    description: text(recipe.description),
    notes: text(recipe.notes),
    servings: recipe.servings,
    prep_time: recipe.prep_time,
    cook_time: recipe.cook_time,
    total_time: recipe.total_time,
    difficulty: recipe.difficulty,
    cuisine: text(recipe.cuisine),
    tags: recipe.tags ?? [],
    diet_flags: recipe.diet_flags ?? [],
    language: recipe.language === "en" ? "en" : "fr",
    origin: recipe.origin,
    source_url: text(recipe.source_url),
    source_name: text(recipe.source_name),
    ingredients: [...ingredients].sort((a, b) => a.position - b.position)
      .filter((i) => i.name.trim().length > 0)
      .map((i) => ({
        group_name: text(i.group_name),
        // PostgREST renvoie les numeric en nombre ou en texte selon la précision.
        quantity: num(i.quantity),
        quantity_max: num(i.quantity_max),
        unit: text(i.unit),
        name: i.name.trim(),
        note: text(i.note),
      })),
    steps: [...steps].sort((a, b) => a.position - b.position)
      .filter((s) => s.text.trim().length > 0)
      .map((s) => ({ text: s.text.trim(), timer_seconds: s.timer_seconds })),
    thumb_path: null,
    source_updated_at: recipe.updated_at,
  };
}

/** Ce qui manque pour publier : null si la recette est complète. */
export function missingContent(content: PublicContent): "title" | "ingredients" | "steps" | null {
  if (content.title.length === 0) return "title";
  if (content.ingredients.length < MIN_INGREDIENTS) return "ingredients";
  if (content.steps.length < MIN_STEPS) return "steps";
  return null;
}

/** Provenances de photo publiables : photo de l'utilisateur, photo libre de droits, dessin de l'IA. */
const PUBLISHABLE_SOURCES = new Set(["OWN", "FREE", "AI"]);

/**
 * Photo d'une recette privée publiable ? Une photo prise sur un site web, reçue d'un autre
 * utilisateur ou d'origine inconnue (ancienne photo) reste privée : droits d'auteur.
 */
export function imageCreditOf(raw: string | null | undefined): {
  publishable: boolean;
  credit: { author: string | null; license: string | null; url: string | null } | null;
} {
  let parsed: Record<string, unknown> | null = null;
  try {
    parsed = raw ? JSON.parse(raw) : null;
  } catch {
    parsed = null;
  }
  const source = typeof parsed?.source === "string" ? parsed.source : null;
  if (!source || !PUBLISHABLE_SOURCES.has(source)) return { publishable: false, credit: null };
  if (source !== "FREE") return { publishable: true, credit: null };
  const str = (v: unknown, max: number) => (typeof v === "string" && v.trim() ? v.trim().slice(0, max) : null);
  return {
    publishable: true,
    credit: { author: str(parsed?.author, 120), license: str(parsed?.license, 120), url: str(parsed?.url, 600) },
  };
}
