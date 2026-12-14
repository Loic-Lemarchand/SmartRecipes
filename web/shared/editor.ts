// Éditeur de recette par lignes (W9), comme l'application (LineListEditing, RecipeDraftMapper) :
// une ligne par ingrédient ou par étape, un texte collé de plusieurs lignes devient plusieurs
// lignes (puces retirées, numéros des étapes retirés), une ligne « Pâte : » est un titre de section
// qui devient le groupe des ingrédients suivants. Une ligne inchangée garde l'ingrédient d'origine ;
// une ligne modifiée ou nouvelle est analysée (quantité, unité, nom) en gardant le texte saisi.
import type { IngredientDraft, StepDraft } from "./bounds.ts";
import { ingredientLine, type Lang, readIngredient } from "./ingredients.ts";
import { detectTimer } from "./kitchen.ts";
import { parseQuantity } from "./quantity.ts";

export interface EditorLine {
  text: string;
  /** Ingrédient ou étape d'origine (modification) : son identifiant est conservé. */
  sourceId: string | null;
  /** Clé d'affichage stable. */
  key: string;
}

let counter = 0;
const newKey = () => `l${++counter}-${Math.random().toString(36).slice(2, 8)}`;

export function line(text: string, sourceId: string | null = null): EditorLine {
  return { text, sourceId, key: newKey() };
}

/** Titre de section (« Pâte : ») : se termine par deux-points. */
export function isHeader(text: string): boolean {
  const t = text.trim();
  return t.length > 1 && t.endsWith(":");
}

const BULLET = /^[-–—•*·▪●]\s*/;
const NUMBERING = /^(?:(?:étape|etape|step)\s*)?\d{1,2}\s*[.)\-–:]\s+/i;

/** Découpe un texte saisi ou collé en lignes propres (vides ignorées). */
export function splitLines(raw: string, stripNumbering: boolean): string[] {
  return raw.split(/\r?\n/).map((l) => {
    let t = l.trim().replace(BULLET, "");
    if (stripNumbering) t = t.replace(NUMBERING, "");
    return t.trim();
  }).filter((t) => t !== "");
}

/** Ajoute en fin de liste les lignes de [raw]. */
export function addLines(lines: EditorLine[], raw: string, stripNumbering: boolean): EditorLine[] {
  return [...lines, ...splitLines(raw, stripNumbering).map((t) => line(t))];
}

/**
 * Modifie la ligne [index]. Un retour à la ligne (Entrée ou collage) la découpe : la première
 * partie garde l'identité de la ligne, les suivantes sont insérées après elle.
 */
export function updateLine(lines: EditorLine[], index: number, text: string, stripNumbering: boolean): EditorLine[] {
  if (index < 0 || index >= lines.length) return lines;
  if (!text.includes("\n")) return lines.map((l, i) => (i === index ? { ...l, text } : l));
  const parts = splitLines(text, stripNumbering);
  const head = { ...lines[index], text: parts[0] ?? "" };
  return [...lines.slice(0, index), head, ...parts.slice(1).map((t) => line(t)), ...lines.slice(index + 1)];
}

export function removeLine(lines: EditorLine[], index: number): EditorLine[] {
  return index >= 0 && index < lines.length ? lines.filter((_, i) => i !== index) : lines;
}

export function moveLine(lines: EditorLine[], from: number, to: number): EditorLine[] {
  if (from < 0 || from >= lines.length || to < 0 || to >= lines.length || from === to) return lines;
  const copy = [...lines];
  const [moved] = copy.splice(from, 1);
  copy.splice(to, 0, moved);
  return copy;
}

/** Lignes à enregistrer : sans les lignes vides (une ligne vidée est supprimée). */
export function cleaned(lines: EditorLine[]): EditorLine[] {
  return lines.map((l) => ({ ...l, text: l.text.trim() })).filter((l) => l.text !== "");
}

/**
 * Champ « ajouter ou coller » : tout ce qui précède le dernier retour à la ligne devient des
 * lignes, le reste attend dans le champ.
 */
export function takeInput(lines: EditorLine[], value: string, stripNumbering: boolean): [EditorLine[], string] {
  const cut = value.lastIndexOf("\n");
  if (cut < 0) return [lines, value];
  return [addLines(lines, value.slice(0, cut), stripNumbering), value.slice(cut + 1)];
}

// ---------------------------------------------------------------------------------------------
// Lignes ↔ ingrédients et étapes

export interface SourceIngredient extends IngredientDraft {
  id: string;
  position: number;
}

export interface SourceStep extends StepDraft {
  id: string;
  position: number;
}

/** Texte affiché : le texte saisi s'il porte la même quantité, sinon quantité + unité + nom. */
export function ingredientText(i: SourceIngredient, lang: Lang = "fr"): string {
  const original = i.original_text?.trim();
  if (original && parseQuantity(original).quantity === i.quantity) return original;
  return ingredientLine(readIngredient(i), { lang });
}

/** Ingrédients → lignes, avec un titre à chaque changement de section. */
export function ingredientLines(ingredients: SourceIngredient[], lang: Lang = "fr"): EditorLine[] {
  const out: EditorLine[] = [];
  let group: string | null = null;
  for (const i of [...ingredients].sort((a, b) => a.position - b.position)) {
    if (i.group_name !== null && i.group_name !== group) out.push(line(`${i.group_name}:`));
    group = i.group_name;
    out.push(line(ingredientText(i, lang), i.id));
  }
  return out;
}

export function stepLines(steps: SourceStep[]): EditorLine[] {
  return [...steps].sort((a, b) => a.position - b.position).map((s) => line(s.text, s.id));
}

/** Ingrédient prêt à enregistrer, avec l'identifiant à garder (null : nouveau). */
export interface EditedIngredient extends IngredientDraft {
  id: string | null;
}

export interface EditedStep extends StepDraft {
  id: string | null;
}

/** Ancienne saisie non analysée alors que son texte a une quantité. */
function needsParsing(i: SourceIngredient): boolean {
  return i.quantity === null && i.unit === null && !!i.original_text && parseQuantity(i.original_text).quantity !== null;
}

function parsed(text: string, id: string | null, group: string | null): EditedIngredient {
  const p = parseQuantity(text);
  return {
    id, group_name: group, quantity: p.quantity, quantity_max: p.quantityMax, unit: p.unit ?? p.customUnit,
    name: p.name.trim() ? p.name : text, note: p.note, original_text: text,
  };
}

/** Lignes → ingrédients (ordre des lignes, sections appliquées). */
export function linesToIngredients(lines: EditorLine[], originals: SourceIngredient[], lang: Lang = "fr"): EditedIngredient[] {
  const byId = new Map(originals.map((o) => [o.id, o]));
  let group: string | null = null;
  const out: EditedIngredient[] = [];
  for (const l of cleaned(lines)) {
    if (isHeader(l.text)) {
      group = l.text.slice(0, -1).trim() || null;
      continue;
    }
    const original = l.sourceId ? byId.get(l.sourceId) : undefined;
    if (original && ingredientText(original, lang) === l.text && original.group_name === group && !needsParsing(original)) {
      out.push({
        id: original.id, group_name: original.group_name, quantity: original.quantity, quantity_max: original.quantity_max,
        unit: original.unit, name: original.name, note: original.note, original_text: original.original_text,
      });
    } else {
      out.push(parsed(l.text, l.sourceId, group));
    }
  }
  return out;
}

/** Lignes → étapes ; un minuteur est détecté dans le texte (« cuire 20 min »). */
export function linesToSteps(lines: EditorLine[], originals: SourceStep[]): EditedStep[] {
  const byId = new Map(originals.map((o) => [o.id, o]));
  return cleaned(lines).filter((l) => !isHeader(l.text)).map((l) => {
    const original = l.sourceId ? byId.get(l.sourceId) : undefined;
    if (original && original.text === l.text) return { id: original.id, text: original.text, timer_seconds: original.timer_seconds };
    return { id: l.sourceId, text: l.text, timer_seconds: detectTimer(l.text) };
  });
}
