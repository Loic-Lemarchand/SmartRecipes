// Mode cuisine (W8, site-web.md §3 bis) : mêmes règles que l'application, portées de Kotlin.
// - TimerDetector : durée lue dans le texte d'une étape (« cuire 20 min ») ;
// - StepIngredients : ingrédients cités dans une étape, rappelés sous l'étape ;
// - VoiceCommands : phrase entendue → commande (mains libres) ;
// - KitchenTimer / TimerMath : minuteurs en temps absolu, pause, +1 min.
// Pur : testé dans kitchen_test.ts avec les cas des tests Kotlin.
import { lowerNoAccents } from "./ingredients.ts";

// ---------------------------------------------------------------------------------------------
// TimerDetector

const MIN_SECONDS = 1;
const MAX_SECONDS = 24 * 3600;
const HOUR_UNITS = "(?:h|heures?|hours?|hrs?)";
// « 1 h 30 », « 1h30 », « 2 heures 15 »
const COMPOUND = new RegExp(`(\\d+)\\s*${HOUR_UNITS}\\s*(\\d{1,2})\\b`, "i");
// « 1 heure et demie », « 1 h et demie »
const HOUR_AND_HALF = new RegExp(`(\\d+)\\s*${HOUR_UNITS}\\s*(?:et\\s+demie?|and\\s+a\\s+half)`, "i");
// Durée simple avec plage éventuelle : « 10 à 12 min », « 2-3 h », « 30 s »
const SIMPLE = new RegExp(
  "(\\d+(?:[.,]\\d+)?)\\s*(?:(?:à|a|-|–|to)\\s*(\\d+(?:[.,]\\d+)?))?\\s*" +
    "(h|heures?|hours?|hrs?|min(?:utes?)?|mn|s|sec(?:ondes?|onds?)?)\\b",
  "i",
);

function bound(seconds: number): number | null {
  return seconds >= MIN_SECONDS && seconds <= MAX_SECONDS ? seconds : null;
}

/** Durée détectée en secondes (première de l'étape, borne haute d'une plage), ou null. */
export function detectTimer(text: string): number | null {
  const normalized = lowerNoAccents(text);
  const half = HOUR_AND_HALF.exec(normalized);
  if (half) return bound(Number(half[1]) * 3600 + 1800);
  const compound = COMPOUND.exec(normalized);
  const simple = SIMPLE.exec(normalized);
  if (compound && (!simple || compound.index <= simple.index)) {
    return bound(Number(compound[1]) * 3600 + Number(compound[2]) * 60);
  }
  if (!simple) return null;
  const value = Number((simple[2] || simple[1]).replace(",", "."));
  const unit = simple[3];
  const perUnit = unit.startsWith("h") ? 3600 : unit.startsWith("min") || unit === "mn" ? 60 : 1;
  return bound(Math.round(value * perUnit));
}

/** Durée enregistrée de l'étape, sinon lue dans son texte (vaut aussi pour les anciennes recettes). */
export function stepSeconds(step: { text: string; timer_seconds: number | null }): number | null {
  const seconds = step.timer_seconds ?? detectTimer(step.text);
  return seconds !== null && seconds > 0 ? seconds : null;
}

// ---------------------------------------------------------------------------------------------
// StepIngredients

const MIN_HEAD = 3;
const SEPARATORS = /[^a-z0-9]+/g;
const INVARIABLE = new Set(["riz", "noix", "anchois", "jus", "pois", "ananas", "brebis", "maïs", "mais", "radis"]);
export const STOP_WORDS = new Set([
  "de", "d", "du", "des", "la", "le", "les", "l", "un", "une", "a", "au", "aux", "en", "et", "ou", "pour",
  "avec", "sans", "of", "the", "an", "and", "or", "with", "to", "some",
]);
/** Unités et contenants : « 2 gousses d'ail » parle d'ail. */
const MEASURES = new Set([
  "gousse", "pincee", "brin", "branche", "botte", "sachet", "tranche", "feuille", "cuillere", "cuil", "cas",
  "cac", "verre", "tasse", "boite", "pot", "morceau", "filet", "poignee", "noisette", "noix", "trait",
  "tablette", "carre", "barquette", "paquet", "bouquet", "tige", "rondelle", "clove", "pinch",
  "sprig", "slice", "cup", "tablespoon", "teaspoon", "tbsp", "tsp", "can", "jar", "piece", "handful", "bunch",
  "dash", "stick", "bag", "kg", "g", "mg", "l", "cl", "ml", "dl", "oz", "lb",
]);
/** Mots qui ne désignent pas l'ingrédient à eux seuls. */
export const DESCRIPTORS = new Set([
  "petit", "petite", "gros", "grosse", "grand", "grande", "beau", "belle", "frai", "fraiche", "fresh",
  "large", "small", "big",
]);

function singular(word: string): string {
  if (word.length <= 3 || INVARIABLE.has(word)) return word;
  if (word.endsWith("aux")) return word.slice(0, -3) + "al";
  if (word.endsWith("s") || word.endsWith("x")) return word.slice(0, -1);
  return word;
}

/** Mots normalisés, dans l'ordre (articles gardés : ils séparent les mots en place). */
export function stepWords(text: string): string[] {
  return lowerNoAccents(text.replaceAll("œ", "oe").replaceAll("Œ", "oe").replaceAll("æ", "ae"))
    .replace(SEPARATORS, " ")
    .split(" ")
    .filter((w) => w.trim() !== "")
    .map(singular);
}

/** Clés de recherche d'un nom, de la plus précise à la plus large, sans mots vides. */
export function ingredientKeys(name: string): string[][] {
  const tokens = stepWords(name).filter((w) => !/^\d+$/.test(w));
  const meaningful = tokens.filter((w) => !STOP_WORDS.has(w));
  if (meaningful.length === 0) return [];
  const result: string[][] = [meaningful];
  let cut = 0;
  while (cut < meaningful.length && MEASURES.has(meaningful[cut])) cut++;
  const afterMeasure = meaningful.slice(cut);
  if (afterMeasure.length > 0 && afterMeasure.length < meaningful.length) result.push(afterMeasure);
  const head = afterMeasure[0];
  if (head !== undefined && head.length >= MIN_HEAD && !DESCRIPTORS.has(head)) result.push([head]);
  const seen = new Set<string>();
  return result.filter((k) => {
    const id = k.join(" ");
    if (seen.has(id)) return false;
    seen.add(id);
    return true;
  });
}

type Span = [number, number];

/** Même mot, ou verbe tiré de l'ingrédient : « beurrer », « poivrer », « sucrer ». */
function same(word: string, part: string): boolean {
  return word === part || word === part + "r";
}

export function matchAt(words: string[], start: number, key: string[]): Span | null {
  if (!same(words[start], key[0])) return null;
  let position = start;
  for (const part of key.slice(1)) {
    position++;
    // « pommes de terre », « jaune d'œuf » : mots vides tolérés entre les mots de la clé.
    while (position < words.length && STOP_WORDS.has(words[position]) && !same(words[position], part)) position++;
    if (position >= words.length || !same(words[position], part)) return null;
  }
  return [start, position];
}

function matches(words: string[], all: string[][]): Span[] {
  for (const key of all) {
    const spans = words.map((_, i) => matchAt(words, i, key)).filter((s): s is Span => s !== null);
    if (spans.length > 0) return spans;
  }
  return [];
}

/** [inner] strictement contenu dans [outer], plus long. */
function encloses(outer: Span, inner: Span): boolean {
  return outer[1] - outer[0] > inner[1] - inner[0] && inner[0] >= outer[0] && inner[1] <= outer[1];
}

/**
 * Ingrédients cités dans une étape : nom complet, ce qui suit une unité (« gousse d'ail » → « ail »),
 * ou premier mot significatif (« crème entière » → « crème »). Un ingrédient trouvé seulement à
 * l'intérieur d'un autre plus précis est écarté (« lait » dans « lait de coco »).
 */
export function ingredientsInStep<T extends { name: string }>(stepText: string, ingredients: T[]): T[] {
  const words = stepWords(stepText);
  if (words.length === 0) return [];
  const found = ingredients.map((ingredient) => ({ ingredient, spans: matches(words, ingredientKeys(ingredient.name)) }));
  return found.filter(({ ingredient, spans }) =>
    spans.some((span) =>
      !found.some((other) => other.ingredient !== ingredient && other.spans.some((o) => encloses(o, span)))
    )
  ).map((f) => f.ingredient);
}

// ---------------------------------------------------------------------------------------------
// VoiceCommands

export type VoiceCommand = "NEXT" | "PREVIOUS" | "REPEAT" | "TIMER";

const VOICE_WORDS: [VoiceCommand, string[]][] = [
  ["PREVIOUS", ["precedent", "precedente", "retour", "reviens", "avant", "back", "previous"]],
  ["NEXT", ["suivant", "suivante", "apres", "continue", "continuer", "next", "go on"]],
  ["REPEAT", ["repete", "repeter", "relis", "relire", "redis", "repeat", "again", "read"]],
  ["TIMER", ["minuteur", "minuterie", "chrono", "timer"]],
];
const escape = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
const VOICE_PATTERNS: [VoiceCommand, RegExp][] = VOICE_WORDS.map(([command, words]) => [
  command,
  new RegExp(`(^|[^\\p{L}])(${words.map(escape).join("|")})(?=[^\\p{L}]|$)`, "u"),
]);

/** Phrase entendue → commande ; plusieurs hypothèses : la première qui contient une commande. */
export function parseVoice(heard: string | string[]): VoiceCommand | null {
  if (Array.isArray(heard)) {
    for (const h of heard) {
      const command = parseVoice(h);
      if (command) return command;
    }
    return null;
  }
  const text = lowerNoAccents(heard);
  return VOICE_PATTERNS.find(([, regex]) => regex.test(text))?.[0] ?? null;
}

// ---------------------------------------------------------------------------------------------
// Minuteurs

const MILLIS = 1000;
export const MINUTE = 60;

/**
 * Minuteur de cuisine : un par étape, plusieurs en parallèle. Décompte en temps absolu
 * ([endsAt], en ms) : exact même si l'onglet est en arrière-plan. En pause, seul [pausedRemaining] compte.
 */
export interface KitchenTimer {
  id: string;
  recipeId: string;
  recipeTitle: string;
  stepIndex: number;
  totalSeconds: number;
  endsAt: number | null;
  pausedRemaining: number | null;
  /** Minuteur libre proposé par l'assistant (« Cuisson des pâtes ») : ne remplace pas celui de l'étape. */
  label?: string | null;
}

export function timerId(recipeId: string, stepIndex: number): string {
  return `${recipeId}:${stepIndex}`;
}

export function startTimer(recipeId: string, title: string, stepIndex: number, seconds: number, now: number): KitchenTimer {
  return {
    id: timerId(recipeId, stepIndex), recipeId, recipeTitle: title, stepIndex, totalSeconds: seconds,
    endsAt: now + seconds * MILLIS, pausedRemaining: null,
  };
}

/** Minuteur libre ([label] vide : « Minuteur ») : identifiant propre, plusieurs par étape. */
export function startFreeTimer(
  recipeId: string, title: string, stepIndex: number, seconds: number, label: string, now: number,
): KitchenTimer {
  return { ...startTimer(recipeId, title, stepIndex, seconds, now), id: `${timerId(recipeId, stepIndex)}:${now}`, label };
}

/** Minuteur de l'étape (pas un minuteur libre de l'assistant). */
export const isStepTimer = (t: KitchenTimer) => t.label === undefined || t.label === null;

export const running = (t: KitchenTimer) => t.endsAt !== null;

export function remainingSeconds(t: KitchenTimer, now: number): number {
  if (t.endsAt !== null) return Math.max(0, Math.ceil((t.endsAt - now) / MILLIS));
  return t.pausedRemaining ?? t.totalSeconds;
}

export const finished = (t: KitchenTimer, now: number) => running(t) && remainingSeconds(t, now) === 0;

export function progress(t: KitchenTimer, now: number): number {
  if (t.totalSeconds <= 0) return 1;
  return Math.min(1, Math.max(0, 1 - remainingSeconds(t, now) / t.totalSeconds));
}

/** Pause ↔ reprise ; un minuteur terminé ne repart pas (« +1 min » le relance). */
export function toggleTimer(t: KitchenTimer, now: number): KitchenTimer {
  if (finished(t, now)) return t;
  if (running(t)) return { ...t, endsAt: null, pausedRemaining: remainingSeconds(t, now) };
  return { ...t, endsAt: now + remainingSeconds(t, now) * MILLIS, pausedRemaining: null };
}

/** Une minute de plus ; en marche (même terminé) il repart, en pause il y reste. */
export function addMinute(t: KitchenTimer, now: number): KitchenTimer {
  const remaining = remainingSeconds(t, now) + MINUTE;
  return {
    ...t,
    totalSeconds: t.totalSeconds + MINUTE,
    endsAt: running(t) ? now + remaining * MILLIS : null,
    pausedRemaining: running(t) ? null : remaining,
  };
}

/** Le plus urgent : un terminé, sinon le plus proche de la fin. */
export function mostUrgent(timers: KitchenTimer[], now: number): KitchenTimer | null {
  let best: KitchenTimer | null = null;
  let bestKey = Infinity;
  for (const t of timers) {
    const key = finished(t, now) ? -1 : remainingSeconds(t, now);
    if (key < bestKey) {
      best = t;
      bestKey = key;
    }
  }
  return best;
}

/** « 14:32 », ou « 1:05:00 » au-delà d'une heure. */
export function formatClock(seconds: number): string {
  const h = Math.floor(seconds / 3600);
  const m = Math.floor((seconds % 3600) / 60);
  const s = seconds % 60;
  const ss = String(s).padStart(2, "0");
  return h > 0 ? `${h}:${String(m).padStart(2, "0")}:${ss}` : `${m}:${ss}`.padStart(5, "0");
}
