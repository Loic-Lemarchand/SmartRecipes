// functions/parse-recipe/notes.ts
// Notes de la recette (demandé par Loïc le 2027-01-01) : conseils, astuces, variantes, conservation. Elles
// ne font pas partie des étapes. Mêmes intitulés que l'analyse sans IA (LocalRecipeTextParser, localParse.ts).

import { parseHTML } from "linkedom";
import { cleanLines } from "./html.ts";

const MAX_NOTES = 4000;
/** Rubrique d'une page : au-delà, ce n'est plus une note mais un article. */
const MAX_PAGE_NOTES = 2000;
const MAX_PAGE_BLOCKS = 12;

const TITLE = new RegExp(
  String.raw`^(?:notes?(?: de (?:la )?recette)?|remarques?|nota bene|nb|(?:recipe|chef'?s?|cook'?s?|expert) (?:tips?|notes?)|` +
    String.raw`tips?(?: (?:and|&) tricks)?|(?:petite?s? |mes |nos |les? |l')*(?:conseils?|astuces?)(?: (?:du|de la|de) [\p{L}' ]{2,20})?|` +
    String.raw`(?:trucs|conseils|astuces|notes) et (?:astuces|conseils)|bon à savoir|le petit plus)$`,
  "iu",
);
/** Ces intitulés apprennent quelque chose : ils restent devant la note. */
const SPEAKING_TITLE = /^(?:conservation|variantes?|variations?|storage|how to store)$/iu;
const INLINE = new RegExp(
  String.raw`^(?:notes?|n\.?b\.?|nota(?: bene)?|remarques?|` +
    String.raw`(?:petite?s?\s|mes\s|mon\s|notre\s|nos\s|les?\s|la\s|l')*(?:conseils?|astuces?)(?:\s(?:du|de|des)\s[\p{L}\s']{1,25})?|` +
    String.raw`(?:chef'?s?\s|cook'?s?\s|recipe\s|pro\s)?(?:tips?|notes?)|bon à savoir)\s*:\s*(.+)$`,
  "isu",
);
const SPEAKING_INLINE = /^(?:variantes?|variations?|conservation|storage)\s*:\s*\S/iu;
const RATING = /^\d(?:[.,]\d+)?\s*(?:\/|sur\b|étoile|star|★|\(|$)/iu;
const BULLET = /^(?:[-–—•*·▪●]+|\d{1,2}\s*[.)](?=\s))\s*/u;

const bareTitle = (text: string): string => text.replaceAll("’", "'").replace(/[^\p{L}\p{N}]+$/u, "").replace(/^[^\p{L}\p{N}]+/u, "").trim();

/** Rubrique qui ne contient que des notes : « Conseils », « Astuce du chef », « Conservation ». */
export function isNotesTitle(text: string): boolean {
  const title = bareTitle(text);
  return TITLE.test(title) || SPEAKING_TITLE.test(title);
}

const capitalize = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/** Texte de la note si [line] en est une (« Astuce : … »), sinon null. */
function inlineNote(line: string): string | null {
  const text = line.replaceAll("’", "'").replace(BULLET, "");
  if (SPEAKING_INLINE.test(text)) return line.replace(BULLET, "");
  const match = INLINE.exec(text);
  // Même longueur que l'original : l'apostrophe d'origine est gardée.
  return match ? capitalize(line.replace(BULLET, "").slice(text.length - match[1].length)) : null;
}

/** Une ligne par note, sans puce, intitulé inutile, doublon ni note en étoiles ; null s'il n'en reste pas. */
export function joinNotes(notes: string[]): string | null {
  const out: string[] = [];
  let title: string | null = null;
  for (const line of notes.flatMap((n) => n.split(/\r?\n/))) {
    const text = line.replace(/[^\S\n]+/g, " ").trim().replace(BULLET, "");
    if (!text) continue;
    if (isNotesTitle(text)) {
      title = SPEAKING_TITLE.test(bareTitle(text)) ? bareTitle(text) : null;
      continue;
    }
    const note = inlineNote(text) ?? text;
    if (RATING.test(note)) continue;
    const full = title ? `${title} : ${note}` : note;
    title = null;
    if (!out.includes(full)) out.push(full);
  }
  return out.join("\n").slice(0, MAX_NOTES).trim() || null;
}

/** Sépare les vraies étapes des conseils glissés parmi elles ; une recette garde au moins une étape. */
export function splitNotes<T>(items: T[], textOf: (item: T) => string): { steps: T[]; notes: string[] } {
  const steps = items.filter((i) => inlineNote(textOf(i)) === null);
  if (steps.length === 0) return { steps: items, notes: [] };
  return { steps, notes: items.map(textOf).filter((t) => inlineNote(t) !== null) };
}

/** Ce qui entoure la recette : menus, colonne, commentaires, recettes proposées. */
const AROUND = "aside, nav, header, footer, form, .comment, .comments, .comments-area, .comment-list, div[id*=comment], " +
  "section[id*=comment], .sidebar, .widget, .widget-area, [class*=related]";

/** Texte de la rubrique « Conseils », « Astuces »… d'une page qui ne présente qu'une recette. */
export function pageNotes(html: string): string[] {
  const document = parseHTML(html).document as unknown as Document;
  const out: string[] = [];
  for (const heading of document.querySelectorAll("h2, h3, h4, h5")) {
    const title = (heading.textContent ?? "").replace(/\s+/g, " ").trim();
    if (!isNotesTitle(title) || heading.closest(AROUND)) continue;
    const lines: string[] = [];
    let next = heading.nextElementSibling;
    for (let i = 0; next && i < MAX_PAGE_BLOCKS && !isSection(next); i++, next = next.nextElementSibling) {
      if (!/^(?:script|style|noscript|figure|img|button)$/i.test(next.tagName) && !isLinks(next)) lines.push(...cleanLines(next.innerHTML));
    }
    if (lines.join("").length <= MAX_PAGE_NOTES) out.push(title, ...lines);
  }
  return out;
}

const isSection = (el: Element) => /^h[1-6]$/i.test(el.tagName) || el.querySelector("h1, h2, h3, h4, h5, h6") !== null;

/** Surtout des liens : une liste d'articles « Nos astuces », pas une note. */
function isLinks(el: Element): boolean {
  const linked = [...el.querySelectorAll("a")].reduce((n, a) => n + (a.textContent ?? "").trim().length, 0);
  return linked * 2 > (el.textContent ?? "").trim().length;
}
