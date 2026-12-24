// Règles des ingrédients reprises de l'application (module shared, Kotlin) pour que le site écrive et
// affiche exactement comme elle (site-web.md §3) : nom normalisé (IngredientNameNormalizer), unités
// (UnitCatalog), quantités affichées (QuantityFormatter) et rayons (AisleClassifier). Les tests
// (ingredients_test.ts) reprennent les cas des tests Kotlin.

export type Lang = "fr" | "en";
export type UnitSystem = "METRIC" | "IMPERIAL";
type Dimension = "MASS" | "VOLUME" | "COUNT";

/** Unités canoniques (UnitCode) : grandeur et facteur vers la base (g, ml). */
export const UNITS = {
  G: ["MASS", 1], KG: ["MASS", 1000], MG: ["MASS", 0.001], OZ: ["MASS", 28.3495], LB: ["MASS", 453.592],
  ML: ["VOLUME", 1], CL: ["VOLUME", 10], DL: ["VOLUME", 100], L: ["VOLUME", 1000], TSP: ["VOLUME", 5],
  TBSP: ["VOLUME", 15], CUP: ["VOLUME", 240], FL_OZ: ["VOLUME", 29.5735],
  PIECE: ["COUNT", 1], CLOVE: ["COUNT", 1], SLICE: ["COUNT", 1], PACKET: ["COUNT", 1], BUNCH: ["COUNT", 1],
  CAN: ["COUNT", 1], PINCH: ["COUNT", 1],
} as const satisfies Record<string, readonly [Dimension, number]>;
export type UnitCode = keyof typeof UNITS;

export function isUnitCode(value: string | null | undefined): value is UnitCode {
  return !!value && Object.hasOwn(UNITS, value);
}

// ---------------------------------------------------------------------------------------------
// Texte

const PUNCTUATION = /[.,;:()[\]{}'"/\\]/g;
const WHITESPACE = /\s+/;

/** Minuscules et sans accents (TextNormalization.lowerNoAccents). */
export function lowerNoAccents(input: string): string {
  return input.toLowerCase().normalize("NFD").replace(/\p{Mn}+/gu, "");
}

// ---------------------------------------------------------------------------------------------
// Nom normalisé (IngredientNameNormalizer)

const LEADING_WORDS = new Set(["de", "d", "du", "des", "la", "le", "les", "of", "the"]);
const PLURAL_EXCEPTIONS = new Set([
  "riz", "noix", "anchois", "jus", "pois", "ananas", "brebis", "souris", "cours",
  "paris", "frais", "doux", "sans", "tous", "gras", "gros", "epais", "vieux", "roux", "mais", "radis",
  "panais", "cassis", "anis", "couscous", "houmous", "chips", "pays", "salsifis", "perdrix",
]);
const LEGACY: Record<string, string> = {
  pari: "paris", frai: "frais", dou: "doux", tou: "tous", gra: "gras", gro: "gros", epai: "epais",
  vieu: "vieux", rou: "roux", radi: "radis", panai: "panais", cassi: "cassis", ani: "anis",
  couscou: "couscous", houmou: "houmous", salsifi: "salsifis", perdri: "perdrix",
};

function singularize(word: string): string {
  if (Object.hasOwn(LEGACY, word)) return LEGACY[word];
  if (PLURAL_EXCEPTIONS.has(word) || word.length <= 3) return word;
  return word.endsWith("s") || word.endsWith("x") ? word.slice(0, -1) : word;
}

/** Clé d'un ingrédient (colonne `normalized_name`, clé de fusion de la liste de courses). */
export function normalizeIngredientName(raw: string): string {
  const tokens = lowerNoAccents(raw).replace(PUNCTUATION, " ").split(WHITESPACE).filter((t) => t.trim() !== "");
  if (tokens.length === 0) return "";
  let index = 0;
  while (index < tokens.length && LEADING_WORDS.has(tokens[index])) index++;
  const kept = index >= tokens.length ? [tokens[tokens.length - 1]] : tokens.slice(index);
  return kept.map(singularize).join(" ");
}

/** Répare une clé stockée par une ancienne version (IngredientNameNormalizer.repair). */
export function repairIngredientKey(stored: string): string {
  return stored === "" ? stored : stored.split(" ").map((w) => (Object.hasOwn(LEGACY, w) ? LEGACY[w] : w)).join(" ");
}

// ---------------------------------------------------------------------------------------------
// Unités (UnitCatalog)

function unitKey(raw: string): string {
  return lowerNoAccents(raw).replace(PUNCTUATION, " ").replace(/\s+/g, " ").trim();
}

const SYNONYMS: Record<string, UnitCode> = {};
const synonyms = (code: UnitCode, ...words: string[]) => words.forEach((w) => (SYNONYMS[w] = code));
synonyms("G", "g", "gr", "gramme", "grammes", "gram", "grams");
synonyms("KG", "kg", "kilo", "kilos", "kilogramme", "kilogrammes", "kilogram", "kilograms");
synonyms("MG", "mg", "milligramme", "milligrammes", "milligram", "milligrams");
synonyms("OZ", "oz", "once", "onces", "ounce", "ounces");
synonyms("LB", "lb", "lbs", "livre", "livres", "pound", "pounds");
synonyms("ML", "ml", "millilitre", "millilitres", "milliliter", "milliliters");
synonyms("CL", "cl", "centilitre", "centilitres");
synonyms("DL", "dl", "decilitre", "decilitres", "deciliter", "deciliters");
synonyms("L", "l", "litre", "litres", "liter", "liters");
synonyms(
  "TSP", "c a c", "cc", "cuillere a cafe", "cuilleres a cafe", "cuillere cafe", "tsp", "teaspoon", "teaspoons",
  "cuillere a the", "cuilleres a the", "c a cafe", "cuil a cafe", "cuil a c", "cuill a cafe", "cuill a c", "c cafe", "cac",
);
synonyms(
  "TBSP", "c a s", "cs", "cuillere a soupe", "cuilleres a soupe", "cuillere soupe", "tbsp", "tablespoon",
  "tablespoons", "cuillere a table", "cuilleres a table", "c a soupe", "cuil a soupe", "cuil a s", "cuill a soupe",
  "cuill a s", "c soupe", "cas",
);
synonyms("CUP", "tasse", "tasses", "cup", "cups");
synonyms("FL_OZ", "fl oz", "floz", "fluid ounce", "fluid ounces", "once liquide", "onces liquides");
synonyms("PIECE", "piece", "pieces", "unite", "unites", "unit", "units");
synonyms("CLOVE", "gousse", "gousses", "clove", "cloves");
synonyms("SLICE", "tranche", "tranches", "slice", "slices");
synonyms("PACKET", "sachet", "sachets", "packet", "packets", "sachet de");
synonyms("BUNCH", "botte", "bottes", "bunch", "bunches");
synonyms("CAN", "boite", "boites", "can", "cans");
synonyms("PINCH", "pincee", "pincees", "pinch", "pinches");

const CUSTOM_UNITS = new Set(
  [
    "pot", "pots", "verre", "verres", "bol", "bols", "tasse a cafe", "poignee", "poignees",
    "filet", "filets", "brin", "brins", "morceau", "morceaux", "feuille", "feuilles",
    "barquette", "barquettes", "paquet", "paquets", "cube", "cubes", "noisette", "noisettes",
    "baton", "batons", "tablette", "tablettes", "rouleau", "rouleaux", "carre", "carres",
    "boule", "boules", "branche", "branches", "tige", "tiges", "louche", "louches",
    "cuillere", "cuilleres", "quartier", "quartiers", "rondelle", "rondelles", "bocal", "bocaux",
    "brique", "briques", "gobelet", "gobelets", "mug", "mugs", "glass", "glasses",
    "handful", "handfuls", "sprig", "sprigs", "stick", "sticks", "jar", "jars", "bowl", "bowls",
    "bouquet", "bouquets",
  ].map(unitKey),
);

/** Unité écrite (« c. à s. », « grammes ») → code, ou null si inconnue. */
export function resolveUnit(raw: string | null | undefined): UnitCode | null {
  if (!raw || !raw.trim()) return null;
  return SYNONYMS[unitKey(raw)] ?? null;
}

/** Vrai pour une unité libre connue (« pots », « poignée »). */
export function isCustomUnit(raw: string | null | undefined): boolean {
  return !!raw && !!raw.trim() && CUSTOM_UNITS.has(unitKey(raw));
}

/** Colonne `unit` → code, ou unité libre (« pots »). */
export function readUnit(stored: string | null | undefined): { unit: UnitCode | null; custom: string | null } {
  if (isUnitCode(stored)) return { unit: stored, custom: null };
  const custom = stored?.trim() ? stored.trim() : null;
  return { unit: null, custom };
}

// ---------------------------------------------------------------------------------------------
// Affichage des quantités (QuantityFormatter)

const EIGHTHS = ["", "⅛", "¼", "⅜", "½", "⅝", "¾", "⅞"];
const WORD_UNITS = new Set<UnitCode>(["CUP", "CLOVE", "SLICE", "PACKET", "BUNCH", "CAN", "PINCH"]);
const FRENCH_LABELS: Record<UnitCode, string> = {
  G: "g", KG: "kg", MG: "mg", OZ: "oz", LB: "lb", ML: "ml", CL: "cl", DL: "dl", L: "l",
  TSP: "c. à c.", TBSP: "c. à s.", CUP: "tasse", FL_OZ: "fl oz", PIECE: "", CLOVE: "gousse",
  SLICE: "tranche", PACKET: "sachet", BUNCH: "botte", CAN: "boîte", PINCH: "pincée",
};
const ENGLISH_LABELS: Partial<Record<UnitCode, [string, string]>> = {
  TSP: ["tsp", "tsp"], TBSP: ["tbsp", "tbsp"], CUP: ["cup", "cups"], CLOVE: ["clove", "cloves"],
  SLICE: ["slice", "slices"], PACKET: ["packet", "packets"], BUNCH: ["bunch", "bunches"], CAN: ["can", "cans"],
  PINCH: ["pinch", "pinches"],
};
const QUARTER_FLOOR = 0.25;
const PLAIN_HALVES_LIMIT = 10;

/** Libellé d'une unité dans un menu (« c. à s. », « gousse », « pièce »). */
export function unitLabel(unit: UnitCode, lang: Lang, value = 1): string {
  if (lang === "en") {
    const pair = ENGLISH_LABELS[unit];
    if (pair) return value >= 2 ? pair[1] : pair[0];
    return FRENCH_LABELS[unit];
  }
  const label = FRENCH_LABELS[unit];
  return value >= 2 && WORD_UNITS.has(unit) ? label + "s" : label;
}

function decimal(value: number, lang: Lang): string {
  const whole = Math.round(value);
  if (Math.abs(value - whole) < 1e-9) return String(whole);
  const text = value.toFixed(1);
  return lang === "fr" ? text.replace(".", ",") : text;
}

function roundMetric(value: number, lang: Lang): string {
  if (value < 10) return decimal(Math.round(value * 10) / 10, lang);
  if (value < 100) return String(Math.round(value));
  return String(Math.round(value / 5) * 5);
}

function half(value: number): string {
  const halves = Math.round(value * 2);
  const whole = Math.trunc(halves / 2);
  if (halves % 2 === 0) return String(whole);
  return whole === 0 ? "½" : `${whole} ½`;
}

function imperialNumber(value: number): string {
  const eighths = Math.round(value * 8);
  const whole = Math.trunc(eighths / 8);
  const rest = eighths % 8;
  if (rest === 0) return String(whole);
  return whole === 0 ? EIGHTHS[rest] : `${whole} ${EIGHTHS[rest]}`;
}

function plainNumber(value: number, system: UnitSystem, lang: Lang): string {
  if (system === "IMPERIAL") return imperialNumber(value);
  if (value >= PLAIN_HALVES_LIMIT) return roundMetric(value, lang);
  if (value > 0 && value < QUARTER_FLOOR) return "¼";
  return half(value);
}

/** Accorde une unité libre (« pot » → « pots » à partir de 2). */
export function agreeUnit(unit: string, value: number, lang: Lang): string {
  if (lang === "en") {
    if (value >= 2 && !unit.endsWith("s")) {
      return unit.endsWith("ch") || unit.endsWith("sh") || unit.endsWith("x") ? unit + "es" : unit + "s";
    }
    if (value < 2 && unit.endsWith("s") && isCustomUnit(unit.slice(0, -1))) return unit.slice(0, -1);
    return unit;
  }
  const plural = unit.endsWith("s") || unit.endsWith("x");
  if (value >= 2 && !plural) {
    if (unit.endsWith("al")) return unit.slice(0, -2) + "aux";
    return unit.endsWith("eau") ? unit + "x" : unit + "s";
  }
  if (value < 2 && plural && isCustomUnit(unit)) {
    if (unit.endsWith("eaux")) return unit.slice(0, -1);
    if (unit.endsWith("aux")) return unit.slice(0, -3) + "al";
    if (unit.endsWith("s") && isCustomUnit(unit.slice(0, -1))) return unit.slice(0, -1);
  }
  return unit;
}

export interface QuantityOptions {
  system?: UnitSystem;
  lang?: Lang;
  recipeServings?: number | null;
  requestedServings?: number | null;
  customUnit?: string | null;
}

/** Quantité affichée (« 1,5 kg », « 2 gousses », « ½ ») ; la valeur stockée ne change jamais. */
export function formatQuantity(quantity: number | null | undefined, unit: UnitCode | null, o: QuantityOptions = {}): string {
  if (quantity === null || quantity === undefined) return "";
  const system = o.system ?? "METRIC";
  const lang = o.lang ?? "fr";
  const factor = o.recipeServings && o.requestedServings && o.recipeServings > 0
    ? o.requestedServings / o.recipeServings
    : 1;
  const scaled = quantity * factor;
  if (unit === null) {
    const number = plainNumber(scaled, system, lang);
    const custom = o.customUnit?.trim();
    return custom ? `${number} ${agreeUnit(custom, scaled, lang)}` : number;
  }
  const dimension = UNITS[unit][0];
  if (dimension === "COUNT") {
    const number = scaled > 0 && scaled < QUARTER_FLOOR ? "¼" : half(scaled);
    return `${number} ${unitLabel(unit, lang, Math.round(scaled * 2) / 2)}`.trim();
  }
  if (system === "IMPERIAL") return `${imperialNumber(scaled)} ${unitLabel(unit, lang, scaled)}`.trim();
  let shown = scaled;
  let shownUnit: UnitCode = unit;
  if (unit === "G" && scaled >= 1000) [shown, shownUnit] = [scaled / 1000, "KG"];
  if (unit === "ML" && scaled >= 1000) [shown, shownUnit] = [scaled / 1000, "L"];
  return `${roundMetric(shown, lang)} ${unitLabel(shownUnit, lang, shown)}`.trim();
}

// ---------------------------------------------------------------------------------------------
// Rayons (AisleClassifier)

export const AISLES = [
  "PRODUCE", "MEAT_FISH", "DAIRY", "BAKERY", "GROCERY", "SPICES", "FROZEN", "DRINKS", "HOUSEHOLD", "OTHER",
] as const;
export type Aisle = (typeof AISLES)[number];

const isWordChar = (c: string | undefined) => c !== undefined && /[\p{L}\p{N}]/u.test(c);

/** Classe une clé normalisée dans un rayon : le mot-clé le plus long contenu l'emporte. */
export function makeAisleClassifier(dictionary: Record<string, string[]>): (normalizedKey: string) => Aisle {
  const keywords: [string, Aisle][] = [];
  const seen = new Map<string, Aisle>();
  for (const [aisle, words] of Object.entries(dictionary)) {
    if (!(AISLES as readonly string[]).includes(aisle)) continue;
    for (const word of words) {
      const key = normalizeIngredientName(word);
      if (key) seen.set(key, aisle as Aisle);
    }
  }
  for (const entry of seen) keywords.push(entry);
  keywords.sort((a, b) => b[0].length - a[0].length);
  return (normalizedKey) => {
    const key = normalizedKey.trim();
    if (!key) return "OTHER";
    for (const [word, aisle] of keywords) {
      const at = key.indexOf(word);
      if (at < 0) continue;
      if (!isWordChar(key[at - 1]) && !isWordChar(key[at + word.length])) return aisle;
    }
    return "OTHER";
  };
}

// ---------------------------------------------------------------------------------------------
// Lecture d'une ligne stockée (RecipeMappers.ingredientFromEntity) et texte lisible (IngredientText)

export interface StoredIngredient {
  quantity: number | null;
  unit: string | null;
  name: string;
  note: string | null;
}

export interface ReadIngredient {
  quantity: number | null;
  unit: UnitCode | null;
  customUnit: string | null;
  name: string;
  note: string | null;
}

/**
 * La colonne `unit` porte un code ou une unité libre (« pots ») ; les anciennes lignes dont l'unité
 * libre était rangée dans la note (« farine, pots ») sont réparées à la lecture.
 */
export function readIngredient(row: StoredIngredient): ReadIngredient {
  const code = isUnitCode(row.unit) ? row.unit : null;
  const storedCustom = code === null && row.unit && row.unit.trim() ? row.unit : null;
  const legacy = code === null && storedCustom === null && row.quantity !== null && row.note && isCustomUnit(row.note)
    ? row.note
    : null;
  return {
    quantity: row.quantity,
    unit: code,
    customUnit: storedCustom ?? legacy?.trim() ?? null,
    name: row.name,
    note: legacy !== null ? null : row.note,
  };
}

const VOWELS = "aeiouyhàâäéèêëîïôöùûüœ";

/** « de farine », « d'huile » après une unité libre ; « of flour » en anglais. */
export function withLiaison(name: string, lang: Lang): string {
  if (lang !== "fr") return `of ${name}`;
  const first = name.charAt(0).toLowerCase();
  if (!first) return name;
  return VOWELS.includes(first) ? `d'${name}` : `de ${name}`;
}

/** Ligne lisible : « 200 g farine », « 3 pots de farine », « sel selon le goût ». */
export function ingredientLine(i: ReadIngredient, o: QuantityOptions = {}): string {
  const lang = o.lang ?? "fr";
  const quantity = formatQuantity(i.quantity, i.unit, { ...o, customUnit: i.customUnit });
  const name = i.customUnit !== null && quantity !== "" ? withLiaison(i.name, lang) : i.name;
  return [quantity, name, i.note ?? ""].filter((part) => part.trim() !== "").join(" ");
}
