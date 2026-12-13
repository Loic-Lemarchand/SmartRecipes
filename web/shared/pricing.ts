// Prix estimés repris de l'application (PriceCatalog, CostEstimator, PriceAdjust du module shared) :
// même catalogue (`ingredient_prices_fr.json`), mêmes conversions, même seuil d'affichage. Les tests
// (pricing_test.ts) reprennent les cas de CostEstimatorTest. Aucun appel réseau.
import { normalizeIngredientName, UNITS, type UnitCode } from "./ingredients.ts";

export type PriceBasis = "KG" | "L" | "PIECE";
export type PriceSource = "INSEE" | "OPEN_PRICES" | "WEB" | "USER";

export interface PriceEntry {
  key: string;
  keywords?: string[];
  exclude?: string[];
  basis?: PriceBasis;
  /** Euros par `basis` ; absent pour un ingrédient volontairement non chiffré (`skip`). */
  price?: number | null;
  pieceGrams?: number | null;
  densityGPerMl?: number | null;
  source?: PriceSource;
  confidence?: string | null;
  samples?: number | null;
  asOf?: string | null;
  skip?: boolean;
}

export interface PriceFile {
  version?: string | null;
  generatedAt?: string | null;
  attribution?: string[];
  items?: PriceEntry[];
}

/** Entrée complétée des valeurs par défaut de l'application. */
export interface Entry {
  key: string;
  basis: PriceBasis;
  price: number | null;
  pieceGrams: number | null;
  densityGPerMl: number | null;
  source: PriceSource;
  confidence: string | null;
  asOf: string | null;
  skip: boolean;
}

const isWordChar = (c: string | undefined) => c !== undefined && /[\p{L}\p{N}]/u.test(c);

export function containsWord(text: string, word: string): boolean {
  let index = text.indexOf(word);
  while (index >= 0) {
    if (!isWordChar(text[index - 1]) && !isWordChar(text[index + word.length])) return true;
    index = text.indexOf(word, index + 1);
  }
  return false;
}

/** Nom normalisé, « œ » écrit « oe », apostrophes typographiques comme droites. */
function fold(name: string): string {
  return normalizeIngredientName(name.replace(/œ/g, "oe").replace(/Œ/g, "oe").replace(/[’‘]/g, "'"));
}

function complete(e: PriceEntry): Entry {
  return {
    key: e.key,
    basis: e.basis ?? "KG",
    price: e.price ?? null,
    pieceGrams: e.pieceGrams ?? null,
    densityGPerMl: e.densityGPerMl ?? null,
    source: e.source ?? "OPEN_PRICES",
    confidence: e.confidence ?? null,
    asOf: e.asOf ?? null,
    skip: e.skip === true,
  };
}

/** Catalogue : mots entiers, exclusions, le mot-clé le plus long gagne. */
export class PriceCatalog {
  private readonly keywords: { text: string; entry: Entry; excludes: string[] }[];
  readonly attribution: string[];

  constructor(file: PriceFile) {
    this.attribution = file.attribution ?? [];
    this.keywords = (file.items ?? []).flatMap((raw) => {
      const entry = complete(raw);
      const excludes = (raw.exclude ?? []).map(fold).filter((x) => x.trim() !== "");
      return (raw.keywords ?? [raw.key]).map(fold).filter((x) => x.trim() !== "").map((text) => ({ text, entry, excludes }));
    }).sort((a, b) => b.text.length - a.text.length);
  }

  static readonly EMPTY = new PriceCatalog({});

  find(normalizedName: string): Entry | null {
    const name = fold(normalizedName);
    if (!name) return null;
    return this.keywords.find((k) => containsWord(name, k.text) && !k.excludes.some((x) => containsWord(name, x)))?.entry ??
      null;
  }
}

/** « Mes prix par rapport à la moyenne » : bornes et pas, en pour cent. */
export const PRICE_ADJUST = { MIN: -50, MAX: 50, STEP: 5 } as const;

export function clampAdjust(percent: number): number {
  return Math.min(PRICE_ADJUST.MAX, Math.max(PRICE_ADJUST.MIN, Math.round(percent)));
}

export interface PriceQuery {
  name: string;
  normalizedName: string;
  quantity: number | null;
  quantityMax?: number | null;
  unit: UnitCode | null;
  customUnit?: string | null;
}

export type LineCost =
  | { kind: "ESTIMATED"; name: string; cost: number; entry: Entry }
  | { kind: "SKIPPED"; name: string }
  | { kind: "UNKNOWN"; name: string };

export const MIN_COVERAGE = 0.6;

export interface CostEstimate {
  total: number;
  /** Coût par personne (recette), sinon null. */
  perServing: number | null;
  servings: number | null;
  lines: LineCost[];
  estimated: number;
  /** Lignes à chiffrer (hors sel, poivre, eau…). */
  considered: number;
  unknown: number;
  sources: Set<PriceSource>;
  /** Au moins 60 % des lignes chiffrées : sinon le total serait trompeur. */
  displayable: boolean;
}

function estimate(total: number, perServing: number | null, servings: number | null, lines: LineCost[]): CostEstimate {
  const estimated = lines.filter((l) => l.kind === "ESTIMATED").length;
  const considered = lines.filter((l) => l.kind !== "SKIPPED").length;
  const coverage = considered === 0 ? 0 : estimated / considered;
  return {
    total, perServing, servings, lines, estimated, considered,
    unknown: lines.filter((l) => l.kind === "UNKNOWN").length,
    sources: new Set(lines.flatMap((l) => (l.kind === "ESTIMATED" ? [l.entry.source] : []))),
    displayable: estimated > 0 && coverage >= MIN_COVERAGE,
  };
}

const GRAMS_PER_KG = 1000;
const ML_PER_L = 1000;
/** Unités de comptage converties par défaut (gousse d'ail ≈ 5 g, boîte ≈ 400 g…). */
const COUNT_GRAMS: Partial<Record<UnitCode, number>> = { CLOVE: 5, PINCH: 0.5, BUNCH: 50, CAN: 400, SLICE: 30 };
/** Unités hors catalogue (« 2 pots de yaourt », « 1 verre de lait »). */
const CUSTOM_UNITS: Record<string, { grams?: number; millilitres?: number }> = {
  pot: { grams: 125 }, verre: { millilitres: 200 }, tranche: { grams: 30 }, poignee: { grams: 30 },
  brin: { grams: 2 }, feuille: { grams: 1 }, bol: { millilitres: 250 }, tasse: { millilitres: 240 },
};

/** Ingrédient d'une recette, tel que la fiche le lit. */
export interface PricedIngredient {
  id: string;
  name: string;
  normalized_name?: string | null;
  quantity: number | null;
  quantity_max?: number | null;
  unit: UnitCode | null;
  customUnit?: string | null;
}

export interface PricedItem {
  id: string;
  name: string;
  normalizedName: string;
  quantity: number | null;
  unit: UnitCode | null;
  isChecked: boolean;
}

/**
 * Estimation du coût (prix moyens nationaux) : quantité convertie vers l'unité du prix (kilo,
 * litre, pièce). Introuvable ou non convertible : « non estimé », jamais d'erreur.
 */
export class CostEstimator {
  private readonly averageFactor: number;
  private readonly catalog: PriceCatalog;
  /** Prix saisis par l'utilisateur, par clé d'ingrédient (euros par unité du catalogue). */
  private readonly userPrices: Record<string, number>;

  constructor(catalog: PriceCatalog, userPrices: Record<string, number> = {}, averageAdjustPercent = 0) {
    this.catalog = catalog;
    this.userPrices = userPrices;
    this.averageFactor = 1 + clampAdjust(averageAdjustPercent) / 100;
  }

  line(query: PriceQuery, factor = 1): LineCost {
    const found = this.catalog.find(query.normalizedName);
    if (!found) return { kind: "UNKNOWN", name: query.name };
    if (found.skip) return { kind: "SKIPPED", name: query.name };
    const mine = Object.hasOwn(this.userPrices, found.key) ? this.userPrices[found.key] : undefined;
    const entry: Entry = mine !== undefined ? { ...found, price: mine, source: "USER" } : found;
    if (entry.price === null) return { kind: "UNKNOWN", name: query.name };
    const amount = amountIn(entry, query);
    if (amount === null) return { kind: "UNKNOWN", name: query.name };
    const adjusted = mine !== undefined ? entry.price : entry.price * this.averageFactor;
    return { kind: "ESTIMATED", name: query.name, cost: amount * adjusted * factor, entry };
  }

  /** Recette pour `servings` personnes (portions de la recette si nul). */
  recipe(recipeServings: number | null, ingredients: PricedIngredient[], servings: number | null): CostEstimate {
    const people = servings && servings > 0 ? servings : recipeServings && recipeServings > 0 ? recipeServings : null;
    const lines = [...this.recipeLines(recipeServings, ingredients, servings).values()];
    const total = lines.reduce((sum, l) => sum + (l.kind === "ESTIMATED" ? l.cost : 0), 0);
    return estimate(total, people ? total / people : null, people, lines);
  }

  /** Coût de chaque ingrédient, par identifiant (affiché sur chaque ligne). Ingrédients sans nom absents. */
  recipeLines(recipeServings: number | null, ingredients: PricedIngredient[], servings: number | null): Map<string, LineCost> {
    const base = recipeServings && recipeServings > 0 ? recipeServings : null;
    const people = servings && servings > 0 ? servings : base;
    const factor = base !== null && people !== null ? people / base : 1;
    const out = new Map<string, LineCost>();
    for (const ing of ingredients) {
      if (!ing.name.trim()) continue;
      out.set(ing.id, this.line({
        name: ing.name,
        normalizedName: ing.normalized_name?.trim() ? ing.normalized_name : normalizeIngredientName(ing.name),
        quantity: ing.quantity,
        quantityMax: ing.quantity_max ?? null,
        unit: ing.unit,
        customUnit: ing.customUnit ?? null,
      }, factor));
    }
    return out;
  }

  /** Articles à acheter de la liste (non cochés). */
  shopping(items: PricedItem[]): CostEstimate {
    const lines = [...this.shoppingLines(items).values()];
    return estimate(lines.reduce((sum, l) => sum + (l.kind === "ESTIMATED" ? l.cost : 0), 0), null, null, lines);
  }

  shoppingLines(items: PricedItem[]): Map<string, LineCost> {
    const out = new Map<string, LineCost>();
    for (const item of items) {
      if (item.isChecked) continue;
      out.set(item.id, this.line({ name: item.name, normalizedName: item.normalizedName, quantity: item.quantity, unit: item.unit }));
    }
    return out;
  }
}

/** Quantité exprimée dans l'unité du prix ; null si non convertible. */
function amountIn(entry: Entry, query: PriceQuery): number | null {
  const q = query.quantity;
  if (q === null || q === undefined) return null;
  const max = query.quantityMax;
  const quantity = max !== null && max !== undefined && max > q ? (q + max) / 2 : q;
  if (quantity <= 0) return null;
  const unit = query.unit;
  const customKey = query.customUnit ? normalizeIngredientName(query.customUnit) : null;
  const custom = customKey !== null && Object.hasOwn(CUSTOM_UNITS, customKey) ? CUSTOM_UNITS[customKey] : null;
  let grams: number | null = null;
  let millilitres: number | null = null;
  let pieces: number | null = null;
  const dimension = unit ? UNITS[unit][0] : null;
  if (unit && dimension === "MASS") grams = quantity * UNITS[unit][1];
  else if (unit && dimension === "VOLUME") millilitres = quantity * UNITS[unit][1];
  else if (unit === null && custom !== null) {
    grams = custom.grams !== undefined ? custom.grams * quantity : null;
    millilitres = custom.millilitres !== undefined ? custom.millilitres * quantity : null;
  } else if (unit === null || unit === "PIECE") pieces = quantity;
  else grams = COUNT_GRAMS[unit] !== undefined ? COUNT_GRAMS[unit]! * quantity : null;

  switch (entry.basis) {
    case "KG":
      if (grams !== null) return grams / GRAMS_PER_KG;
      if (millilitres !== null) return entry.densityGPerMl !== null ? millilitres * entry.densityGPerMl / GRAMS_PER_KG : null;
      if (pieces !== null) return entry.pieceGrams !== null ? pieces * entry.pieceGrams / GRAMS_PER_KG : null;
      return null;
    case "L":
      if (millilitres !== null) return millilitres / ML_PER_L;
      if (grams !== null) return entry.densityGPerMl !== null ? grams / entry.densityGPerMl / ML_PER_L : null;
      return null;
    case "PIECE":
      if (pieces !== null) return pieces;
      if (grams !== null) return entry.pieceGrams !== null ? grams / entry.pieceGrams : null;
      return null;
  }
}

/** « 2,40 € » selon la langue. */
export function formatEuro(value: number, lang: "fr" | "en"): string {
  return new Intl.NumberFormat(lang === "fr" ? "fr-FR" : "en-IE", { style: "currency", currency: "EUR" }).format(value);
}
