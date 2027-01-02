// Fichier de recettes `.smartrecipes` (RecipeArchive) : archive ZIP contenant `recipes.json`
// (format, version, recettes) et `photos/N.webp`. Même format que l'application, dans les deux sens.
import { isUnitCode, lowerNoAccents } from "./ingredients.ts";

export const EXTENSION = ".smartrecipes";
export const FORMAT = "smartrecipes/recipes";
export const VERSION = 1;
export const MAX_RECIPES = 1000;
/** Au-delà, les miniatures suffisent et gardent le fichier léger. */
export const FULL_PHOTOS_MAX = 20;

const MANIFEST = "recipes.json";
const PHOTOS = "photos/";
const MAX_MANIFEST_BYTES = 8 * 1024 * 1024;
const MAX_PHOTO_BYTES = 4 * 1024 * 1024;
const MAX_TOTAL_BYTES = 96 * 1024 * 1024;
const MAX_ENTRIES = MAX_RECIPES * 2 + 8;
const FILE_NAME_MAX = 60;

export interface ArchivedIngredient {
  name: string;
  group?: string;
  quantity?: number;
  quantity_max?: number;
  unit?: string;
  custom_unit?: string;
  note?: string;
  original_text?: string;
}

export interface ArchivedStep {
  text: string;
  timer_seconds?: number;
}

export interface ArchivedRecipe {
  title: string;
  description?: string;
  notes?: string;
  servings?: number;
  prep_time_min?: number;
  cook_time_min?: number;
  total_time_min?: number;
  difficulty?: string;
  cuisine?: string;
  language?: string;
  tags: string[];
  diet_flags: string[];
  source_url?: string;
  source_name?: string;
  photo?: string;
  ingredients: ArchivedIngredient[];
  steps: ArchivedStep[];
}

export interface SharedRecipe {
  recipe: ArchivedRecipe;
  photo: Uint8Array | null;
}

export type ArchiveProblem = "NOT_RECIPES" | "NEWER_VERSION" | "TOO_LARGE" | "EMPTY" | "UNREADABLE";

export class ArchiveError extends Error {
  constructor(readonly problem: ArchiveProblem) {
    super(problem);
  }
}

/** Retire les champs absents (explicitNulls = false côté Kotlin). */
function compact<T extends object>(o: T): T {
  return Object.fromEntries(Object.entries(o).filter(([, v]) => v !== null && v !== undefined)) as T;
}

// Lignes de la base (colonnes Supabase) → contenu exportable.
export interface RecipeRow {
  title: string;
  description: string | null;
  notes: string | null;
  servings: number | null;
  prep_time: number | null;
  cook_time: number | null;
  total_time: number | null;
  difficulty: string | null;
  cuisine: string | null;
  language: string | null;
  tags: string[];
  diet_flags: string[];
  source_url: string | null;
  source_name: string | null;
  ingredients: {
    position: number;
    group_name: string | null;
    quantity: number | null;
    quantity_max: number | null;
    unit: string | null;
    name: string;
    note: string | null;
    original_text: string | null;
  }[];
  steps: { position: number; text: string; timer_seconds: number | null }[];
}

export function fromRecipe(r: RecipeRow): ArchivedRecipe {
  return compact({
    title: r.title,
    description: r.description,
    notes: r.notes,
    servings: r.servings,
    prep_time_min: r.prep_time,
    cook_time_min: r.cook_time,
    total_time_min: r.total_time,
    difficulty: r.difficulty,
    cuisine: r.cuisine,
    language: r.language,
    tags: r.tags,
    diet_flags: [...r.diet_flags].sort(),
    source_url: r.source_url,
    source_name: r.source_name,
    ingredients: [...r.ingredients].sort((a, b) => a.position - b.position).map((i) => {
      const code = isUnitCode(i.unit) ? i.unit : null;
      return compact({
        name: i.name,
        group: i.group_name,
        quantity: i.quantity,
        quantity_max: i.quantity_max,
        unit: code,
        custom_unit: code === null && i.unit?.trim() ? i.unit : null,
        note: i.note,
        original_text: i.original_text,
      }) as ArchivedIngredient;
    }),
    steps: [...r.steps].sort((a, b) => a.position - b.position).map((s) => compact({ text: s.text, timer_seconds: s.timer_seconds }) as ArchivedStep),
  }) as ArchivedRecipe;
}

const UNSAFE_FILE_CHARS = /[\\/:*?"<>|\p{Cc}]/gu;

/** Le titre pour une recette, sinon « Recettes Faitout (n) ». */
export function fileName(titles: string[], lang: "fr" | "en"): string {
  const base = titles.length === 1 ? titles[0] : lang === "fr" ? `Recettes Faitout (${titles.length})` : `Faitout recipes (${titles.length})`;
  const safe = base.replace(UNSAFE_FILE_CHARS, " ").replace(/\s+/g, " ").trim().slice(0, FILE_NAME_MAX).trim();
  return (safe || (lang === "fr" ? "Recettes" : "Recipes")) + EXTENSION;
}

/** Empreinte (titre et ingrédients, sans accents, casse ni ordre) : « déjà dans la bibliothèque ». */
export function fingerprint(title: string, ingredientNames: string[]): string {
  const fold = (t: string) => lowerNoAccents(t.replace(/\s+/g, " ").trim());
  return fold(title) + "|" + ingredientNames.map(fold).sort().join(",");
}

// ---------------------------------------------------------------------------------------------
// ZIP : écriture sans compression (lue par ZipInputStream : tailles dans l'en-tête local),
// lecture des entrées stockées ou compressées (deflate).

const CRC_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    table[n] = c >>> 0;
  }
  return table;
})();

export function crc32(data: Uint8Array): number {
  let c = 0xffffffff;
  for (const b of data) c = CRC_TABLE[(c ^ b) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

export function zip(entries: { name: string; data: Uint8Array }[]): Uint8Array {
  const enc = new TextEncoder();
  const locals: Uint8Array[] = [];
  const centrals: Uint8Array[] = [];
  let offset = 0;
  for (const e of entries) {
    const name = enc.encode(e.name);
    const crc = crc32(e.data);
    const local = new Uint8Array(30 + name.length);
    const lv = new DataView(local.buffer);
    lv.setUint32(0, 0x04034b50, true);
    lv.setUint16(4, 20, true);
    lv.setUint16(6, 0x0800, true); // noms en UTF-8
    lv.setUint32(14, crc, true);
    lv.setUint32(18, e.data.length, true);
    lv.setUint32(22, e.data.length, true);
    lv.setUint16(26, name.length, true);
    local.set(name, 30);
    const central = new Uint8Array(46 + name.length);
    const cv = new DataView(central.buffer);
    cv.setUint32(0, 0x02014b50, true);
    cv.setUint16(4, 20, true);
    cv.setUint16(6, 20, true);
    cv.setUint16(8, 0x0800, true);
    cv.setUint32(16, crc, true);
    cv.setUint32(20, e.data.length, true);
    cv.setUint32(24, e.data.length, true);
    cv.setUint16(28, name.length, true);
    cv.setUint32(42, offset, true);
    central.set(name, 46);
    locals.push(local, e.data);
    centrals.push(central);
    offset += local.length + e.data.length;
  }
  const centralSize = centrals.reduce((n, c) => n + c.length, 0);
  const end = new Uint8Array(22);
  const ev = new DataView(end.buffer);
  ev.setUint32(0, 0x06054b50, true);
  ev.setUint16(8, entries.length, true);
  ev.setUint16(10, entries.length, true);
  ev.setUint32(12, centralSize, true);
  ev.setUint32(16, offset, true);
  const out = new Uint8Array(offset + centralSize + 22);
  let at = 0;
  for (const part of [...locals, ...centrals, end]) {
    out.set(part, at);
    at += part.length;
  }
  return out;
}

async function inflate(data: Uint8Array, limit: number): Promise<Uint8Array> {
  const stream = new Blob([data as BlobPart]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
  const reader = stream.getReader();
  const parts: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.length;
    if (size > limit) {
      await reader.cancel();
      throw new ArchiveError("TOO_LARGE");
    }
    parts.push(value);
  }
  const out = new Uint8Array(size);
  let at = 0;
  for (const p of parts) {
    out.set(p, at);
    at += p.length;
  }
  return out;
}

/** Entrées utiles d'une archive (lues par le répertoire central). */
export async function unzip(bytes: Uint8Array, wanted: (name: string) => number | null): Promise<Map<string, Uint8Array>> {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let end = -1;
  for (let i = bytes.length - 22; i >= Math.max(0, bytes.length - 22 - 65_535); i--) {
    if (view.getUint32(i, true) === 0x06054b50) {
      end = i;
      break;
    }
  }
  if (end < 0) throw new ArchiveError("NOT_RECIPES");
  const count = view.getUint16(end + 10, true);
  if (count > MAX_ENTRIES) throw new ArchiveError("TOO_LARGE");
  let at = view.getUint32(end + 16, true);
  const dec = new TextDecoder();
  const out = new Map<string, Uint8Array>();
  let total = 0;
  for (let n = 0; n < count; n++) {
    if (at + 46 > bytes.length || view.getUint32(at, true) !== 0x02014b50) throw new ArchiveError("NOT_RECIPES");
    const method = view.getUint16(at + 10, true);
    const compressed = view.getUint32(at + 20, true);
    const nameLength = view.getUint16(at + 28, true);
    const extra = view.getUint16(at + 30, true);
    const comment = view.getUint16(at + 32, true);
    const local = view.getUint32(at + 42, true);
    const name = dec.decode(bytes.subarray(at + 46, at + 46 + nameLength));
    at += 46 + nameLength + extra + comment;
    const limit = wanted(name);
    if (limit === null) continue;
    if (local + 30 > bytes.length || view.getUint32(local, true) !== 0x04034b50) throw new ArchiveError("NOT_RECIPES");
    const start = local + 30 + view.getUint16(local + 26, true) + view.getUint16(local + 28, true);
    const raw = bytes.subarray(start, start + compressed);
    let data: Uint8Array;
    if (method === 0) {
      if (raw.length > limit) throw new ArchiveError("TOO_LARGE");
      data = raw;
    } else if (method === 8) {
      try {
        data = await inflate(raw, limit);
      } catch (e) {
        if (e instanceof ArchiveError) throw e;
        throw new ArchiveError("NOT_RECIPES");
      }
    } else throw new ArchiveError("NOT_RECIPES");
    total += data.length;
    if (total > MAX_TOTAL_BYTES) throw new ArchiveError("TOO_LARGE");
    out.set(name, data);
  }
  return out;
}

// ---------------------------------------------------------------------------------------------
// Écriture et lecture

export function writeArchive(recipes: SharedRecipe[], exportedAt: Date): Uint8Array {
  const named = recipes.map((s, i) => compact({ ...s.recipe, photo: s.photo ? `${PHOTOS}${i + 1}.webp` : undefined }) as ArchivedRecipe);
  const manifest = { format: FORMAT, version: VERSION, exported_at: exportedAt.toISOString(), recipes: named };
  const entries: { name: string; data: Uint8Array }[] = [
    { name: MANIFEST, data: new TextEncoder().encode(JSON.stringify(manifest, null, 4)) },
  ];
  recipes.forEach((s, i) => {
    if (s.photo) entries.push({ name: named[i].photo!, data: s.photo });
  });
  return zip(entries);
}

const LIMITS = {
  TITLE: 200, DESCRIPTION: 4000, NOTES: 4000, SERVINGS_MAX: 100, TIME_MAX: 10_080, CUISINE: 60, TAGS: 30, TAG: 40,
  SOURCE_URL: 2048, SOURCE_NAME: 200, INGREDIENTS: 150, NAME: 200, GROUP: 80, UNIT: 20, NOTE: 500,
  QUANTITY_MAX: 100_000, STEPS: 100, STEP: 4000, TIMER_MAX: 86_400,
};
const DIFFICULTIES = ["EASY", "MEDIUM", "HARD"];
const DIETS = ["VEGETARIAN", "VEGAN", "GLUTEN_FREE", "LACTOSE_FREE", "NUT_FREE", "PORK_FREE"];

function clean(text: unknown, max: number): string | undefined {
  if (typeof text !== "string") return undefined;
  const t = text.trim().slice(0, max).trim();
  return t || undefined;
}

function within(n: unknown, min: number, max: number): number | undefined {
  return typeof n === "number" && Number.isInteger(n) && n >= min && n <= max ? n : undefined;
}

function strings(v: unknown): string[] {
  return Array.isArray(v) ? v.filter((x): x is string => typeof x === "string") : [];
}

function sanitizeIngredient(i: Record<string, unknown>): ArchivedIngredient | null {
  const name = clean(i.name, LIMITS.NAME);
  if (!name) return null;
  const q = typeof i.quantity === "number" && Number.isFinite(i.quantity) && i.quantity >= 0 && i.quantity <= LIMITS.QUANTITY_MAX
    ? i.quantity
    : undefined;
  const qm = i.quantity_max;
  const code = typeof i.unit === "string" && isUnitCode(i.unit.trim()) ? i.unit.trim() : undefined;
  return compact({
    name,
    group: clean(i.group, LIMITS.GROUP),
    quantity: q,
    quantity_max: q !== undefined && typeof qm === "number" && Number.isFinite(qm) && qm >= q && qm <= LIMITS.QUANTITY_MAX ? qm : undefined,
    unit: code,
    // Unité inconnue de cette version : gardée comme texte.
    custom_unit: code === undefined ? clean(i.custom_unit ?? i.unit, LIMITS.UNIT) : undefined,
    note: clean(i.note, LIMITS.NOTE),
    original_text: clean(i.original_text, LIMITS.NOTE),
  }) as ArchivedIngredient;
}

function sanitize(r: Record<string, unknown>): ArchivedRecipe | null {
  const title = clean(r.title, LIMITS.TITLE);
  if (!title) return null;
  const url = typeof r.source_url === "string" ? r.source_url.trim() : "";
  const lang = typeof r.language === "string" ? r.language.trim().toLowerCase() : "";
  const tags = [...new Set(strings(r.tags).map((t) => clean(t, LIMITS.TAG)).filter((t): t is string => !!t))].slice(0, LIMITS.TAGS);
  const ingredients = (Array.isArray(r.ingredients) ? r.ingredients : [])
    .filter((i): i is Record<string, unknown> => !!i && typeof i === "object")
    .map(sanitizeIngredient).filter((i): i is ArchivedIngredient => i !== null).slice(0, LIMITS.INGREDIENTS);
  const steps = (Array.isArray(r.steps) ? r.steps : [])
    .filter((s): s is Record<string, unknown> => !!s && typeof s === "object")
    .map((s) => {
      const text = clean(s.text, LIMITS.STEP);
      return text ? compact({ text, timer_seconds: within(s.timer_seconds, 1, LIMITS.TIMER_MAX) }) as ArchivedStep : null;
    })
    .filter((s): s is ArchivedStep => s !== null).slice(0, LIMITS.STEPS);
  return compact({
    title,
    description: clean(r.description, LIMITS.DESCRIPTION),
    notes: clean(r.notes, LIMITS.NOTES),
    servings: within(r.servings, 1, LIMITS.SERVINGS_MAX),
    prep_time_min: within(r.prep_time_min, 0, LIMITS.TIME_MAX),
    cook_time_min: within(r.cook_time_min, 0, LIMITS.TIME_MAX),
    total_time_min: within(r.total_time_min, 0, LIMITS.TIME_MAX),
    difficulty: typeof r.difficulty === "string" && DIFFICULTIES.includes(r.difficulty) ? r.difficulty : undefined,
    cuisine: clean(r.cuisine, LIMITS.CUISINE),
    language: /^[a-z]{2}$/.test(lang) ? lang : undefined,
    tags,
    diet_flags: [...new Set(strings(r.diet_flags).filter((f) => DIETS.includes(f)))],
    source_url: url.length <= LIMITS.SOURCE_URL && (url.startsWith("https://") || url.startsWith("http://")) ? url : undefined,
    source_name: clean(r.source_name, LIMITS.SOURCE_NAME),
    photo: typeof r.photo === "string" ? r.photo : undefined,
    ingredients,
    steps,
  }) as ArchivedRecipe;
}

/** Lit un fichier de recettes ; lève ArchiveError. */
export async function readArchive(bytes: Uint8Array): Promise<SharedRecipe[]> {
  const files = await unzip(bytes, (name) =>
    name === MANIFEST ? MAX_MANIFEST_BYTES : name.startsWith(PHOTOS) ? MAX_PHOTO_BYTES : null
  );
  const manifest = files.get(MANIFEST);
  if (!manifest) throw new ArchiveError("NOT_RECIPES");
  let parsed: { format?: unknown; version?: unknown; recipes?: unknown };
  try {
    parsed = JSON.parse(new TextDecoder().decode(manifest));
  } catch {
    throw new ArchiveError("NOT_RECIPES");
  }
  if (!parsed || parsed.format !== FORMAT) throw new ArchiveError("NOT_RECIPES");
  if (typeof parsed.version === "number" && parsed.version > VERSION) throw new ArchiveError("NEWER_VERSION");
  const list = Array.isArray(parsed.recipes) ? parsed.recipes : [];
  if (list.length > MAX_RECIPES) throw new ArchiveError("TOO_LARGE");
  const recipes = list
    .filter((r): r is Record<string, unknown> => !!r && typeof r === "object")
    .map(sanitize).filter((r): r is ArchivedRecipe => r !== null);
  if (recipes.length === 0) throw new ArchiveError("EMPTY");
  return recipes.map((recipe) => ({ recipe, photo: recipe.photo ? files.get(recipe.photo) ?? null : null }));
}
