// Règles de la bibliothèque reprises de l'application : recherche (LibraryViewModel), étiquettes
// (TagVocabulary), régimes contredits par les ingrédients (DietRules) et « Ce soir ? » (CookAgain).
// Tests : library_test.ts (mêmes cas que les tests Kotlin).
import { lowerNoAccents } from "./ingredients.ts";
import { suitsTonight } from "./tonight.ts";

// ---------------------------------------------------------------------------------------------
// Recherche

/** Sans accents ni casse (LibraryViewModel.fold). */
export function fold(text: string): string {
  return text.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase();
}

export function searchWords(query: string): string[] {
  return fold(query.trim()).split(/\s+/).filter((w) => w !== "");
}

export interface Searchable {
  title: string;
  cuisine: string | null;
  source_name: string | null;
  tags: string[];
  ingredientNames: string[];
}

/** Titre, cuisine, source, étiquettes et ingrédients, un champ par ligne (pas de mot à cheval). */
export function haystack(r: Searchable): string {
  return [r.title, r.cuisine ?? "", r.source_name ?? "", ...r.tags, ...r.ingredientNames].map(fold).join("\n");
}

export function matchesWords(text: string, words: string[]): boolean {
  return words.every((w) => text.includes(w));
}

export type SortOrder = "RECENT" | "ALPHABETICAL" | "MOST_COOKED" | "FASTEST";

export interface Sortable {
  title: string;
  updated_at: string;
  cooked_count: number;
  total_time: number | null;
  prep_time: number | null;
  cook_time: number | null;
}

/** Durée affichée : temps total, sinon préparation + cuisson. */
export function totalMinutes(r: Pick<Sortable, "total_time" | "prep_time" | "cook_time">): number | null {
  if (r.total_time !== null) return r.total_time;
  if (r.prep_time === null && r.cook_time === null) return null;
  return (r.prep_time ?? 0) + (r.cook_time ?? 0);
}

/** Ordre d'affichage ; tri stable comme sortedBy de Kotlin. */
export function sortRecipes<T extends Sortable>(recipes: T[], order: SortOrder): T[] {
  const copy = [...recipes];
  const time = (r: T) => Date.parse(r.updated_at);
  switch (order) {
    case "RECENT":
      return copy.sort((a, b) => time(b) - time(a));
    case "ALPHABETICAL":
      return copy.sort((a, b) => compareStrings(fold(a.title), fold(b.title)));
    case "MOST_COOKED":
      return copy.sort((a, b) => b.cooked_count - a.cooked_count || time(b) - time(a));
    case "FASTEST":
      return copy.sort((a, b) => (totalMinutes(a) ?? Number.MAX_SAFE_INTEGER) - (totalMinutes(b) ?? Number.MAX_SAFE_INTEGER));
  }
}

/** Comparaison par points de code (String.compareTo de Kotlin), pas selon la langue. */
export function compareStrings(a: string, b: string): number {
  return a < b ? -1 : a > b ? 1 : 0;
}

// ---------------------------------------------------------------------------------------------
// Étiquettes (TagVocabulary)

export const MAX_TAG_LENGTH = 40;
export const MAX_TAGS_PER_RECIPE = 30;
export const MAX_KNOWN_TAGS = 80;

export function normalizeTag(raw: string): string | null {
  const tag = raw.trim().replace(/^#+/, "").trim().replace(/\s+/g, " ").toLowerCase();
  return tag && tag.length <= MAX_TAG_LENGTH ? tag : null;
}

/** « Végétarien » et « vegetarien » sont la même étiquette. */
export function tagKey(tag: string): string {
  return lowerNoAccents(tag.trim());
}

export function cleanTags(tags: string[], max = MAX_TAGS_PER_RECIPE): string[] {
  const seen = new Set<string>();
  const out: string[] = [];
  for (const raw of tags) {
    const tag = normalizeTag(raw);
    if (tag === null || seen.has(tagKey(tag))) continue;
    seen.add(tagKey(tag));
    out.push(tag);
  }
  return out.slice(0, max);
}

/** Étiquettes les plus employées d'abord, puis par ordre alphabétique (clé). */
export function tagsByFrequency(lists: string[][], limit = MAX_KNOWN_TAGS): string[] {
  const counts = new Map<string, [string, number]>();
  for (const tags of lists) {
    for (const tag of cleanTags(tags)) {
      const k = tagKey(tag);
      const current = counts.get(k);
      counts.set(k, [current?.[0] ?? tag, (current?.[1] ?? 0) + 1]);
    }
  }
  return [...counts.values()]
    .sort((a, b) => b[1] - a[1] || compareStrings(tagKey(a[0]), tagKey(b[0])))
    .slice(0, limit)
    .map(([tag]) => tag);
}

export function hasTag(tags: string[], tag: string): boolean {
  const k = tagKey(tag);
  return tags.some((t) => tagKey(t) === k);
}

/** La recette porte toutes les étiquettes choisies (clés). */
export function matchesTags(tags: string[], selected: Set<string>): boolean {
  if (selected.size === 0) return true;
  const keys = new Set(tags.map(tagKey));
  return [...selected].every((k) => keys.has(k));
}

export function tagCounts(all: { tags: string[] }[]): { tag: string; count: number }[] {
  return tagsByFrequency(all.map((r) => r.tags), Number.MAX_SAFE_INTEGER)
    .map((tag) => ({ tag, count: all.filter((r) => hasTag(r.tags, tag)).length }));
}

// ---------------------------------------------------------------------------------------------
// Régimes (DietRules, mêmes listes que supabase/functions/_shared/diet.ts)

export const DIET_FLAGS = ["VEGETARIAN", "VEGAN", "GLUTEN_FREE", "LACTOSE_FREE", "NUT_FREE", "PORK_FREE"] as const;
export type DietFlag = (typeof DIET_FLAGS)[number];

const words = (list: string) => list.split("|").map(lowerNoAccents);
const PORK = words(
  "porc|lardon|lard|jambon|bacon|saucisse|saucisson|chorizo|pancetta|guanciale|coppa|rillettes|andouille|" +
    "boudin|mortadelle|prosciutto|speck|chipolata|pork|ham|sausage|pepperoni|salami",
);
const MEAT_FISH = [...PORK, ...words(
  "poulet|volaille|boeuf|veau|agneau|mouton|canard|dinde|lapin|viande|steak|escalope|magret|foie|gibier|" +
    "merguez|poisson|saumon|thon|cabillaud|colin|merlu|truite|sardine|anchois|maquereau|crevette|gambas|" +
    "moule|calamar|seiche|poulpe|crabe|homard|langoustine|saint-jacques|huitre|surimi|gelatine|" +
    "fond de veau|nuoc mam|sauce poisson|chicken|beef|veal|lamb|duck|turkey|meat|fish|salmon|tuna|cod|" +
    "shrimp|prawn|anchovy|gelatin|oyster|squid",
)];
const LACTOSE = words(
  "lait|creme|beurre|fromage|yaourt|yogourt|gruyere|parmesan|mozzarella|feta|mascarpone|ricotta|emmental|" +
    "comte|chevre|roquefort|camembert|brie|raclette|reblochon|lactose|milk|cream|butter|cheese|yogurt",
);
const ANIMAL = [...MEAT_FISH, ...LACTOSE, ...words("oeuf|œuf|jaune d'oeuf|miel|egg|honey")];
const GLUTEN = words(
  "farine|pate brisee|pate feuilletee|pate sablee|pate a pizza|pates|spaghetti|tagliatelle|penne|lasagne|" +
    "pain|brioche|semoule|boulgour|couscous|ble|orge|seigle|epeautre|biscuit|chapelure|croissant|nouilles|" +
    "sauce soja|biere|flour|pasta|bread|noodle|wheat|barley|rye|breadcrumb",
);
const NUTS = words(
  "noix|amande|noisette|cajou|pistache|arachide|cacahuete|pecan|macadamia|praline|nut|almond|peanut|" +
    "hazelnut|cashew|walnut|pistachio",
);
const NOT_DAIRY = words(
  "lait de coco|lait d'amande|lait de soja|lait d'avoine|lait de riz|lait vegetal|creme de coco|" +
    "creme vegetale|creme de soja|beurre de cacahuete|beurre d'arachide|beurre vegetal|fromage vegetal|" +
    "yaourt vegetal|yaourt de soja|coconut milk|almond milk|oat milk|soy milk|peanut butter|coconut cream",
);
const NOT_NUT = words("noix de muscade|noix de coco|noix de beurre|nutmeg|coconut|butternut|doughnut");
const NOT_GLUTEN = words(
  "farine de riz|farine de mais|farine de sarrasin|farine de chataigne|farine de pois chiche|" +
    "farine de coco|farine d'amande|rice flour|corn flour",
);

const escape = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const rule = (list: string[], except: string[]) => ({
  except,
  patterns: list.map((w) => new RegExp(`(^|[^\\p{L}])${escape(w)}[sx]?(?=[^\\p{L}]|$)`, "u")),
});
const CONTRADICTED_BY: Record<DietFlag, ReturnType<typeof rule>> = {
  PORK_FREE: rule(PORK, []),
  VEGETARIAN: rule(MEAT_FISH, []),
  VEGAN: rule(ANIMAL, NOT_DAIRY),
  LACTOSE_FREE: rule(LACTOSE, NOT_DAIRY),
  GLUTEN_FREE: rule(GLUTEN, NOT_GLUTEN),
  NUT_FREE: rule(NUTS, NOT_NUT),
};

/** Un des ingrédients (texte libre) contredit le régime. */
export function contradicts(flag: DietFlag, ingredients: string[]): boolean {
  const r = CONTRADICTED_BY[flag];
  return ingredients.some((ingredient) => {
    let text = ` ${lowerNoAccents(ingredient)} `;
    for (const e of r.except) text = text.split(e).join(" ");
    return r.patterns.some((p) => p.test(text));
  });
}

export function safeFlags(flags: DietFlag[], ingredients: string[]): DietFlag[] {
  return flags.filter((f) => !contradicts(f, ingredients));
}

export interface TagChip {
  text: string;
  diet: boolean;
}

/** Puces de la fiche (RecipeTags.kt) : régimes non contredits puis étiquettes, sans doublon. */
export function tagChips(tags: string[], diets: DietFlag[], ingredients: string[], dietName: (f: DietFlag) => string): TagChip[] {
  const known = new Set(tags.map(tagKey));
  return [
    ...safeFlags(diets, ingredients).map(dietName).filter((x) => !known.has(tagKey(x))).map((text) => ({ text, diet: true })),
    ...tags.map((text) => ({ text, diet: false })),
  ];
}

/** Puces visibles quand la liste est repliée : une seule puce de trop ne se cache pas derrière « +1 ». */
export const collapsedCount = (total: number): number => (total <= 6 ? total : 5);

export interface Tagging {
  tags: string[];
  diet_flags: string[];
  cuisine: string | null;
  difficulty: string | null;
}

/** « Annuler » : retire ce que l'IA a ajouté entre `before` et `after`, garde ce qui a changé depuis. */
export function withoutEnrichment(latest: Tagging, before: Tagging, after: Tagging): Tagging {
  const old = new Set(before.tags.map(tagKey));
  const added = new Set(after.tags.map(tagKey).filter((k) => !old.has(k)));
  return {
    tags: latest.tags.filter((x) => !added.has(tagKey(x))),
    diet_flags: latest.diet_flags.filter((f) => before.diet_flags.includes(f) || !after.diet_flags.includes(f)),
    cuisine: latest.cuisine === after.cuisine ? before.cuisine : latest.cuisine,
    difficulty: latest.difficulty === after.difficulty ? before.difficulty : latest.difficulty,
  };
}

/** Régimes du foyer que la recette ne respecte pas (vide : elle convient). */
export function dietConflicts(ingredientNames: string[], household: DietFlag[]): DietFlag[] {
  return household.filter((f) => contradicts(f, ingredientNames));
}

// ---------------------------------------------------------------------------------------------
// « Ce soir ? » (CookAgain)

export type CookAgainReason = "FAVORITE" | "LIKED" | "AGAIN" | "NEVER_COOKED";

export interface CookAgainRecipe {
  id: string;
  cooked_count: number;
  created_at: string;
  /** La recette a au moins un ingrédient ou une étape. */
  hasContent: boolean;
  title: string;
  tags: string[];
  ingredientNames: string[];
  total_time: number | null;
  prep_time: number | null;
  cook_time: number | null;
}

export interface RecipeState {
  recipe_id: string;
  is_favorite: boolean;
  personal_rating: number | null;
  last_cooked_at: string | null;
}

/** Tableau « À faire » (PinnedBoard de l'application) : recettes épinglées, la dernière épinglée d'abord. */
export function pinnedBoard<R extends { id: string }>(
  recipes: R[],
  states: { recipe_id: string; pinned_at: string | null }[],
): R[] {
  const at = new Map(states.flatMap((s) => s.pinned_at ? [[s.recipe_id, Date.parse(s.pinned_at)] as const] : []));
  return recipes.filter((r) => at.has(r.id)).sort((a, b) => at.get(b.id)! - at.get(a.id)!);
}

export interface CookAgainSuggestion<R> {
  recipe: R;
  reason: CookAgainReason;
  daysSinceCooked: number | null;
}

const DAY_MS = 86_400_000;
const MIN_DAYS_SINCE_COOKED = 14;
const MIN_DAYS_SAVED = 7;
const MAX_NEVER_COOKED = 2;
const GOOD_RATING = 4;
const LONG_AGO_DAYS = 90;

/** String.hashCode() de Java (32 bits signés). */
export function javaHash(s: string): number {
  let h = 0;
  for (let i = 0; i < s.length; i++) h = (Math.imul(31, h) + s.charCodeAt(i)) | 0;
  return h;
}

/** Écart stable pour la journée (0 à 1). `today` au format AAAA-MM-JJ (LocalDate.toString). */
function shuffle(id: string, today: string): number {
  return (javaHash(id + today) & 0xffff) / 65_535;
}

/** Jours entiers écoulés (Duration.toDays : troncature). */
function daysBetween(from: string, now: number): number {
  return Math.trunc((now - Date.parse(from)) / DAY_MS);
}

/** Ingrédients principaux (mêmes que WeekPlanner) : deux plats de suite n'ont pas le même. */
const MAIN_INGREDIENTS = new Set(
  ["poulet", "bœuf", "porc", "agneau", "canard", "poisson", "fruits de mer", "pâtes", "riz", "légumineuses"].map(tagKey),
);
export const mainIngredients = (tags: string[]) => new Set(tags.map(tagKey).filter((t) => MAIN_INGREDIENTS.has(t)));

/** Moins fort qu'un favori : un favori passe même s'il ressemble au plat précédent. */
const SAME_MAIN_PENALTY = 1.5;

interface Scored<R> {
  suggestion: CookAgainSuggestion<R>;
  score: number;
  title: string;
  mains: Set<string>;
}

/** Ce qui convient à ce soir et au foyer, chaque plat une fois : [à refaire, jamais cuisinées], le mieux classé d'abord. */
function ranked<R extends CookAgainRecipe>(
  recipes: R[],
  states: RecipeState[],
  now: number,
  today: string,
  household: DietFlag[],
): [Scored<R>[], Scored<R>[]] {
  const stateOf = new Map(states.map((s) => [s.recipe_id, s]));
  const daysSince = (r: R) => {
    const last = stateOf.get(r.id)?.last_cooked_at ?? null;
    return last === null ? null : daysBetween(last, now);
  };
  // Un plat fait récemment écarte aussi ses copies.
  const recent = new Set(
    recipes.filter((r) => (daysSince(r) ?? MIN_DAYS_SINCE_COOKED) < MIN_DAYS_SINCE_COOKED).map((r) => tagKey(r.title)),
  );
  const again: Scored<R>[] = [];
  const never: Scored<R>[] = [];
  for (const recipe of recipes) {
    const title = tagKey(recipe.title);
    if (!recipe.hasContent || recent.has(title)) continue;
    if (!suitsTonight(recipe.title, recipe.tags, totalMinutes(recipe), today)) continue;
    if (dietConflicts(recipe.ingredientNames, household).length > 0) continue;
    const state = stateOf.get(recipe.id);
    const days = daysSince(recipe);
    const entry = (reason: CookAgainReason, score: number): Scored<R> => ({
      suggestion: { recipe, reason, daysSinceCooked: days }, score, title, mains: mainIngredients(recipe.tags),
    });
    if (days !== null || recipe.cooked_count > 0) {
      const reason: CookAgainReason = state?.is_favorite
        ? "FAVORITE"
        : (state?.personal_rating ?? 0) >= GOOD_RATING ? "LIKED" : "AGAIN";
      const favorite = state?.is_favorite ? 3 : 0;
      const rating = (state?.personal_rating ?? 3) - 3;
      const habit = Math.min(recipe.cooked_count, 3) * 0.2;
      const waited = Math.min(days ?? LONG_AGO_DAYS, LONG_AGO_DAYS) / LONG_AGO_DAYS;
      again.push(entry(reason, favorite + rating + habit + waited + shuffle(recipe.id, today) / 2));
    } else if (daysBetween(recipe.created_at, now) >= MIN_DAYS_SAVED) {
      never.push(entry("NEVER_COOKED", (state?.is_favorite ? 1 : 0) + shuffle(recipe.id, today)));
    }
  }
  const once = (list: Scored<R>[], known: Set<string>) =>
    list.sort((a, b) => b.score - a.score).filter((s) => !known.has(s.title) && known.add(s.title));
  const known = new Set<string>();
  const best = once(again, known);
  return [best, once(never, known)];
}

/** Ajoute à `chosen` `count` recettes de `from`, sans répéter l'ingrédient principal si possible. */
function pickVaried<R>(from: Scored<R>[], count: number, chosen: Scored<R>[]) {
  const left = [...from];
  for (let n = 0; n < count && left.length > 0; n++) {
    const value = (c: Scored<R>) =>
      c.score - SAME_MAIN_PENALTY * chosen.filter((o) => [...o.mains].some((m) => c.mains.has(m))).length;
    let best = 0;
    for (let i = 1; i < left.length; i++) if (value(left[i]) > value(left[best])) best = i;
    chosen.push(...left.splice(best, 1));
  }
}

/** Propositions « Ce soir ? » : recettes appréciées à refaire, puis une ou deux jamais cuisinées. */
export function cookAgain<R extends CookAgainRecipe>(
  recipes: R[],
  states: RecipeState[],
  now: number,
  today: string,
  limit = 6,
  household: DietFlag[] = [],
): CookAgainSuggestion<R>[] {
  if (limit <= 0) return [];
  const [again, never] = ranked(recipes, states, now, today, household);
  const neverCount = Math.min(MAX_NEVER_COOKED, Math.trunc(limit / 2), never.length);
  const chosen: Scored<R>[] = [];
  pickVaried(again, limit - neverCount, chosen);
  pickVaried(never, limit - chosen.length, chosen);
  return chosen.map((s) => s.suggestion);
}

/** Tout ce qui convient à ce soir, le plus apprécié d'abord : le choix de l'IA part de là. */
export function tonightCandidates<R extends CookAgainRecipe>(
  recipes: R[],
  states: RecipeState[],
  now: number,
  today: string,
  household: DietFlag[] = [],
): CookAgainSuggestion<R>[] {
  return ranked(recipes, states, now, today, household).flat().map((s) => s.suggestion);
}
