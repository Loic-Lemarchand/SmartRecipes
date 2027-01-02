// Planning de la semaine, repris de l'application : « Proposer ma semaine » (WeekPlanner, avec
// FridgeMatcher et TitleSimilarity.jaroWinkler), « la liste suit le planning » (PlanShopping),
// nutrition de la semaine (WeekNutrition) et séance de batch cooking (BatchCooking). Pur, testé
// dans planning_test.ts avec les cas Kotlin.
import { lowerNoAccents, normalizeIngredientName, repairIngredientKey, UNITS, type UnitCode } from "./ingredients.ts";
import { detectTimer } from "./kitchen.ts";
import { dietConflicts, type DietFlag, mainIngredients, tagKey } from "./library.ts";
import { dimensionKey, display, type MergedItem } from "./shopping.ts";
import { suitsTonight } from "./tonight.ts";

// ---------------------------------------------------------------------------------------------
// Jaro-Winkler (TitleSimilarity) et Mon frigo (FridgeMatcher)

export function jaroWinkler(s1: string, s2: string): number {
  if (s1 === "" && s2 === "") return 1;
  const j = jaro(s1, s2);
  let prefix = 0;
  const max = Math.min(4, s1.length, s2.length);
  while (prefix < max && s1[prefix] === s2[prefix]) prefix++;
  return j + prefix * 0.1 * (1 - j);
}

function jaro(s1: string, s2: string): number {
  if (s1 === "" || s2 === "") return 0;
  if (s1 === s2) return 1;
  const distance = Math.floor(Math.max(s1.length, s2.length) / 2) - 1;
  const m1 = new Array<boolean>(s1.length).fill(false);
  const m2 = new Array<boolean>(s2.length).fill(false);
  let matches = 0;
  for (let i = 0; i < s1.length; i++) {
    const end = Math.min(i + distance + 1, s2.length);
    for (let j = Math.max(0, i - distance); j < end; j++) {
      if (m2[j] || s1[i] !== s2[j]) continue;
      m1[i] = m2[j] = true;
      matches++;
      break;
    }
  }
  if (matches === 0) return 0;
  let transpositions = 0;
  let k = 0;
  for (let i = 0; i < s1.length; i++) {
    if (!m1[i]) continue;
    while (!m2[k]) k++;
    if (s1[i] !== s2[k]) transpositions++;
    k++;
  }
  return (matches / s1.length + matches / s2.length + (matches - transpositions / 2) / matches) / 3;
}

/** Ingrédients de base réputés toujours disponibles. */
export const FRIDGE_BASICS = ["sel", "poivre", "eau", "huile", "sucre"];

export interface FridgeIngredient {
  id: string;
  name: string;
  normalized_name?: string | null;
}

export interface FridgeMatch {
  recipeId: string;
  matchedCount: number;
  missingCount: number;
  missingIngredientIds: string[];
}

const isLetterOrDigit = (c: string | undefined) => c !== undefined && /[\p{L}\p{N}]/u.test(c);

function containsWord(haystack: string, needle: string): boolean {
  if (!needle) return false;
  const index = haystack.indexOf(needle);
  if (index < 0) return false;
  return !isLetterOrDigit(haystack[index - 1]) && !isLetterOrDigit(haystack[index + needle.length]);
}

function available(name: string, entries: Set<string>): boolean {
  if (entries.has(name)) return true;
  for (const entry of entries) {
    if (containsWord(name, entry) || containsWord(entry, name)) return true;
    if (jaroWinkler(name, entry) >= 0.92) return true;
  }
  return false;
}

/** `name` (nom normalisé d'un ingrédient) est parmi les saisies libres de Mon frigo. */
export function isInFridge(name: string, fridge: string[]): boolean {
  return available(name, new Set(fridge.map(normalizeIngredientName).filter((s) => s.trim() !== "")));
}

/**
 * Recettes avec au moins un ingrédient disponible (égal, mot entier, ou Jaro-Winkler ≥ 0,92),
 * triées par manquants croissants puis correspondances décroissantes.
 */
export function matchFridge(
  recipes: { id: string; ingredients: FridgeIngredient[] }[],
  fridge: string[],
  pantryStaples: string[] = [],
  basics: string[] = FRIDGE_BASICS,
): FridgeMatch[] {
  const entries = new Set([...basics, ...pantryStaples, ...fridge].map(normalizeIngredientName).filter((s) => s.trim() !== ""));
  const out: FridgeMatch[] = [];
  for (const recipe of recipes) {
    let matched = 0;
    const missing: string[] = [];
    for (const ingredient of recipe.ingredients) {
      const name = ingredient.normalized_name ?? normalizeIngredientName(ingredient.name);
      if (!name.trim()) continue;
      if (available(name, entries)) matched++;
      else missing.push(ingredient.id);
    }
    if (matched > 0) out.push({ recipeId: recipe.id, matchedCount: matched, missingCount: missing.length, missingIngredientIds: missing });
  }
  return out.sort((a, b) => a.missingCount - b.missingCount || b.matchedCount - a.matchedCount);
}

// ---------------------------------------------------------------------------------------------
// « Proposer ma semaine » (WeekPlanner)

export interface PlannerRecipe {
  id: string;
  title: string;
  tags: string[];
  ingredients: FridgeIngredient[];
  hasSteps: boolean;
  /** Durée totale ; absente : inconnue, acceptée. */
  minutes?: number | null;
}

export interface PlannerState {
  recipe_id: string;
  is_favorite: boolean;
  personal_rating: number | null;
  last_cooked_at: string | null;
}

const RECENT_DAYS = 14;
const FRIDGE_WEIGHT = 2;
const SAME_MAIN_PENALTY = 3;
const DAY_MS = 86_400_000;

/** String.hashCode de Java (entier signé 32 bits), pour le même tirage que l'application. */
export function javaHash(text: string): number {
  let h = 0;
  for (let i = 0; i < text.length; i++) h = (Math.imul(31, h) + text.charCodeAt(i)) | 0;
  return h;
}

/** Jour AAAA-MM-JJ décalé de `days` jours (calendrier, sans fuseau). */
export function addDays(day: string, days: number): string {
  const [y, m, d] = day.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10);
}

interface WeekLibrary {
  library: PlannerRecipe[];
  states: PlannerState[];
  fridge: string[];
  household: DietFlag[];
  emptyDays: string[];
  now: Date;
  today: string;
  /** Titres déjà au planning cette semaine, à ne pas proposer une deuxième fois. */
  planned?: string[];
}

const suits = (r: PlannerRecipe, day: string) => suitsTonight(r.title, r.tags, r.minutes ?? null, day);

function scoredRecipes(o: WeekLibrary): [PlannerRecipe, number][] {
  const stateOf = new Map(o.states.map((s) => [s.recipe_id, s]));
  const candidates = o.library.filter((r) =>
    r.ingredients.length > 0 && r.hasSteps && dietConflicts(r.ingredients.map((i) => i.name), o.household).length === 0
  );
  const shares = new Map<string, number>();
  if (o.fridge.length > 0) {
    for (const m of matchFridge(candidates, o.fridge, [], [])) {
      shares.set(m.recipeId, m.matchedCount / Math.max(1, m.matchedCount + m.missingCount));
    }
  }
  return candidates.map((r) => [r, baseScore(r, stateOf.get(r.id), shares.get(r.id) ?? 0, o.now, o.today)]);
}

/** Recettes parmi lesquelles l'IA choisit : celles qui conviennent à un des jours vides, la meilleure d'abord. */
export function weekCandidates(o: WeekLibrary): PlannerRecipe[] {
  const used = new Set((o.planned ?? []).map(tagKey));
  return scoredRecipes(o)
    .filter(([r]) => o.emptyDays.some((d) => suits(r, d)))
    .sort((a, b) => b[1] - a[1])
    .map(([r]) => r)
    .filter((r) => !used.has(tagKey(r.title)) && used.add(tagKey(r.title)));
}

/**
 * Jours vides remplis avec des plats de la bibliothèque : d'abord le choix de l'IA (`chosen`), vérifié, puis
 * les règles : favoris et bonnes notes, ce que permet Mon frigo, recettes pas faites depuis longtemps ;
 * l'ingrédient principal varie d'un jour à l'autre ; ce qui ne convient pas à un soir (dessert, fête, hors
 * saison, trop long) ou aux régimes du foyer est écarté, et deux copies d'un plat ne sortent qu'une fois.
 */
export function proposeWeek(o: WeekLibrary & {
  previousDay: (day: string) => string | null;
  chosen?: Map<string, string>;
}): Map<string, PlannerRecipe> {
  const candidates = scoredRecipes(o);
  const byId = new Map(o.library.map((r) => [r.id, r]));
  const used = new Set((o.planned ?? []).map(tagKey));
  const reserved = new Set([...(o.chosen?.values() ?? [])].flatMap((id) => {
    const r = byId.get(id);
    return r ? [tagKey(r.title)] : [];
  }));
  const proposal = new Map<string, PlannerRecipe>();
  for (const day of [...o.emptyDays].sort()) {
    const previousId = o.previousDay(day);
    const before = proposal.get(addDays(day, -1)) ?? (previousId ? byId.get(previousId) : undefined);
    const free = candidates.filter(([r]) => !used.has(tagKey(r.title)) && suits(r, day));
    let pick = free.find(([r]) => r.id === o.chosen?.get(day))?.[0] ?? null;
    if (!pick) {
      let best = -Infinity;
      for (const [r, base] of free) {
        if (reserved.has(tagKey(r.title))) continue;
        const score = base - (sameMain(r, before) ? SAME_MAIN_PENALTY : 0);
        if (score > best) [pick, best] = [r, score];
      }
    }
    if (!pick) continue;
    proposal.set(day, pick);
    used.add(tagKey(pick.title));
  }
  return proposal;
}

function baseScore(recipe: PlannerRecipe, state: PlannerState | undefined, fridge: number, now: Date, today: string): number {
  const favorite = state?.is_favorite ? 2 : 0;
  const rating = ((state?.personal_rating ?? 3) - 3) * 0.8;
  const days = state?.last_cooked_at ? Math.floor((now.getTime() - Date.parse(state.last_cooked_at)) / DAY_MS) : null;
  const recency = days !== null && days < RECENT_DAYS ? -2 : 0;
  const shuffle = (javaHash(recipe.id + today) & 0xffff) / 65_535;
  return favorite + rating + recency + fridge * FRIDGE_WEIGHT + shuffle;
}

const mains = (r: PlannerRecipe) => mainIngredients(r.tags);

function sameMain(recipe: PlannerRecipe, other: PlannerRecipe | undefined): boolean {
  if (!other) return false;
  const a = mains(recipe);
  return [...mains(other)].some((t) => a.has(t));
}

// ---------------------------------------------------------------------------------------------
// « La liste suit le planning » (PlanShopping)

/** Ce que le planning d'une semaine a mis dans la liste : clé « nom|grandeur » → quantité de base. */
export interface PlanContribution {
  amounts: Record<string, number | null>;
  recipeIds: string[];
}

export const EMPTY_CONTRIBUTION: PlanContribution = { amounts: {}, recipeIds: [] };

/** Article de la liste tel que la synchronisation le lit. */
export interface PlanListItem {
  id: string;
  name: string;
  normalizedName: string;
  quantity: number | null;
  unit: UnitCode | null;
  isChecked: boolean;
  isManual: boolean;
  sourceRecipeIds: string[];
}

export interface PlanNewLine extends MergedItem {
  id: string;
}

export interface PlanShoppingChanges {
  save: PlanListItem[];
  create: PlanNewLine[];
  delete: string[];
}

const EPSILON = 1e-6;
const planKey = (name: string, dimKey: string) => `${name}|${dimKey}`;
const base = (quantity: number | null, unit: UnitCode | null) => (quantity === null ? null : quantity * (unit ? UNITS[unit][1] : 1));

export function planContribution(merged: MergedItem[]): PlanContribution {
  return {
    amounts: Object.fromEntries(merged.map((m) => [planKey(m.normalizedName, m.dimKey), base(m.quantity, m.unit)])),
    recipeIds: [...new Set(merged.flatMap((m) => m.sourceRecipeIds))],
  };
}

/**
 * Passe de `stored` (ce que le planning avait ajouté) à `target` (repas actuels, fusionnés sans la
 * liste) : articles cochés et saisis à la main jamais modifiés ; s'il en faut plus, un complément.
 */
export function planShoppingChanges(
  existing: PlanListItem[],
  stored: PlanContribution,
  target: MergedItem[],
  newId: () => string = () => crypto.randomUUID(),
): PlanShoppingChanges {
  const previous: Record<string, number | null> = {};
  for (const [k, v] of Object.entries(stored.amounts)) {
    const cut = k.indexOf("|");
    previous[repairIngredientKey(k.slice(0, cut)) + "|" + k.slice(cut + 1)] = v;
  }
  const previousRecipes = new Set(stored.recipeIds);
  const targetByKey = new Map(target.map((t) => [planKey(t.normalizedName, t.dimKey), t]));
  const out: PlanShoppingChanges = { save: [], create: [], delete: [] };
  const keyOf = (i: PlanListItem) => planKey(i.normalizedName, dimensionKey(i.unit, i.quantity));
  for (const k of new Set([...Object.keys(previous), ...targetByKey.keys()])) {
    const wanted = targetByKey.get(k);
    const line = existing.find((i) => !i.isManual && !i.isChecked && keyOf(i) === k);
    if (k.endsWith("|NONE")) {
      const wasThere = Object.hasOwn(previous, k);
      if (wanted && !wasThere && !line) out.create.push({ ...wanted, id: newId(), quantity: null, unit: null });
      else if (!wanted && wasThere && line && line.sourceRecipeIds.every((id) => previousRecipes.has(id))) out.delete.push(line.id);
      continue;
    }
    const delta = (wanted ? base(wanted.quantity, wanted.unit) ?? 0 : 0) - (previous[k] ?? 0);
    if (Math.abs(delta) < EPSILON) continue;
    const lineBase = line ? base(line.quantity, line.unit) : null;
    if (line && lineBase !== null && lineBase + delta <= EPSILON) {
      out.delete.push(line.id);
    } else if (line && lineBase !== null) {
      const [quantity, unit] = display(k.slice(k.indexOf("|") + 1), lineBase + delta, line.unit);
      out.save.push({ ...line, quantity, unit, sourceRecipeIds: [...new Set([...line.sourceRecipeIds, ...(wanted?.sourceRecipeIds ?? [])])] });
    } else if (delta > 0 && wanted) {
      const [quantity, unit] = display(wanted.dimKey, delta, wanted.unit);
      out.create.push({ ...wanted, id: newId(), quantity, unit });
    }
  }
  return out;
}

// ---------------------------------------------------------------------------------------------
// Nutrition de la semaine (WeekNutrition), par personne

export interface MealNutrition {
  kcal: number;
  protein_g: number;
  carbs_g: number;
  fat_g: number;
  fiber_g: number;
}

export type NutrientStatus = "LOW" | "OK" | "HIGH";

export interface WeekNutrition {
  counted: number;
  planned: number;
  kcal: number;
  proteinG: number;
  carbsG: number;
  fatG: number;
  fiberG: number;
  proteinPct: number;
  carbsPct: number;
  fatPct: number;
}

export const NUTRIENT_RANGES = { protein: [10, 20], carbs: [40, 55], fat: [35, 40] } as const;

export function nutrientStatus(pct: number, [low, high]: readonly [number, number]): NutrientStatus {
  return pct < low ? "LOW" : pct > high ? "HIGH" : "OK";
}

/** `meals` : estimation de chaque repas prévu (null si inconnue). Null si aucun n'est connu. */
export function weekNutrition(meals: (MealNutrition | null)[]): WeekNutrition | null {
  const known = meals.filter((m): m is MealNutrition => m !== null);
  if (known.length === 0) return null;
  const sum = (f: (m: MealNutrition) => number) => known.reduce((s, m) => s + f(m), 0);
  const protein = sum((m) => m.protein_g);
  const carbs = sum((m) => m.carbs_g);
  const fat = sum((m) => m.fat_g);
  const energy = Math.max(1, protein * 4 + carbs * 4 + fat * 9);
  const pct = (kcal: number) => Math.round(kcal * 100 / energy);
  return {
    counted: known.length, planned: meals.length, kcal: sum((m) => m.kcal), proteinG: protein, carbsG: carbs, fatG: fat,
    fiberG: sum((m) => m.fiber_g), proteinPct: pct(protein * 4), carbsPct: pct(carbs * 4), fatPct: pct(fat * 9),
  };
}

// ---------------------------------------------------------------------------------------------
// Batch cooking (BatchCooking)

export const BATCH_PHASES = ["PREHEAT", "PREP", "LONG_COOK", "COOK", "ASSEMBLE", "STORE"] as const;
export type BatchPhase = (typeof BATCH_PHASES)[number];

export interface BatchRecipe {
  id: string;
  title: string;
  steps: { position: number; text: string; timer_seconds: number | null }[];
}

export interface BatchStep {
  recipe: BatchRecipe;
  stepIndex: number;
  text: string;
  phase: BatchPhase;
  timerSeconds: number | null;
}

const escape = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const words = (...list: string[]) => list.map((w) => new RegExp(`(^|[^\\p{L}])${escape(lowerNoAccents(w))}`, "u"));
const PREHEAT = words("prechauffer", "prechauffez", "prechauffe", "preheat");
const PREP = words(
  "eplucher", "epluchez", "peler", "pelez", "couper", "coupez", "emincer", "emincez", "hacher", "hachez",
  "laver", "lavez", "rincer", "rincez", "rapez", "raper", "ciseler", "ciselez", "detailler", "detaillez",
  "egoutter", "egouttez", "peser", "pesez", "dénoyauter", "chop", "slice", "dice", "peel", "wash",
);
const COOK = words(
  "cuire", "cuisez", "faire revenir", "faites revenir", "dorer", "saisir", "saisissez", "poeler",
  "griller", "frire", "bouillir", "porter a ebullition", "blanchir", "rissoler", "cook", "fry", "boil",
);
const LONG = words("mijoter", "mijotez", "au four", "enfourner", "enfournez", "braiser", "confire", "simmer", "bake", "roast");
const STORE = words(
  "conserver", "conservez", "refrigerateur", "frigo", "congeler", "congelez", "boite", "bocal", "store", "fridge", "freeze",
);
const LONG_SECONDS = 20 * 60;

export function batchPhase(text: string, timerSeconds: number | null): BatchPhase {
  const t = lowerNoAccents(text);
  const has = (list: RegExp[]) => list.some((r) => r.test(t));
  if (has(PREHEAT)) return "PREHEAT";
  if (has(STORE)) return "STORE";
  if (has(LONG) || (timerSeconds ?? 0) >= LONG_SECONDS) return "LONG_COOK";
  if (has(COOK) || timerSeconds !== null) return "COOK";
  if (has(PREP)) return "PREP";
  return "ASSEMBLE";
}

/**
 * Les étapes de plusieurs recettes en un seul ordre : un préchauffage par four, les préparations,
 * les cuissons longues (les plus longues d'abord), les courtes, l'assemblage, la conservation.
 * Une étape ne passe jamais avant la précédente de la même recette.
 */
export function batchPlan(recipes: BatchRecipe[]): BatchStep[] {
  const unique = recipes.filter((r, i) => recipes.findIndex((o) => o.id === r.id) === i);
  const rank = (p: BatchPhase) => BATCH_PHASES.indexOf(p);
  const steps = unique.flatMap((recipe, recipeIndex) => {
    let floor: BatchPhase = "PREHEAT";
    return [...recipe.steps].sort((a, b) => a.position - b.position).map((step, index) => {
      const seconds = step.timer_seconds ?? detectTimer(step.text);
      const own = batchPhase(step.text, seconds);
      const phase = own === "PREHEAT" ? own : rank(own) >= rank(floor) ? own : floor;
      if (phase !== "PREHEAT") floor = phase;
      return { recipeIndex, index, step: { recipe, stepIndex: index, text: step.text, phase, timerSeconds: seconds } as BatchStep };
    });
  });
  const seen = new Set<string>();
  const preheats = steps.filter((s) => {
    if (s.step.phase !== "PREHEAT") return false;
    const key = lowerNoAccents(s.step.text).replace(/\d+/g, "#");
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
  const others = steps.filter((s) => s.step.phase !== "PREHEAT");
  const longest = new Map<number, number>();
  for (const s of others) {
    if (s.step.phase === "LONG_COOK") longest.set(s.recipeIndex, Math.max(longest.get(s.recipeIndex) ?? 0, s.step.timerSeconds ?? 0));
  }
  const longOf = (s: (typeof steps)[number]) => (s.step.phase === "LONG_COOK" ? longest.get(s.recipeIndex) ?? 0 : 0);
  return [...preheats, ...others]
    .sort((a, b) =>
      rank(a.step.phase) - rank(b.step.phase) || longOf(b) - longOf(a) || a.recipeIndex - b.recipeIndex || a.index - b.index
    )
    .map((s) => s.step);
}
