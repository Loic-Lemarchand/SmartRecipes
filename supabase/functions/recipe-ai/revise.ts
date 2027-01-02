// functions/recipe-ai/revise.ts
// Atelier de la recette (demandé par Loïc le 2026-12-31, Faitout Premium) : l'utilisateur discute de sa
// recette ; l'IA donne son avis ou propose des changements, que l'application montre avant d'enregistrer.
//
// L'IA ne renvoie jamais la recette entière, seulement les lignes à changer : une ligne oubliée reste
// donc telle quelle au lieu de disparaître. Une proposition dont un seul changement est impossible est
// refusée en entier (jamais appliquée à moitié). Contrat : docs/contrat-ia.md.

import type { Validation } from "../_shared/gemini.ts";

export const MAX_CHANGES = 60;
export const MAX_REVISE_ANSWER = 1200;
export const MAX_SUGGESTIONS = 3;
const MAX_SUGGESTION = 60;
const MAX_INGREDIENT = 300;
const MAX_STEP = 2000;
const MAX_TITLE = 200;
const MAX_MINUTES = 10_080;
const MAX_SERVINGS = 100;

const TARGETS = ["ingredient", "step"] as const;
const OPS = ["edit", "add", "remove"] as const;

/**
 * Changement d'une ligne. [n] : numéro dans la recette reçue (1 = première) ; pour « add », la ligne
 * après laquelle insérer (0 = au début). [text] : ligne complète, vide pour « remove ».
 */
export interface LineChange {
  target: typeof TARGETS[number];
  op: typeof OPS[number];
  n: number;
  text: string;
}

/** Proposition ; un champ nul ne change pas. [servings] : l'application recalcule les quantités. */
export interface Proposal {
  title: string | null;
  servings: number | null;
  prep_min: number | null;
  cook_min: number | null;
  changes: LineChange[];
}

export interface Revision {
  answer: string;
  /** Nul : simple avis ou réponse, rien à changer. */
  proposal: Proposal | null;
  /** Demandes que l'utilisateur peut envoyer d'un geste ensuite. */
  suggestions: string[];
}

export const REVISE_SCHEMA = {
  type: "object",
  additionalProperties: false,
  required: ["answer", "proposal", "suggestions"],
  properties: {
    answer: { type: "string", minLength: 1, maxLength: MAX_REVISE_ANSWER },
    proposal: {
      type: ["object", "null"],
      additionalProperties: false,
      required: ["title", "servings", "prep_min", "cook_min", "changes"],
      properties: {
        title: { type: ["string", "null"], maxLength: MAX_TITLE },
        servings: { type: ["integer", "null"], minimum: 1, maximum: MAX_SERVINGS },
        prep_min: { type: ["integer", "null"], minimum: 0, maximum: MAX_MINUTES },
        cook_min: { type: ["integer", "null"], minimum: 0, maximum: MAX_MINUTES },
        changes: {
          type: "array",
          maxItems: MAX_CHANGES,
          items: {
            type: "object",
            additionalProperties: false,
            required: ["target", "op", "n", "text"],
            properties: {
              target: { type: "string", enum: TARGETS },
              op: { type: "string", enum: OPS },
              n: { type: "integer", minimum: 0 },
              text: { type: "string", maxLength: MAX_STEP },
            },
          },
        },
      },
    },
    suggestions: {
      type: "array",
      maxItems: MAX_SUGGESTIONS,
      items: { type: "string", minLength: 2, maxLength: MAX_SUGGESTION },
    },
  },
} as const;

/** Consigne ; [recipe], [history] : blocs déjà mis en forme (tasks.ts), [dataRule] : ce sont des données. */
export function revisePrompt(
  p: { message: string; language: string; recipe: string; history: string; times: string; dataRule: string },
): string {
  return `Tu es un cuisinier expérimenté qui aide quelqu'un à améliorer SA recette en discutant. ${p.dataRule}\n` +
    `Réponds en ${p.language}, en JSON {"answer", "proposal", "suggestions"}.\n\n` +
    `"answer" : texte simple, sans Markdown.\n` +
    `- Si on te demande un avis : dis franchement ce qui marche et ce qui cloche (proportions, assaisonnement, ` +
    `cuisson, ordre des étapes, étape floue, ingrédient de la liste jamais utilisé ou absent de la liste), 5 points ` +
    `au plus, un par ligne commençant par « • », chacun avec la correction concrète. Une bonne recette mérite ` +
    `qu'on le dise : n'invente pas de défaut.\n` +
    `- Si on te demande un changement : 3 phrases au plus, ce que tu proposes et ce que cela change au goût ou à la ` +
    `texture. Rien n'est encore enregistré : écris « je propose », jamais « j'ai modifié ».\n` +
    `- Demande impossible à satisfaire sans préciser : pose une question courte. Demande sans rapport avec la ` +
    `cuisine : dis que tu ne peux aider que pour la recette.\n` +
    `- Allergie ou régime strict : signale les produits dont l'étiquette est à vérifier, sans rien garantir.\n\n` +
    `"proposal" : null pour un avis, une question ou une réponse sans changement demandé. Sinon un objet :\n` +
    `- "title", "servings", "prep_min", "cook_min" : la nouvelle valeur, ou null si elle ne change pas. Ne change ` +
    `le titre que s'il devient faux (« Quiche lorraine » sans lardons).\n` +
    `- "changes" : SEULEMENT les lignes à changer ; toute ligne absente reste identique. Chaque changement : ` +
    `{"target": "ingredient" ou "step", "op": "edit", "add" ou "remove", "n", "text"}. "n" est le numéro de la ` +
    `ligne dans la recette ci-dessous (1 = première), sans tenir compte de tes autres changements ; pour "add", ` +
    `la ligne APRÈS laquelle insérer (0 = au début). "text" : la ligne complète et définitive (« 80 g d'huile ` +
    `neutre », ou tout le texte de l'étape), sans numéro devant ; vide pour "remove". Une même ligne n'est ` +
    `changée qu'une fois.\n` +
    `- Reste cohérent : si un ingrédient change, réécris chaque étape qui le nomme, avec le geste, la cuisson et la ` +
    `quantité adaptés ; un ingrédient ajouté doit servir dans une étape. Garde le style de la recette et ne ` +
    `touche pas à ce qu'on ne t'a pas demandé.\n` +
    `- "servings" : seulement si l'on veut cuisiner pour un autre nombre de personnes. L'application recalcule ` +
    `alors elle-même toutes les quantités : ne réécris pas les lignes pour cela.\n\n` +
    `"suggestions" : de 0 à ${MAX_SUGGESTIONS} demandes utiles pour CETTE recette, que la personne pourrait ` +
    `t'envoyer ensuite, à l'impératif, ${MAX_SUGGESTION} caractères au plus (« Réduis le sucre à 120 g »). Après un ` +
    `avis, ce sont tes corrections les plus importantes.\n${p.history}\n` +
    `${p.recipe}\n${p.times}\n\nMessage : <message>${p.message}</message>`;
}

const oneLine = (v: unknown, max: number): string => typeof v === "string" ? v.replace(/\s+/g, " ").trim().slice(0, max) : "";

/** Entier dans les bornes ; null s'il est absent ou égal à [current] ; undefined s'il est impossible. */
function changedInt(v: unknown, min: number, max: number, current?: number): number | null | undefined {
  if (v === null || v === undefined) return null;
  if (typeof v !== "number" || !Number.isFinite(v)) return undefined;
  const n = Math.round(v);
  if (n < min || n > max) return undefined;
  return n === current ? null : n;
}

export interface RevisedRecipe {
  title: string;
  ingredients: string[];
  steps: string[];
  servings?: number;
  prep_min?: number;
  cook_min?: number;
}

/** Changements vérifiés, ou la raison du refus (un seul impossible refuse la proposition). */
function checkChanges(raw: unknown, recipe: RevisedRecipe): LineChange[] | string {
  if (!Array.isArray(raw)) return "schema_changes";
  if (raw.length > MAX_CHANGES) return "schema_changes_count";
  const out: LineChange[] = [];
  const touched = new Set<string>();
  for (const item of raw) {
    const c = (item ?? {}) as Record<string, unknown>;
    const target = TARGETS.find((t) => t === c.target);
    const op = OPS.find((o) => o === c.op);
    if (!target || !op) return "schema_change_type";
    const lines = target === "ingredient" ? recipe.ingredients : recipe.steps;
    const n = c.n;
    if (typeof n !== "number" || !Number.isInteger(n) || n < (op === "add" ? 0 : 1) || n > lines.length) {
      return "schema_change_n";
    }
    const text = op === "remove" ? "" : oneLine(c.text, target === "ingredient" ? MAX_INGREDIENT : MAX_STEP);
    if (op !== "remove" && text.length < 2) return "schema_change_text";
    if (op !== "add") {
      if (touched.has(`${target}:${n}`)) return "schema_change_twice";
      touched.add(`${target}:${n}`);
    }
    // Ligne recopiée sans changement : rien à montrer.
    if (op === "edit" && text === oneLine(lines[n - 1], MAX_STEP)) continue;
    out.push({ target, op, n, text });
  }
  for (const target of TARGETS) {
    const before = target === "ingredient" ? recipe.ingredients.length : recipe.steps.length;
    const count = (op: string) => out.filter((c) => c.target === target && c.op === op).length;
    if (before > 0 && before - count("remove") + count("add") === 0) return "schema_empty_recipe";
  }
  return out;
}

export function validateRevise(recipe: RevisedRecipe) {
  return (raw: unknown): Validation<Revision> => {
    // deno-lint-ignore no-explicit-any
    const r = raw as any;
    // Retours à la ligne gardés : un avis est une liste de points.
    const answer = typeof r?.answer === "string" ? r.answer.trim().slice(0, MAX_REVISE_ANSWER) : "";
    if (!answer) return { ok: false, reason: "schema_answer" };
    const suggestions: string[] = Array.isArray(r.suggestions)
      ? [...new Set<string>(r.suggestions.map((s: unknown) => oneLine(s, MAX_SUGGESTION + 1)))]
        .filter((s) => s.length >= 2 && s.length <= MAX_SUGGESTION).slice(0, MAX_SUGGESTIONS)
      : [];
    const p = r.proposal;
    if (p === null || p === undefined) return { ok: true, value: { answer, proposal: null, suggestions } };
    if (typeof p !== "object") return { ok: false, reason: "schema_proposal" };

    const changes = checkChanges(p.changes ?? [], recipe);
    if (typeof changes === "string") return { ok: false, reason: changes };
    const servings = changedInt(p.servings, 1, MAX_SERVINGS, recipe.servings);
    const prep = changedInt(p.prep_min, 0, MAX_MINUTES, recipe.prep_min);
    const cook = changedInt(p.cook_min, 0, MAX_MINUTES, recipe.cook_min);
    if (servings === undefined || prep === undefined || cook === undefined) return { ok: false, reason: "schema_number" };
    const title = oneLine(p.title, MAX_TITLE);
    const proposal: Proposal = {
      title: title && title !== recipe.title ? title : null,
      servings,
      prep_min: prep,
      cook_min: cook,
      changes,
    };
    const empty = !proposal.title && servings === null && prep === null && cook === null && changes.length === 0;
    return { ok: true, value: { answer, proposal: empty ? null : proposal, suggestions } };
  };
}
