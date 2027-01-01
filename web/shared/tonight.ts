// « Ce soir ? » : ce qui convient à un soir donné, mêmes règles que TonightRules de l'application (un plat
// ou une soupe, pas un menu de fête un soir ordinaire, de saison, faisable dans la soirée), et le choix de
// l'IA (fonction `suggest`) gardé pour la journée (TonightIdeas). Tests : library_test.ts.
import type { CommunityCard } from "./community.ts";
import { lowerNoAccents } from "./ingredients.ts";
import type { CookAgainRecipe, CookAgainSuggestion, DietFlag } from "./library.ts";

const key = (text: string) => lowerNoAccents(text.trim());
const keys = (...tags: string[]) => new Set(tags.map(key));

const MAX_MINUTES_WEEKDAY = 90;
const MAX_MINUTES_WEEKEND = 150;

const MAIN = keys("plat", "plat principal", "plat unique", "soupe", "main", "main course", "main dish", "soup");
const NOT_A_MAIN = keys(
  "dessert", "sauce", "boisson", "apéritif", "pain", "petit-déjeuner", "goûter", "accompagnement", "entrée", "pâtisserie",
  "gâteau", "biscuit", "side dish", "side", "drink", "bread", "breakfast", "snack", "appetizer", "starter", "pastry", "cake",
);
const FESTIVE = keys(
  "fête", "fêtes", "festif", "repas de fête", "noël", "réveillon", "party", "festive", "holiday", "holidays", "celebration",
  "christmas",
);
const FESTIVE_TITLE =
  /\b(noel|reveillon|nouvel an|saint[- ]sylvestre|(repas|menu|plat|assiette) de fetes?|christmas|new year)\b/;
/** Recette sans type de plat : son titre dit parfois que c'est un dessert ou un goûter. */
const SWEET_TITLE =
  /\b(cookies?|brownies?|muffins?|gateaux?|macarons?|sorbets?|smoothies?|cocktails?|confitures?|mochis?)\b/;

/** Mois (1 à 12) où une étiquette de saison n'a pas sa place. */
const OUT_OF_SEASON = new Map<string, number[]>([
  ...[...keys("été", "summer")].map((k) => [k, [11, 12, 1, 2, 3]] as const),
  ...[...keys("hiver", "winter")].map((k) => [k, [6, 7, 8]] as const),
  ...[...keys("automne", "autumn", "fall")].map((k) => [k, [3, 4, 5, 6, 7, 8]] as const),
  ...[...keys("printemps", "spring")].map((k) => [k, [9, 10, 11, 12, 1, 2]] as const),
].map(([k, months]) => [k, [...months]]));

const DIET_TAGS: Record<DietFlag, Set<string>> = {
  VEGETARIAN: keys("végétarien", "végan", "vegetarian", "vegan"),
  VEGAN: keys("végan", "vegan"),
  GLUTEN_FREE: keys("sans gluten", "gluten-free", "gluten free"),
  LACTOSE_FREE: keys("sans lactose", "végan", "lactose-free", "lactose free", "vegan"),
  PORK_FREE: keys("sans porc", "végétarien", "végan", "pork-free", "pork free", "vegetarian", "vegan"),
  NUT_FREE: keys("sans fruits à coque", "nut-free", "nut free"),
};

export function isMainDish(title: string, tags: string[]): boolean {
  const own = tags.map(key);
  if (own.some((t) => MAIN.has(t))) return true;
  if (own.some((t) => NOT_A_MAIN.has(t))) return false;
  return !SWEET_TITLE.test(key(title));
}

export function isFestive(title: string, tags: string[]): boolean {
  return tags.some((t) => FESTIVE.has(key(t))) || FESTIVE_TITLE.test(key(title));
}

/** Réveillons et jour de Noël. `date` : AAAA-MM-JJ. */
export function isFestiveEvening(date: string): boolean {
  return ["12-24", "12-25", "12-31"].includes(date.slice(5));
}

function inSeason(tags: string[], date: string): boolean {
  const month = Number(date.slice(5, 7));
  const seasons = tags.map((t) => OUT_OF_SEASON.get(key(t))).filter((m) => m !== undefined);
  return seasons.length === 0 || seasons.some((m) => !m.includes(month));
}

function maxMinutes(date: string): number {
  if (isFestiveEvening(date)) return Infinity;
  const day = new Date(`${date}T12:00:00Z`).getUTCDay();
  return day === 5 || day === 6 || day === 0 ? MAX_MINUTES_WEEKEND : MAX_MINUTES_WEEKDAY;
}

/** `minutes` null ou 0 : durée inconnue, acceptée. */
export function suitsTonight(title: string, tags: string[], minutes: number | null, date: string): boolean {
  return isMainDish(title, tags) && (isFestiveEvening(date) || !isFestive(title, tags)) && inSeason(tags, date) &&
    (minutes ?? 0) <= maxMinutes(date);
}

/** Les étiquettes garantissent tous les régimes du foyer (une carte de la Communauté n'a pas d'ingrédients). */
export function tagsGuarantee(tags: string[], household: DietFlag[]): boolean {
  const own = new Set(tags.map(key));
  return household.every((flag) => [...DIET_TAGS[flag]].some((t) => own.has(t)));
}

// ---------------------------------------------------------------------------------------------
// Choix de l'IA, une fois par jour

/** Recettes envoyées à l'IA : la bibliothèque d'abord, puis la Communauté (60 au plus sur le serveur). */
export const MAX_LIBRARY_CANDIDATES = 36;
export const MAX_COMMUNITY_CANDIDATES = 24;
/** En dessous, les règles seules suffisent. */
export const MIN_IDEAS = 3;
export const RETRY_MS = 3_600_000;

export interface SavedIdea {
  recipeId: string | null;
  card: CommunityCard | null;
  reason: string;
}

/** Choix gardé sur l'appareil pour la journée ; `ideas` vide : essai raté, à refaire après RETRY_MS. */
export interface SavedTonight {
  day: string;
  user: string;
  locale: string;
  at: number;
  ideas: SavedIdea[];
}

/** Faut-il demander à l'IA ? Une fois par jour, par compte et par langue ; un échec attend une heure. */
export function needsPick(saved: SavedTonight | null, day: string, user: string, locale: string, now: number): boolean {
  if (!saved || saved.day !== day || saved.user !== user || saved.locale !== locale) return true;
  return saved.ideas.length === 0 && now - saved.at >= RETRY_MS;
}

/** Recettes de la Communauté qui conviennent à ce soir et qu'on n'a pas déjà (même titre). */
export function communityCandidates(
  cards: CommunityCard[],
  ownTitles: string[],
  household: DietFlag[],
  day: string,
): CommunityCard[] {
  const seen = new Set(ownTitles.map(key));
  const isDish = (c: CommunityCard) => c.tags.some((t) => MAIN.has(key(t)));
  return cards.filter((c) =>
    isDish(c) && suitsTonight(c.title, c.tags, c.total_time, day) && tagsGuarantee(c.tags, household) &&
    !seen.has(key(c.title)) && seen.add(key(c.title))
  ).slice(0, MAX_COMMUNITY_CANDIDATES);
}

const line = (ref: string, title: string, tags: string[], minutes: number | null) => ({
  ref,
  title: title.trim().slice(0, 120),
  tags: tags.slice(0, 10).map((t) => t.slice(0, 40)),
  minutes: minutes !== null && minutes > 0 ? minutes : undefined,
});

/** Textes envoyés : sans vides, `count` au plus, coupés à `length`. */
const texts = (list: string[], count: number, length = 120) =>
  list.filter((t) => t.trim() !== "").slice(0, count).map((t) => t.trim().slice(0, length));

/** Demande à la fonction `suggest` : repères courts, jamais d'identifiant. */
export function tonightRequest<R extends CookAgainRecipe>(
  day: string,
  library: CookAgainSuggestion<R>[],
  ratings: Map<string, number | null>,
  community: CommunityCard[],
  recent: string[],
  locale: string,
  minutesOf: (r: R) => number | null,
) {
  return {
    kind: "tonight",
    date: day,
    candidates: [
      ...library.slice(0, MAX_LIBRARY_CANDIDATES).map((s, i) => ({
        ...line(`m${i}`, s.recipe.title, s.recipe.tags, minutesOf(s.recipe)),
        favorite: s.reason === "FAVORITE",
        rating: ratings.get(s.recipe.id) ?? undefined,
        cooked_count: Math.min(s.recipe.cooked_count, 1_000),
        days_since_cooked: s.daysSinceCooked === null ? undefined : Math.min(Math.max(s.daysSinceCooked, 0), 10_000),
      })),
      ...community.map((c, i) => ({ ...line(`c${i}`, c.title, c.tags, c.total_time), community: true })),
    ].filter((c) => c.title !== ""),
    recent: texts(recent, 15),
    locale: locale === "en" ? "en" : "fr",
  };
}

/** Réponse de `suggest` → idées à garder ; un repère inconnu est ignoré. */
export function savedIdeas<R extends CookAgainRecipe>(
  picks: { ref: string; reason: string }[],
  library: CookAgainSuggestion<R>[],
  community: CommunityCard[],
): SavedIdea[] {
  return picks.flatMap(({ ref, reason }): SavedIdea[] => {
    const index = Number.parseInt(ref.slice(1), 10);
    const recipe = ref.startsWith("m") ? library[index]?.recipe : undefined;
    const card = ref.startsWith("c") ? community[index] : undefined;
    return recipe ? [{ recipeId: recipe.id, card: null, reason }] : card ? [{ recipeId: null, card, reason }] : [];
  });
}

export interface TonightIdea<R> {
  suggestion: CookAgainSuggestion<R> | null;
  card: CommunityCard | null;
  /** Pourquoi ce soir, écrit par l'IA ; null : choisie par les règles. */
  reason: string | null;
}

/**
 * Ce que montre « Ce soir ? » : le choix de l'IA du jour, moins ce qui ne convient plus (recette supprimée,
 * cuisinée, épinglée, ajoutée depuis la Communauté) ; s'il en reste trop peu, les règles seules.
 */
export function tonightIdeas<R extends CookAgainRecipe>(
  saved: SavedTonight | null,
  day: string,
  user: string,
  candidates: CookAgainSuggestion<R>[],
  rules: CookAgainSuggestion<R>[],
  ownTitles: string[],
  household: DietFlag[],
): TonightIdea<R>[] {
  if (saved && saved.day === day && saved.user === user) {
    const byId = new Map(candidates.map((s) => [s.recipe.id, s]));
    const own = new Set(ownTitles.map(key));
    const chosen = saved.ideas.flatMap((i): TonightIdea<R>[] => {
      const suggestion = i.recipeId ? byId.get(i.recipeId) : undefined;
      if (suggestion) return [{ suggestion, card: null, reason: i.reason }];
      const keep = i.card && !own.has(key(i.card.title)) && tagsGuarantee(i.card.tags, household);
      return keep ? [{ suggestion: null, card: i.card, reason: i.reason }] : [];
    });
    if (chosen.length >= MIN_IDEAS) return chosen;
  }
  return rules.map((suggestion) => ({ suggestion, card: null, reason: null }));
}

// ---------------------------------------------------------------------------------------------
// « Proposer la semaine » du planning (WeekIdeas)

export interface Pick {
  ref: string;
  reason: string;
  /** Jour (planning) ou rangée de la Communauté (« you », « week »). */
  slot?: string;
}

export interface WeekCandidate {
  id: string;
  title: string;
  tags: string[];
  minutes?: number | null;
}

export interface HabitState {
  recipe_id: string;
  is_favorite: boolean;
  personal_rating: number | null;
  last_cooked_at: string | null;
}

const DAY_MS = 86_400_000;

export function weekRequest(o: {
  today: string;
  days: string[];
  planned: { day: string; title: string }[];
  fridge: string[];
  candidates: WeekCandidate[];
  states: HabitState[];
  cookedCounts: Map<string, number>;
  recent: string[];
  locale: string;
  now: number;
}) {
  const stateOf = new Map(o.states.map((s) => [s.recipe_id, s]));
  return {
    kind: "week",
    date: o.today,
    days: o.days,
    planned: o.planned.filter((m) => m.title.trim() !== "").slice(0, 30).map((m) => ({ day: m.day, title: m.title.trim().slice(0, 120) })),
    fridge: texts(o.fridge, 40, 60),
    candidates: o.candidates.slice(0, 60).map((r, i) => {
      const state = stateOf.get(r.id);
      const cooked = state?.last_cooked_at ? Math.floor((o.now - Date.parse(state.last_cooked_at)) / DAY_MS) : null;
      return {
        ...line(`m${i}`, r.title, r.tags, r.minutes ?? null),
        favorite: state?.is_favorite ?? false,
        rating: state?.personal_rating ?? undefined,
        cooked_count: Math.min(o.cookedCounts.get(r.id) ?? 0, 1_000),
        days_since_cooked: cooked === null ? undefined : Math.min(Math.max(cooked, 0), 10_000),
      };
    }).filter((c) => c.title !== ""),
    recent: texts(o.recent, 15),
    locale: o.locale === "en" ? "en" : "fr",
  };
}

/** Réponse de l'IA → recette de chaque jour demandé ; un repère ou un jour inconnu est ignoré. */
export function weekChoice(picks: Pick[], candidates: WeekCandidate[], days: string[]): Map<string, string> {
  const out = new Map<string, string>();
  for (const day of days) {
    const ref = picks.find((p) => p.slot === day)?.ref;
    const recipe = ref ? candidates[Number.parseInt(ref.slice(1), 10)] : undefined;
    if (recipe) out.set(day, recipe.id);
  }
  return out;
}

// ---------------------------------------------------------------------------------------------
// Communauté : « Pour vous » et « Cette semaine » (CommunityPicker)

export interface SavedCommunityPick {
  variantId: string;
  reason: string;
}

/** Choix de l'IA pour la semaine du lundi `week` ; rangées vides : essai raté, à refaire après RETRY_MS. */
export interface SavedCommunityPicks {
  week: string;
  user: string;
  locale: string;
  at: number;
  forYou: SavedCommunityPick[];
  thisWeek: SavedCommunityPick[];
}

export interface CommunityIdea {
  card: CommunityCard;
  reason: string;
}

export function needsCommunityPick(
  saved: SavedCommunityPicks | null,
  week: string,
  user: string,
  locale: string,
  now: number,
): boolean {
  if (!saved || saved.week !== week || saved.user !== user || saved.locale !== locale) return true;
  return saved.forYou.length + saved.thisWeek.length === 0 && now - saved.at >= RETRY_MS;
}

const weekDays = (monday: string): string[] => {
  const start = Date.parse(`${monday}T12:00:00Z`);
  return Array.from({ length: 7 }, (_, i) => new Date(start + i * DAY_MS).toISOString().slice(0, 10));
};

/** De saison, pas de fête une semaine ordinaire, régimes garantis, une fois chaque plat ; les siennes à la fin. */
export function communityWeekCandidates(
  cards: CommunityCard[],
  ownTitles: string[],
  household: DietFlag[],
  week: string,
): CommunityCard[] {
  const own = new Set(ownTitles.map(key));
  const festive = weekDays(week).some(isFestiveEvening);
  const seen = new Set<string>();
  const kept = cards.filter((c) =>
    (festive || !isFestive(c.title, c.tags)) && inSeason(c.tags, week) && tagsGuarantee(c.tags, household) &&
    !seen.has(key(c.title)) && seen.add(key(c.title))
  );
  const mine = (c: CommunityCard) => own.has(key(c.title));
  return [...kept.filter((c) => !mine(c)), ...kept.filter(mine)].slice(0, 60);
}

export function communityRequest(
  candidates: CommunityCard[],
  ownTitles: string[],
  likes: string[],
  recent: string[],
  week: string,
  locale: string,
) {
  const own = new Set(ownTitles.map(key));
  return {
    kind: "community",
    date: week,
    candidates: candidates.map((c, i) => ({ ...line(`c${i}`, c.title, c.tags, c.total_time), owned: own.has(key(c.title)) }))
      .filter((c) => c.title !== ""),
    likes: texts(likes, 20),
    recent: texts(recent, 15),
    locale: locale === "en" ? "en" : "fr",
  };
}

/** Réponse de l'IA pour une rangée ; « Cette semaine » ne garde que des plats faisables un de ces soirs. */
export function communityRow(picks: Pick[], slot: "you" | "week", candidates: CommunityCard[], week: string): SavedCommunityPick[] {
  const dinner = (c: CommunityCard) =>
    c.tags.some((t) => MAIN.has(key(t))) && weekDays(week).some((d) => suitsTonight(c.title, c.tags, c.total_time, d));
  return picks.filter((p) => p.slot === slot).flatMap((p) => {
    const card = candidates[Number.parseInt(p.ref.slice(1), 10)];
    return card && (slot === "you" || dinner(card)) ? [{ variantId: card.variant_id, reason: p.reason }] : [];
  });
}

/** Choix encore visibles : une recette retirée de la Communauté ou d'un auteur masqué disparaît. */
export function communityIdeas(row: SavedCommunityPick[], cards: CommunityCard[]): CommunityIdea[] {
  const byId = new Map(cards.map((c) => [c.variant_id, c]));
  return row.flatMap((p) => {
    const card = byId.get(p.variantId);
    return card ? [{ card, reason: p.reason }] : [];
  });
}

// ---------------------------------------------------------------------------------------------
// Habitudes (Tastes)

interface HabitRecipe {
  id: string;
  title: string;
  cooked_count: number;
  created_at: string;
}

/** Plats cuisinés ces 7 derniers jours. */
export function recentTitles(recipes: HabitRecipe[], states: HabitState[], now: number): string[] {
  const titles = new Map(recipes.map((r) => [r.id, r.title]));
  return states
    .filter((s) => s.last_cooked_at !== null && now - Date.parse(s.last_cooked_at) < 7 * DAY_MS)
    .sort((a, b) => Date.parse(b.last_cooked_at!) - Date.parse(a.last_cooked_at!))
    .flatMap((s) => titles.get(s.recipe_id) ?? []);
}

/** Recettes préférées : favoris, bonnes notes, refaites ; à défaut, les dernières enregistrées. */
export function likedTitles(recipes: HabitRecipe[], states: HabitState[]): string[] {
  const stateOf = new Map(states.map((s) => [s.recipe_id, s]));
  const score = (r: HabitRecipe) => {
    const s = stateOf.get(r.id);
    return (s?.is_favorite ? 3 : 0) + ((s?.personal_rating ?? 0) >= 4 ? 2 : 0) + (r.cooked_count >= 2 ? 1 : 0);
  };
  const seen = new Set<string>();
  return [...recipes]
    .sort((a, b) => score(b) - score(a) || Date.parse(b.created_at) - Date.parse(a.created_at))
    .filter((r) => !seen.has(key(r.title)) && seen.add(key(r.title)))
    .slice(0, 20)
    .map((r) => r.title);
}
