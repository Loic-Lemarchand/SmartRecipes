// functions/_shared/actions.ts
// Catalogue unique des « actions » que l'IA peut proposer sous une réponse et que Faitout affiche
// en un geste (lancer un minuteur…). Contrat complet : docs/contrat-ia.md.
//
// Principe : l'application annonce dans sa requête les types qu'elle sait afficher (`accepts`) ;
// le serveur ne demande à l'IA que ceux-là (schéma JSON imposé + consigne), puis vérifie chaque
// action avant de la renvoyer. Le format reste fixé ici, jamais par la requête.

import { z } from "zod";

/** Types d'action connus. Ajouter un type = une entrée ici, puis son affichage dans l'app. */
export const ACTION_TYPES = ["timer", "substitute", "shopping", "step", "servings", "oven"] as const;
export type ActionType = typeof ACTION_TYPES[number];

/** Liste `accepts` d'une requête : types connus, sans doublon. Absente = aucune action. */
export const AcceptsSchema = z.array(z.enum(ACTION_TYPES)).max(ACTION_TYPES.length).optional()
  .transform((v) => [...new Set(v ?? [])]);

/** Actions au plus par réponse. */
export const MAX_ACTIONS = 3;
const MAX_LABEL = 40;
const MAX_LINE = 120;
const MAX_TIMER_SECONDS = 24 * 3600;
const MAX_SERVINGS = 100;
const MAX_STEP_TEXT = 1000;
const MAX_REWRITTEN_STEPS = 10;
const OVEN_MIN_C = 50;
const OVEN_MAX_C = 300;
const MAX_PREHEAT_SECONDS = 3600;

/** `timer` : minuteur de [seconds] ; [label] court (« Cuisson des pâtes »). */
export interface TimerAction {
  type: "timer";
  seconds: number;
  label: string;
}

/** Étape n° [step] (1 = première) réécrite après un remplacement d'ingrédient. */
export interface RewrittenStep {
  step: number;
  text: string;
}

/**
 * `substitute` : remplacer l'ingrédient n° [ingredient] (1 = premier) par la ligne [replacement] ;
 * [steps] : texte complet réécrit des étapes qui nommaient l'ingrédient remplacé (les autres ne changent pas).
 */
export interface SubstituteAction {
  type: "substitute";
  ingredient: number;
  replacement: string;
  steps: RewrittenStep[];
}

/** `shopping` : ajouter [item] (« 20 cl de crème fraîche ») à la liste de courses. */
export interface ShoppingAction {
  type: "shopping";
  item: string;
}

/** `step` : aller à l'étape n° [step] (1 = première). */
export interface StepAction {
  type: "step";
  step: number;
}

/** `servings` : cuisiner pour [servings] personnes (quantités recalculées). */
export interface ServingsAction {
  type: "servings";
  servings: number;
}

/** `oven` : préchauffer à [temperature_c] °C, minuteur de préchauffage de [preheat_seconds]. */
export interface OvenAction {
  type: "oven";
  temperature_c: number;
  preheat_seconds: number;
}

export type Action =
  | TimerAction
  | SubstituteAction
  | ShoppingAction
  | StepAction
  | ServingsAction
  | OvenAction;

/** Ce que la validation sait de la recette, pour refuser un numéro hors limites. */
export interface ActionContext {
  ingredientCount: number;
  stepCount: number;
}

interface ActionSpec {
  /** Propriétés JSON Schema de l'objet action (hors `type`). */
  properties: Record<string, unknown>;
  /** Consigne donnée à l'IA pour ce type. */
  rule: (lang: string) => string;
  /** Action nettoyée, ou null si invalide. */
  validate: (raw: Record<string, unknown>, ctx: ActionContext) => Action | null;
}

const int = (v: unknown, min: number, max: number): number | null => {
  const n = typeof v === "number" ? Math.round(v) : NaN;
  return n >= min && n <= max ? n : null;
};
const text = (v: unknown, max: number): string =>
  typeof v === "string" ? v.replace(/\s+/g, " ").trim().slice(0, max) : "";

/** Étapes réécrites valides : numéro existant, texte non vide, une fois chacune, dans l'ordre. */
function rewrittenSteps(raw: unknown, ctx: ActionContext): RewrittenStep[] {
  if (!Array.isArray(raw)) return [];
  const byStep = new Map<number, string>();
  for (const item of raw) {
    if (typeof item !== "object" || item === null) continue;
    const step = int((item as Record<string, unknown>).step, 1, ctx.stepCount);
    const value = text((item as Record<string, unknown>).text, MAX_STEP_TEXT);
    if (step === null || value.length < 2 || byStep.has(step)) continue;
    byStep.set(step, value);
    if (byStep.size === MAX_REWRITTEN_STEPS) break;
  }
  return [...byStep].sort((x, y) => x[0] - y[0]).map(([step, value]) => ({ step, text: value }));
}

const SPECS: Record<ActionType, ActionSpec> = {
  timer: {
    properties: {
      seconds: { type: "integer", minimum: 1, maximum: MAX_TIMER_SECONDS },
      label: { type: "string", minLength: 1, maxLength: MAX_LABEL },
    },
    rule: (lang) =>
      `"timer" — ta réponse donne une durée que la personne va chronométrer maintenant ou bientôt ` +
      `(cuisson, repos, trempage, refroidissement) : {"type": "timer", "seconds": durée en secondes, ` +
      `"label": libellé de 2 à 4 mots en ${lang}, ex. « Cuisson des pâtes »}. Pour une plage (« 10 à 12 min »), ` +
      `la borne basse, pour vérifier à temps. Seulement des durées écrites dans ta réponse ; pas de minuteur ` +
      `pour une conservation (jours, semaines) ni pour une durée donnée à titre d'information.`,
    validate: (a) => {
      const seconds = int(a.seconds, 1, MAX_TIMER_SECONDS);
      return seconds === null ? null : { type: "timer", seconds, label: text(a.label, MAX_LABEL) };
    },
  },
  substitute: {
    properties: {
      ingredient: { type: "integer", minimum: 1 },
      replacement: { type: "string", minLength: 2, maxLength: MAX_LINE },
      steps: {
        type: "array",
        maxItems: MAX_REWRITTEN_STEPS,
        items: {
          type: "object",
          additionalProperties: false,
          required: ["step", "text"],
          properties: {
            step: { type: "integer", minimum: 1 },
            text: { type: "string", minLength: 2, maxLength: MAX_STEP_TEXT },
          },
        },
      },
    },
    rule: (lang) =>
      `"substitute" — tu conseilles de remplacer un ingrédient de la recette : {"type": "substitute", ` +
      `"ingredient": son numéro dans la liste des ingrédients (1 = premier), "replacement": la ligne complète ` +
      `du remplaçant en ${lang}, quantité adaptée à cette recette, ex. « 80 g d'huile neutre », "steps": pour ` +
      `chaque étape qui nomme ou utilise l'ingrédient remplacé, {"step": son numéro, "text": le texte COMPLET de ` +
      `l'étape réécrit avec le remplaçant (accords, article, geste ou cuisson adaptés), le reste inchangé} ; ` +
      `liste vide si aucune étape ne le nomme}.`,
    validate: (a, ctx) => {
      const ingredient = int(a.ingredient, 1, ctx.ingredientCount);
      const replacement = text(a.replacement, MAX_LINE);
      if (ingredient === null || replacement.length < 2) return null;
      return { type: "substitute", ingredient, replacement, steps: rewrittenSteps(a.steps, ctx) };
    },
  },
  shopping: {
    properties: { item: { type: "string", minLength: 2, maxLength: MAX_LINE } },
    rule: (lang) =>
      `"shopping" — tu conseilles un produit que la personne n'a sans doute pas : {"type": "shopping", ` +
      `"item": l'article avec sa quantité en ${lang}, ex. « 20 cl de crème fraîche »}.`,
    validate: (a) => {
      const item = text(a.item, MAX_LINE);
      return item.length < 2 ? null : { type: "shopping", item };
    },
  },
  step: {
    properties: { step: { type: "integer", minimum: 1 } },
    rule: () =>
      `"step" — ta réponse renvoie à une autre étape de la recette : {"type": "step", "step": son numéro ` +
      `(1 = première)}.`,
    validate: (a, ctx) => {
      const step = int(a.step, 1, ctx.stepCount);
      return step === null ? null : { type: "step", step };
    },
  },
  servings: {
    properties: { servings: { type: "integer", minimum: 1, maximum: MAX_SERVINGS } },
    rule: () =>
      `"servings" — la personne veut cuisiner pour un autre nombre de personnes : {"type": "servings", ` +
      `"servings": ce nombre} ; donne alors les quantités changées dans ta réponse.`,
    validate: (a) => {
      const servings = int(a.servings, 1, MAX_SERVINGS);
      return servings === null ? null : { type: "servings", servings };
    },
  },
  oven: {
    properties: {
      temperature_c: { type: "integer", minimum: OVEN_MIN_C, maximum: OVEN_MAX_C },
      preheat_seconds: { type: "integer", minimum: 60, maximum: MAX_PREHEAT_SECONDS },
    },
    rule: () =>
      `"oven" — ta réponse dit de préchauffer ou de régler le four : {"type": "oven", "temperature_c": ` +
      `température en °C, "preheat_seconds": durée du préchauffage en secondes (600 si rien de précis)}.`,
    validate: (a) => {
      const temperature = int(a.temperature_c, OVEN_MIN_C, OVEN_MAX_C);
      const preheat = int(a.preheat_seconds ?? 600, 60, MAX_PREHEAT_SECONDS);
      return temperature === null || preheat === null
        ? null
        : { type: "oven", temperature_c: temperature, preheat_seconds: preheat };
    },
  },
};

/** Schéma JSON de la liste `actions` limité aux types acceptés (liste vide imposée si aucun). */
export function actionsSchema(accepts: readonly ActionType[]): Record<string, unknown> {
  if (accepts.length === 0) return { type: "array", maxItems: 0, items: { type: "object" } };
  const variants = accepts.map((type) => ({
    type: "object",
    additionalProperties: false,
    required: ["type", ...Object.keys(SPECS[type].properties)],
    properties: { type: { type: "string", enum: [type] }, ...SPECS[type].properties },
  }));
  return {
    type: "array",
    maxItems: MAX_ACTIONS,
    items: variants.length === 1 ? variants[0] : { anyOf: variants },
  };
}

/** Consigne pour l'IA : format et règles de chaque type accepté, ou liste vide imposée. */
export function actionsPrompt(accepts: readonly ActionType[], lang: string): string {
  if (accepts.length === 0) return `"actions" est toujours une liste vide.`;
  return `"actions" : gestes proposés sous ta réponse, ${MAX_ACTIONS} au plus, dans l'ordre où ils servent, ` +
    `seulement parmi ces types :\n${accepts.map((t) => `- ${SPECS[t].rule(lang)}`).join("\n")}\n` +
    `Si aucun ne s'applique, "actions" est une liste vide.`;
}

/** Actions valides d'un type accepté, sans doublon (même type et mêmes valeurs), MAX_ACTIONS au plus. */
export function validateActions(
  raw: unknown,
  accepts: readonly ActionType[],
  ctx: ActionContext,
): Action[] {
  if (!Array.isArray(raw)) return [];
  const out: Action[] = [];
  const seen = new Set<string>();
  for (const item of raw) {
    if (typeof item !== "object" || item === null) continue;
    const type = (item as Record<string, unknown>).type;
    if (!accepts.includes(type as ActionType)) continue;
    const action = SPECS[type as ActionType].validate(item as Record<string, unknown>, ctx);
    if (!action) continue;
    // Deux minuteurs de même durée = doublon, même avec des libellés différents.
    const key = action.type === "timer" ? `timer:${action.seconds}` : JSON.stringify(action);
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(action);
    if (out.length === MAX_ACTIONS) break;
  }
  return out;
}
