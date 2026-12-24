// Gestes proposés par l'assistant du mode cuisine (contrat : docs/contrat-ia.md), comme
// AssistantReply / FunctionsRecipeAi.toActions et RecipeSubstitution dans l'application.
// Le site annonce les types qu'il sait afficher (`accepts`) ; le serveur fixe et vérifie le format.
// Les numéros reçus (1 = premier) deviennent ici des index (0 = premier).
import type { Lang } from "./ingredients.ts";
import {
  type EditorLine, ingredientLines, line, linesToIngredients, type SourceIngredient, type SourceStep, stepLines,
} from "./editor.ts";
import { detectTimer } from "./kitchen.ts";
import { followSteps } from "./stepQuantities.ts";

/** Types annoncés au serveur : ceux que le site sait afficher. */
export const ACCEPTED = ["timer", "substitute", "shopping", "step", "servings", "oven"] as const;

export const MAX_ACTIONS = 3;
const MAX_SECONDS = 24 * 3600;
const DEFAULT_PREHEAT = 600;
export const MAX_HISTORY = 4;

export type AssistantAction =
  | { type: "timer"; seconds: number; label: string }
  /** [steps] : nouveau texte des étapes qui nommaient l'ingrédient, par index d'étape. */
  | { type: "substitute"; ingredientIndex: number; replacement: string; steps: Map<number, string> }
  | { type: "shopping"; item: string }
  | { type: "step"; stepIndex: number }
  | { type: "servings"; servings: number }
  | { type: "oven"; temperatureC: number; preheatSeconds: number };

export interface AssistantExchange {
  question: string;
  answer: string;
}

const int = (v: unknown): number | null => (typeof v === "number" && Number.isFinite(v) ? Math.round(v) : null);
const str = (v: unknown): string => (typeof v === "string" ? v.trim() : "");

function rewrites(raw: unknown): Map<number, string> {
  const out = new Map<number, string>();
  if (!Array.isArray(raw)) return out;
  for (const item of raw) {
    const step = int((item as { step?: unknown } | null)?.step);
    const text = str((item as { text?: unknown } | null)?.text);
    if (step !== null && step >= 1 && text && !out.has(step - 1)) out.set(step - 1, text);
  }
  return out;
}

function toAction(raw: unknown): AssistantAction | null {
  if (typeof raw !== "object" || raw === null) return null;
  const a = raw as Record<string, unknown>;
  switch (a.type) {
    case "timer": {
      const seconds = int(a.seconds);
      return seconds !== null && seconds >= 1 && seconds <= MAX_SECONDS ? { type: "timer", seconds, label: str(a.label) } : null;
    }
    case "substitute": {
      const n = int(a.ingredient);
      const replacement = str(a.replacement);
      return n !== null && n >= 1 && replacement
        ? { type: "substitute", ingredientIndex: n - 1, replacement, steps: rewrites(a.steps) }
        : null;
    }
    case "shopping": {
      const item = str(a.item);
      return item ? { type: "shopping", item } : null;
    }
    case "step": {
      const n = int(a.step);
      return n !== null && n >= 1 ? { type: "step", stepIndex: n - 1 } : null;
    }
    case "servings": {
      const n = int(a.servings);
      return n !== null && n >= 1 ? { type: "servings", servings: n } : null;
    }
    case "oven": {
      const t = int(a.temperature_c);
      const preheat = int(a.preheat_seconds);
      return t !== null && t > 0
        ? { type: "oven", temperatureC: t, preheatSeconds: preheat !== null && preheat > 0 ? preheat : DEFAULT_PREHEAT }
        : null;
    }
    default:
      return null; // Type d'une version future du serveur : ignoré.
  }
}

/**
 * Gestes d'une réponse. [raw] absent (fonction antérieure aux actions) : la première durée écrite
 * dans la réponse devient un minuteur. Liste reçue vide : rien n'est deviné.
 */
export function replyActions(answer: string, raw: unknown): AssistantAction[] {
  if (raw === undefined || raw === null) {
    const seconds = detectTimer(answer);
    return seconds ? [{ type: "timer", seconds, label: "" }] : [];
  }
  if (!Array.isArray(raw)) return [];
  const out: AssistantAction[] = [];
  const seen = new Set<string>();
  for (const item of raw) {
    const action = toAction(item);
    if (!action) continue;
    const key = action.type === "timer"
      ? `timer:${action.seconds}`
      : JSON.stringify(action, (_k, v) => (v instanceof Map ? [...v] : v));
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(action);
    if (out.length === MAX_ACTIONS) break;
  }
  return out;
}

/** Les 4 derniers échanges complets, pour les questions de suite. */
export function historyFor(exchanges: AssistantExchange[]): AssistantExchange[] {
  return exchanges.filter((e) => e.question.trim() && e.answer.trim()).slice(-MAX_HISTORY);
}

/**
 * Lignes de l'éditeur après le remplacement de l'ingrédient [index] (ordre d'affichage) par
 * [replacement] et la réécriture des étapes de [steps]. [copy] : lignes sans identifiant d'origine
 * (une copie ne doit jamais réécrire les lignes de l'originale). Null si l'ingrédient n'existe pas.
 */
export function substitutedLines(
  recipe: { ingredients: SourceIngredient[]; steps: SourceStep[] },
  index: number,
  replacement: string,
  steps: Map<number, string>,
  copy: boolean,
  lang: Lang,
): { ingredients: EditorLine[]; steps: EditorLine[] } | null {
  const target = [...recipe.ingredients].sort((a, b) => a.position - b.position)[index];
  const text = replacement.trim();
  if (!target || !text) return null;
  const keep = (l: EditorLine) => (copy ? line(l.text) : l);
  const ingredients = ingredientLines(recipe.ingredients, lang).map((l) => (l.sourceId === target.id ? { ...l, text } : l));
  const rewritten = stepLines(recipe.steps).map((l, i) => (steps.get(i)?.trim() ? { ...l, text: steps.get(i)!.trim() } : l));
  // Même ingrédient, autre quantité : les étapes que l'assistant n'a pas réécrites suivent.
  const followed = followSteps(
    rewritten.map((l) => ({ id: l.sourceId, text: l.text })), recipe, linesToIngredients(ingredients, recipe.ingredients, lang), lang,
  );
  return {
    ingredients: ingredients.map(keep),
    steps: rewritten.map((l, i) => keep({ ...l, text: followed[i].text })),
  };
}

/** Numéros (1 = première) des étapes réécrites qui existent dans la recette. */
export function rewrittenNumbers(steps: Map<number, string>, stepCount: number): number[] {
  return [...steps.keys()].filter((i) => i >= 0 && i < stepCount).sort((a, b) => a - b).map((i) => i + 1);
}
