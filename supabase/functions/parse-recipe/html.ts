// functions/parse-recipe/html.ts
// Petites lectures de HTML communes (2026-12-22) : entités, balises restées dans un texte, quantités.

import { parseHTML } from "linkedom";

/** Entités HTML décodées (« l&rsquo;orange », « &frac12; »), sans interpréter les balises. */
export function decodeEntities(text: string): string {
  if (!/&#?\w+;/.test(text)) return text;
  const { document } = parseHTML(`<p>${text.replace(/</g, "&lt;")}</p>`);
  return (document as unknown as Document).querySelector("p")?.textContent ?? text;
}

/**
 * Texte d'un champ JSON-LD ou microdata, une ligne par paragraphe : les extensions y laissent souvent
 * des entités (parfois encodées deux fois) et des balises.
 */
export function cleanLines(value: string): string[] {
  return decodeEntities(decodeEntities(value))
    .replace(/<\/?(?:p|br|li|ol|ul|div|h[1-6])\b[^>]*>/gi, "\n")
    .replace(/<\/?[a-z][^>]*>/gi, "")
    .split(/[\r\n]+/)
    .map((line) => line.replace(/\s+/g, " ").trim())
    .filter(Boolean);
}

export const cleanText = (value: string): string => cleanLines(value).join(" ");

const NUMBER = String.raw`(?:\d+(?:[.,/]\d+)?(?:\s*[½⅓⅔¼¾⅛]|\s+\d+/\d+)?|[½⅓⅔¼¾⅛])`;
const UNIT = String.raw`(?:kg|mg|gr?|grammes?|ml|cl|dl|l|litres?|oz|lbs?|pounds?|cups?|tbsp|tsp|tablespoons?|teaspoons?|` +
  String.raw`c(?:uil(?:l[eè]res?)?)?\.?\s*(?:à\s*)?(?:soupe|café|thé|s|c)\.?|c[àa]?[sc]|` +
  String.raw`sachets?|paquets?|pincées?|gousses?|tranches?|feuilles?|brins?|bottes?|bouquets?|boîtes?|pots?|verres?|tasses?|` +
  String.raw`pièces?|cloves?|slices?|pinch(?:es)?|cans?)`;
/** Quantité seule : « 3 », « 2 à 3 », « 20 cl », « 2 cuil. à soupe ». */
export const QUANTITY = String.raw`${NUMBER}(?:\s*(?:à|-|–|to)\s*${NUMBER})?(?:\s*${UNIT})?`;

const NAME_FIRST = new RegExp(String.raw`^(\p{L}.*?)\s*(?::|\s[-–—])\s*(${QUANTITY})\.?$`, "iu");

/** « oranges – 3 » → « 3 oranges » : l'application cherche la quantité en tête de ligne. */
export function quantityFirst(line: string): string {
  const match = NAME_FIRST.exec(line);
  return match ? `${match[2]} ${match[1]}` : line.replace(/\s*(?::|\s[-–—])$/, "");
}
