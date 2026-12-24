// functions/parse-recipe/text.ts
// Page HTML → texte pour l'IA, une ligne par ligne affichée (2026-12-22). Tout mettre bout à bout
// décalait les quantités : « oranges – 3 » suivi de « porto – 2 cuil. à soupe » devenait
// « oranges – 3 porto – 2 cuil. à soupe », lu « 3 porto ».

import { parseHTML } from "linkedom";
import { decodeEntities, QUANTITY } from "./html.ts";

const HIDDEN = /<!--[\s\S]*?-->|<(script|style|noscript)\b[\s\S]*?<\/\1>/gi;
/** Puce ou ligne de tableau sans autre puce ni ligne à l'intérieur. */
const ITEM = /<(li|tr)\b[^>]*>((?:(?!<\/?(?:li|tr|ul|ol|table)\b)[\s\S])*)<\/\1>/gi;
const CELL = /<\/t[dh]>\s*(?=<t[dh]\b)/gi;
const BLOCK =
  /<\/?(?:address|article|aside|blockquote|br|dd|div|dl|dt|figcaption|figure|footer|form|h[1-6]|header|hr|li|main|nav|ol|p|pre|section|table|tbody|tfoot|thead|tr|ul)\b[^>]*>/gi;

/** Liste de définitions : <dt>poireaux</dt><dd>4</dd>. */
const TERM = /<dt\b[^>]*>((?:(?!<\/?d[tdl]\b)[\s\S])*)<\/dt>\s*<dd\b[^>]*>((?:(?!<\/?d[tdl]\b)[\s\S])*)<\/dd>/gi;
const LONE_QUANTITY = new RegExp(`^${QUANTITY}$`, "i");
/** Un bloc qui ne contient qu'une quantité, sinon la page n'est pas relue. */
const QUANTITY_BLOCK = new RegExp(String.raw`<(?:div|p)\b[^>]*>(?:\s*<[^>]+>){0,5}\s*${QUANTITY}(?:\s*<[^>]+>){0,5}\s*</(?:div|p)>`, "i");
/** Au-delà, le bloc parent n'est plus la ligne d'un seul ingrédient. */
const MAX_ROW = 150;

const bare = (html: string) => html.replace(/<[^>]+>/g, " ").replace(/&nbsp;/g, " ").replace(/\s+/g, " ").trim();

/**
 * Grille sans liste, `<div><div>20 cl</div><div>crème</div></div>` : la quantité et le nom, seuls dans
 * leur bloc, sont réunis en une puce. Sinon l'IA lit une suite de lignes et peut décaler les quantités.
 */
function pairBlocks(html: string): string {
  if (!QUANTITY_BLOCK.test(html)) return html;
  const document = parseHTML(html).document as unknown as Document;
  const textOf = (el: Element) => bare(el.innerHTML);
  const isQuantity = (el: Element) => LONE_QUANTITY.test(textOf(el));
  // Parents déjà écartés : une page de milliers de blocs n'est pas relue à chacun d'eux.
  const refused = new Set<Element>();
  for (const block of [...document.querySelectorAll("div, p")].filter(isQuantity)) {
    let row = block.parentElement;
    while (row && !refused.has(row) && textOf(row) === textOf(block)) row = row.parentElement;
    if (!row || refused.has(row)) continue;
    const text = textOf(row);
    // Plusieurs quantités dans le même parent : on ne sait pas laquelle va avec quel nom.
    const alone = () => [...row.querySelectorAll("div, p")].filter((el) => isQuantity(el) && !isQuantity(el.parentElement!)).length === 1;
    if (!/^(div|section|article|a|label)$/i.test(row.tagName) || text.length > MAX_ROW || !alone()) {
      refused.add(row);
      continue;
    }
    const item = document.createElement("li");
    item.innerHTML = text;
    row.replaceWith(item);
  }
  return document.toString();
}

/**
 * Texte lisible : un titre, un paragraphe, une puce (« - … ») ou une ligne de tableau (« a | b »)
 * par ligne. Le nom et la quantité d'une même puce restent ensemble, même dans deux blocs.
 */
export function plainText(html: string): string {
  const text = pairBlocks(html.replace(HIDDEN, " ").replace(/\s+/g, " "))
    .replace(TERM, (all, term: string, value: string) => LONE_QUANTITY.test(bare(value)) ? `<li>${term} : ${value}</li>` : all)
    .replace(ITEM, (_all, tag: string, inner: string) => {
      const row = inner.replace(CELL, " | ").replace(/<[^>]+>/g, " ");
      return `\n${tag.toLowerCase() === "li" ? "- " : ""}${row}\n`;
    })
    .replace(BLOCK, "\n")
    .replace(/<[^>]+>/g, " ");
  return decodeEntities(text)
    .split("\n")
    .map((line) => line.replace(/\s+/g, " ").trim())
    .filter((line) => line !== "" && line !== "-")
    .join("\n");
}
