// Lots de recettes à relire avant publication dans la Communauté (tâche P12) : format des fichiers,
// écriture texte des ingrédients et des étapes (une ligne chacun) et vérification des bornes de la base.
// Partagé par l'outil tools/communaute-lot (Deno) et la page « Lots » de la console (navigateur).
// Aucun appel réseau, aucune IA.

import { isCustomUnit, isUnitCode, resolveUnit, type UnitCode } from "./ingredients.ts";
import { DIET_FLAGS, type DietFlag, safeFlags } from "./library.ts";

export interface Ingredient {
  group_name: string | null;
  quantity: number | null;
  quantity_max: number | null;
  unit: string | null;
  name: string;
  note: string | null;
}

export interface Step {
  text: string;
  timer_seconds: number | null;
}

/** Contenu public d'une version (même forme que supabase/functions/community-publish/content.ts). */
export interface PublicContent {
  format: 1;
  title: string;
  description: string | null;
  /** Absentes des lots écrits avant le 2027-01-01. */
  notes?: string | null;
  servings: number | null;
  prep_time: number | null;
  cook_time: number | null;
  total_time: number | null;
  difficulty: string | null;
  cuisine: string | null;
  tags: string[];
  diet_flags: string[];
  language: string;
  origin: string;
  source_url: string | null;
  source_name: string | null;
  ingredients: Ingredient[];
  steps: Step[];
  thumb_path: string | null;
  image_credit: null;
  source_updated_at: string;
}

export type LotStatus = "A_RELIRE" | "MODIFIEE" | "PUBLIEE" | "ECARTEE";

/** Les lots écrits avant le changement de nom (2027-01-02) portent encore l'ancien format. */
export const LOT_FORMAT = "faitout-lot/1";
export const isLotFormat = (format: string): boolean => format === LOT_FORMAT || format === "mijote-lot/1";

/** Fichier d'un lot : une recette, son origine, la relecture et son état de publication. */
export interface LotFile {
  format: typeof LOT_FORMAT;
  source: {
    id: string;
    url: string | null;
    chef: string | null;
    category: string | null;
    title: string;
    image: string | null;
  };
  content: PublicContent;
  /** Relecture de Claude (remplace la revue IA) : score et remarques. */
  review: { score: number; notes: string[] };
  /** A_RELIRE (écrit par l'outil), MODIFIEE (retouchée dans la console), PUBLIEE, ECARTEE. */
  status: LotStatus;
  published: { variant_id: string; version_id: string; status: string; at: string } | null;
  /** Plat choisi dans la console (id null : nouveau plat de ce nom) ; absent : choisi à la publication. */
  family?: LotFamily | null;
}

export interface LotFamily {
  id: string | null;
  title: string;
}

/** Titre comparable (même règle que supabase/functions/community-publish/review.ts normalizeTitle). */
export function normalizeTitle(text: string): string {
  return text.toLowerCase().replace(/œ/g, "oe").replace(/æ/g, "ae").replace(/ß/g, "ss")
    .normalize("NFD").replace(/\p{M}+/gu, "").replace(/[^\p{L}\p{N}]+/gu, " ").trim();
}

/** Même seuil que la publication depuis l'application (community-publish SAME_FAMILY_SIMILARITY). */
export const SAME_FAMILY_SIMILARITY = 0.8;

/**
 * Plat d'une recette publiée en lot sans choix explicite : un plat existant de même titre ou très
 * proche, sinon un nouveau plat du titre de la recette.
 */
export function pickFamily(title: string, candidates: { id: string; title: string; similarity: number }[]): LotFamily {
  const wanted = normalizeTitle(title);
  const same = candidates.find((c) => normalizeTitle(c.title) === wanted) ??
    candidates.find((c) => c.similarity >= SAME_FAMILY_SIMILARITY);
  return same ? { id: same.id, title: same.title } : { id: null, title: title.trim() };
}

export const LOT_LIMITS = {
  title: 200, description: 4000, notes: 4000, servings: 100, time: 10_080, cuisine: 60, ingredients: 150, name: 200,
  group: 80, unit: 20, note: 500, quantity: 100_000, steps: 100, step: 4000, timer: 86_400, tags: 30, tag: 40,
} as const;
export const DIFFICULTIES = ["EASY", "MEDIUM", "HARD"] as const;
export { DIET_FLAGS };

/** Clé stable d'une recette source, d'où le serveur tire l'identifiant de la variante publiée. */
export function sourceKey(file: Pick<LotFile, "source" | "content">): string {
  const site = (file.content.source_name ?? "lot").normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase()
    .replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "").slice(0, 60) || "lot";
  return `${site}:${file.source.id}`;
}

// ---------------------------------------------------------------------------------------------
// Lecture d'une ligne

/** « 1,5 », « 1/2 », « ½ », « 1 ½ » → nombre. */
export function parseNumber(raw: string): number | null {
  const fractions: Record<string, number> = { "½": 0.5, "¼": 0.25, "¾": 0.75, "⅓": 1 / 3, "⅔": 2 / 3, "⅛": 0.125 };
  const s = raw.trim().replace(",", ".");
  const mixed = s.match(/^(\d+)\s*([½¼¾⅓⅔⅛])$/);
  if (mixed) return Number(mixed[1]) + fractions[mixed[2]];
  if (fractions[s] !== undefined) return fractions[s];
  const frac = s.match(/^(\d+)\/(\d+)$/);
  if (frac) return Number(frac[2]) === 0 ? null : Math.round((Number(frac[1]) / Number(frac[2])) * 1000) / 1000;
  return /^\d+(\.\d+)?$/.test(s) ? Number(s) : null;
}

const QTY = String.raw`(\d+(?:[.,]\d+)?(?:\s*[½¼¾⅓⅔⅛])?|\d+\/\d+|[½¼¾⅓⅔⅛])`;
const QTY_LINE = new RegExp(`^${QTY}(?:\\s*-\\s*${QTY})?\\s+(.+)$`);

/**
 * Ligne d'ingrédient → ingrédient structuré : « 250 g farine », « 4-5 œufs | note »,
 * « 2 {poignée} gruyère » (unité libre), « - poivre » (sans quantité).
 */
export function parseIngredient(line: string, group: string | null): Ingredient {
  const [main, ...rest] = line.split("|");
  const note = rest.join("|").trim() || null;
  let text = main.trim();
  let quantity: number | null = null;
  let quantityMax: number | null = null;
  let unit: string | null = null;
  if (text.startsWith("- ")) {
    text = text.slice(2).trim();
  } else {
    const m = text.match(QTY_LINE);
    if (m) {
      quantity = parseNumber(m[1]);
      quantityMax = m[2] ? parseNumber(m[2]) : null;
      text = m[3].trim();
      const custom = text.match(/^\{([^}]+)\}\s+(.+)$/);
      if (custom) {
        unit = custom[1].trim();
        text = custom[2].trim();
      } else {
        const [first, ...others] = text.split(/\s+/);
        const code = resolveUnit(first) ?? (isUnitCode(first.toUpperCase()) ? first.toUpperCase() : null);
        if (code && others.length > 0) {
          unit = code;
          text = others.join(" ");
        }
      }
    }
  }
  return { group_name: group, quantity, quantity_max: quantityMax, unit, name: text, note };
}

/** « [2 min] », « [1 h 30] », « [45 s] » en fin d'étape → minuteur en secondes. */
export function parseStep(line: string): Step {
  const m = line.match(/\s*\[(\d+)\s*s\]\s*$/) ?? line.match(/\s*\[(?:(\d+)\s*h)?\s*(?:(\d+)\s*(?:min)?)?\]\s*$/);
  if (!m || (!m[1] && !m[2])) return { text: line.trim(), timer_seconds: null };
  const seconds = m.length === 2 ? Number(m[1]) : Number(m[1] ?? 0) * 3600 + Number(m[2] ?? 0) * 60;
  return { text: line.slice(0, m.index).trim(), timer_seconds: seconds > 0 ? seconds : null };
}

// ---------------------------------------------------------------------------------------------
// Texte éditable (console) : une ligne par ingrédient ou par étape, « ## Groupe » pour un groupe

const UNIT_LABELS: Partial<Record<UnitCode, string>> = {
  G: "g", KG: "kg", MG: "mg", ML: "ml", CL: "cl", DL: "dl", L: "l", TSP: "cc", TBSP: "cs",
  CLOVE: "gousse", SLICE: "tranche", PINCH: "pincée", BUNCH: "botte", CAN: "boîte", PACKET: "sachet",
};

/** Libellé d'unité qui se relit en la même unité (sinon le code). */
function unitText(unit: string): string {
  if (!isUnitCode(unit)) return `{${unit}}`;
  const label = UNIT_LABELS[unit];
  return label && resolveUnit(label) === unit ? label : unit;
}

function numberText(n: number): string {
  return String(Math.round(n * 1000) / 1000).replace(".", ",");
}

export function ingredientsToText(list: Ingredient[]): string {
  const lines: string[] = [];
  let group: string | null = null;
  for (const i of list) {
    if (i.group_name !== group) {
      group = i.group_name;
      if (group) lines.push(`## ${group}`);
    }
    let line: string;
    if (i.quantity == null) {
      line = `- ${i.name}`;
    } else {
      const qty = numberText(i.quantity) + (i.quantity_max != null ? `-${numberText(i.quantity_max)}` : "");
      line = [qty, i.unit ? unitText(i.unit) : null, i.name].filter(Boolean).join(" ");
    }
    lines.push(i.note ? `${line} | ${i.note}` : line);
  }
  return lines.join("\n");
}

export function ingredientsFromText(text: string): Ingredient[] {
  const list: Ingredient[] = [];
  let group: string | null = null;
  for (const raw of text.split("\n")) {
    const line = raw.trim();
    if (!line) continue;
    if (line.startsWith("##")) {
      group = line.replace(/^#+/, "").trim() || null;
      continue;
    }
    list.push(parseIngredient(line, group));
  }
  return list;
}

function timerText(seconds: number): string {
  if (seconds % 60 !== 0) return `[${seconds} s]`;
  const h = Math.floor(seconds / 3600);
  const min = (seconds % 3600) / 60;
  if (h === 0) return `[${min} min]`;
  return min === 0 ? `[${h} h]` : `[${h} h ${min}]`;
}

export function stepsToText(list: Step[]): string {
  return list.map((s) => (s.timer_seconds ? `${s.text} ${timerText(s.timer_seconds)}` : s.text)).join("\n");
}

export function stepsFromText(text: string): Step[] {
  return text.split("\n").map((l) => l.trim()).filter(Boolean).map(parseStep);
}

// ---------------------------------------------------------------------------------------------
// Vérification

/** Problèmes bloquants d'un contenu (liste vide : publiable). Mêmes règles que la base. */
export function checkContent(c: PublicContent): string[] {
  const L = LOT_LIMITS;
  const p: string[] = [];
  const len = (s: string | null | undefined) => (s ?? "").length;
  if (!c.title.trim()) p.push("titre vide");
  if (len(c.title) > L.title) p.push("titre trop long");
  if (len(c.description) > L.description) p.push("description trop longue");
  if (len(c.notes) > L.notes) p.push("notes trop longues");
  if (c.servings != null && (!Number.isInteger(c.servings) || c.servings < 1 || c.servings > L.servings)) {
    p.push(`portions impossibles (${c.servings})`);
  }
  for (const [k, v] of [["préparation", c.prep_time], ["cuisson", c.cook_time], ["total", c.total_time]] as const) {
    if (v != null && (!Number.isInteger(v) || v < 0 || v > L.time)) p.push(`temps de ${k} impossible`);
  }
  if (c.difficulty != null && !(DIFFICULTIES as readonly string[]).includes(c.difficulty)) {
    p.push(`difficulté inconnue (${c.difficulty})`);
  }
  if (len(c.cuisine) > L.cuisine) p.push("cuisine trop longue");
  if (c.tags.length > L.tags || c.tags.some((t) => t.length > L.tag || t !== t.toLowerCase())) {
    p.push("étiquettes hors bornes");
  }
  if (c.ingredients.length < 3) p.push("moins de 3 ingrédients");
  if (c.ingredients.length > L.ingredients) p.push("trop d'ingrédients");
  if (c.steps.length < 2) p.push("moins de 2 étapes");
  if (c.steps.length > L.steps) p.push("trop d'étapes");
  c.ingredients.forEach((i, n) => {
    const at = `ingrédient ${n + 1} (${i.name})`;
    if (!i.name.trim() || len(i.name) > L.name) p.push(`${at} : nom vide ou trop long`);
    if (len(i.group_name) > L.group || len(i.note) > L.note) p.push(`${at} : groupe ou note trop long`);
    if (i.quantity != null && !(i.quantity > 0 && i.quantity <= L.quantity)) p.push(`${at} : quantité`);
    if (i.quantity_max != null && (i.quantity == null || i.quantity_max < i.quantity)) p.push(`${at} : quantité max`);
    if (i.unit != null) {
      if (len(i.unit) > L.unit) p.push(`${at} : unité trop longue`);
      else if (!isUnitCode(i.unit) && !isCustomUnit(i.unit)) p.push(`${at} : unité inconnue « ${i.unit} »`);
    }
    if (i.unit != null && i.quantity == null) p.push(`${at} : unité sans quantité`);
    if (/^(le|la|les|l['’])\s/i.test(i.name)) p.push(`${at} : renvoie peut-être à une préparation`);
  });
  c.steps.forEach((s, n) => {
    if (!s.text.trim() || len(s.text) > L.step) p.push(`étape ${n + 1} : vide ou trop longue`);
    if (s.timer_seconds != null && (s.timer_seconds < 1 || s.timer_seconds > L.timer)) {
      p.push(`étape ${n + 1} : minuteur impossible`);
    }
  });
  const unknown = c.diet_flags.filter((f) => !(DIET_FLAGS as readonly string[]).includes(f));
  if (unknown.length > 0) p.push(`régime inconnu (${unknown.join(", ")})`);
  const flags = c.diet_flags.filter((f): f is DietFlag => (DIET_FLAGS as readonly string[]).includes(f));
  const names = c.ingredients.map((i) => [i.name, i.note].filter(Boolean).join(" "));
  const safe = safeFlags(flags, names);
  for (const f of flags) if (!safe.includes(f)) p.push(`régime ${f} contredit par un ingrédient`);
  return p;
}
