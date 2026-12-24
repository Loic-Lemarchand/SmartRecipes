// Analyse d'une ligne d'ingrédient (QuantityParser de l'application, design §10.4) : quantité en
// tête (décimaux, fractions, nombres en lettres fr/en, « demi », « douzaine », plages), unité du
// catalogue sur 1 à 4 mots, unité libre suivie d'un mot de liaison (« 3 pots de farine »),
// mentions non quantifiables (« selon le goût »). Testé dans quantity_test.ts avec les cas Kotlin.
import { isCustomUnit, lowerNoAccents, resolveUnit, type UnitCode } from "./ingredients.ts";

export interface ParsedQuantity {
  quantity: number | null;
  quantityMax: number | null;
  unit: UnitCode | null;
  name: string;
  note: string | null;
  /** Unité libre (« pots »), quand `unit` est nul. */
  customUnit: string | null;
}

const UNICODE_FRACTIONS: Record<string, number> = {
  "½": 0.5, "⅓": 1 / 3, "⅔": 2 / 3, "¼": 0.25, "¾": 0.75, "⅛": 0.125,
  "⅕": 0.2, "⅖": 0.4, "⅗": 0.6, "⅘": 0.8, "⅙": 1 / 6, "⅚": 5 / 6,
};

const WORD_NUMBERS: Record<string, number> = {
  un: 1, une: 1, deux: 2, trois: 3, quatre: 4, cinq: 5, six: 6, sept: 7, huit: 8, neuf: 9, dix: 10, onze: 11,
  douze: 12, a: 1, an: 1, one: 1, two: 2, three: 3, four: 4, five: 5, seven: 7, eight: 8, nine: 9, ten: 10,
  eleven: 11, twelve: 12, demi: 0.5, demie: 0.5, half: 0.5, douzaine: 12, dozen: 12,
};

const NON_QUANTIFIABLE = [
  "selon le gout", "selon votre gout", "a votre gout", "au gout", "to taste", "qs", "q s", "q.s.", "as needed",
  "as desired",
];

const RANGE_SEPARATOR = /^\s*(?:a|to|-|–|\/)\s*/;
/** Un ou deux mots suivis d'un mot de liaison : « pots de », « tasse à café de ». */
const CUSTOM_UNIT_LEAD = /^(\p{L}+(?: \p{L}+)?)\s+(?:de |d'|d’|of )/iu;
const LIAISON = /^(?:de la |d'|de l'|du |des |de |of the |of )/i;
const FRACTION_CHARS = Object.keys(UNICODE_FRACTIONS).join("");
const UNICODE_COMBO = new RegExp(`^(\\d+)?\\s*([${FRACTION_CHARS}])`);

const collapse = (s: string) => s.trim().replace(/\s+/g, " ");

export function leadingNumber(text: string): [number, number] | null {
  if (!text) return null;
  const combo = UNICODE_COMBO.exec(text);
  if (combo) return [(combo[1] ? Number(combo[1]) : 0) + UNICODE_FRACTIONS[combo[2]], combo[0].length];
  const mixed = /^(\d+)\s+(\d+)\s*\/\s*(\d+)/.exec(text);
  if (mixed && Number(mixed[3]) !== 0) return [Number(mixed[1]) + Number(mixed[2]) / Number(mixed[3]), mixed[0].length];
  const fraction = /^(\d+)\s*\/\s*(\d+)/.exec(text);
  if (fraction && Number(fraction[2]) !== 0) return [Number(fraction[1]) / Number(fraction[2]), fraction[0].length];
  const decimal = /^\d+(?:[.,]\d+)?/.exec(text);
  if (decimal) return [Number(decimal[0].replace(",", ".")), decimal[0].length];
  const word = /^\p{L}+/u.exec(text);
  if (word) {
    // « une douzaine » = 12, « deux douzaines » = 24.
    const dozen = /^(\p{L}+)\s+(douzaines?|dozen)/iu.exec(text);
    if (dozen) return [(WORD_NUMBERS[lowerNoAccents(dozen[1])] ?? 1) * 12, dozen[0].length];
    const value = WORD_NUMBERS[lowerNoAccents(word[0])];
    if (value !== undefined) return [value, word[0].length];
  }
  return null;
}

function extractUnit(text: string): [UnitCode | null, string] {
  const tokens = text.split(" ").filter((t) => t.trim() !== "");
  for (let count = Math.min(4, tokens.length); count >= 1; count--) {
    const unit = resolveUnit(tokens.slice(0, count).join(" "));
    if (unit) return [unit, tokens.slice(count).join(" ")];
  }
  return [null, text];
}

function customUnit(text: string): [string, string] | null {
  const match = CUSTOM_UNIT_LEAD.exec(text);
  if (!match) return null;
  const word = match[1];
  const unit = [word, word.split(" ")[0]].find((c) => isCustomUnit(c));
  if (!unit) return null;
  return [unit.toLowerCase(), text.slice(unit.length).trimStart()];
}

function cleanName(text: string): string {
  let name = collapse(text);
  let previous: string;
  do {
    previous = name;
    name = name.replace(LIAISON, "").trimStart();
  } while (name !== previous);
  return name;
}

/** Quantité, unité et nom d'une ligne d'ingrédient. */
export function parseQuantity(raw: string): ParsedQuantity {
  const trimmed = collapse(raw);
  const none = { quantity: null, quantityMax: null, unit: null, customUnit: null };
  if (!trimmed) return { ...none, name: "", note: null };
  const normalized = lowerNoAccents(trimmed);
  if (NON_QUANTIFIABLE.some((n) => normalized.includes(n))) return { ...none, name: cleanName(trimmed), note: trimmed };

  let rest = trimmed;
  let quantity: number | null = null;
  let quantityMax: number | null = null;
  const first = leadingNumber(rest);
  if (first) {
    quantity = first[0];
    rest = rest.slice(first[1]).trimStart();
    // Plage : séparateur suivi d'un second nombre (« 2 à 3 »).
    const sep = RANGE_SEPARATOR.exec(lowerNoAccents(rest));
    if (sep) {
      const after = rest.slice(sep[0].length).trimStart();
      const second = leadingNumber(after);
      if (second) {
        quantityMax = second[0];
        rest = after.slice(second[1]).trimStart();
      }
    }
  }
  rest = rest.replace(LIAISON, "").trimStart();
  const [unit, afterUnit] = extractUnit(rest);
  if (unit === null && quantity !== null) {
    const custom = customUnit(afterUnit);
    if (custom) return { quantity, quantityMax, unit: null, name: cleanName(custom[1]), note: null, customUnit: custom[0] };
  }
  return { quantity, quantityMax, unit, name: cleanName(afterUnit), note: null, customUnit: null };
}
