// Import depuis d'autres applications (ForeignRecipes de l'application) : export Paprika
// (`.paprikarecipes` : ZIP de recettes en JSON compressé, ou une `.paprikarecipe` seule) et tableur
// CSV (une recette par ligne, colonnes reconnues par leur nom, `,` ou `;`). Chaque recette devient
// un texte structuré que l'analyse locale (localParse.ts) lit sans IA.
import { unzip } from "./archive.ts";

export const MAX_FOREIGN_RECIPES = 1000;
const MAX_ENTRY_BYTES = 8 * 1024 * 1024;

/** Recette lue dans le fichier d'une autre application, avant analyse. */
export interface ForeignRecipe {
  title: string;
  ingredients: string[];
  steps: string[];
  servings: string | null;
  source: string | null;
  notes: string | null;
}

/** Texte structuré (titre, rubriques, étapes numérotées), comme ForeignRecipe.toText(). */
export function foreignText(r: ForeignRecipe): string {
  const out: string[] = [r.title];
  if (r.servings?.trim()) out.push(`Pour ${r.servings}`);
  if (r.source?.trim()) out.push(`Source : ${r.source}`);
  out.push("", "Ingrédients", ...r.ingredients.map((i) => `- ${i}`), "", "Préparation");
  r.steps.forEach((s, i) => out.push(`${i + 1}. ${s}`));
  if (r.notes?.trim()) out.push("", "Notes", r.notes.trim());
  return out.join("\n").trim();
}

/** Recettes trouvées dans `bytes` ; vide si le format n'est pas reconnu. */
export async function readForeign(bytes: Uint8Array): Promise<ForeignRecipe[]> {
  let found: ForeignRecipe[];
  if (bytes[0] === 0x50 && bytes[1] === 0x4b) found = await paprikaArchive(bytes);
  else if (bytes[0] === 0x1f && bytes[1] === 0x8b) {
    const one = paprika(await gunzip(bytes).catch(() => ""));
    found = one ? [one] : [];
  } else found = csv(new TextDecoder().decode(bytes).replace(/^﻿/, ""));
  return found.slice(0, MAX_FOREIGN_RECIPES);
}

async function paprikaArchive(bytes: Uint8Array): Promise<ForeignRecipe[]> {
  let entries: Map<string, Uint8Array>;
  try {
    entries = await unzip(bytes, (name) => (name.endsWith(".paprikarecipe") ? MAX_ENTRY_BYTES : null));
  } catch {
    return [];
  }
  const out: ForeignRecipe[] = [];
  for (const data of entries.values()) {
    if (out.length >= MAX_FOREIGN_RECIPES) break;
    const r = paprika(await gunzip(data).catch(() => ""));
    if (r) out.push(r);
  }
  return out;
}

async function gunzip(data: Uint8Array): Promise<string> {
  const stream = new Blob([data as BlobPart]).stream().pipeThrough(new DecompressionStream("gzip"));
  const reader = stream.getReader();
  const parts: Uint8Array[] = [];
  let size = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.length;
    if (size > MAX_ENTRY_BYTES) {
      await reader.cancel();
      break;
    }
    parts.push(value);
  }
  const all = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let at = 0;
  for (const p of parts) {
    all.set(p, at);
    at += p.length;
  }
  return new TextDecoder().decode(all);
}

const text = (v: unknown): string | null => (typeof v === "string" && v.trim() ? v.trim() : null);
const LEADING_NUMBER = /^\s*\d{1,2}\s*[.)\-:]\s*/;
const trimBullets = (s: string) => s.trim().replace(/^[-•*]+/, "").trim();

function lines(value: string | null): string[] {
  return (value ?? "").split(/\r?\n/).map(trimBullets).filter((l) => l !== "");
}

/** Une recette Paprika (JSON) : nom, ingrédients et instructions en lignes, portions, source, notes. */
export function paprika(json: string): ForeignRecipe | null {
  let obj: Record<string, unknown>;
  try {
    const parsed = JSON.parse(json);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return null;
    obj = parsed as Record<string, unknown>;
  } catch {
    return null;
  }
  const title = text(obj.name);
  if (!title) return null;
  const ingredients = lines(text(obj.ingredients));
  const steps = lines(text(obj.directions)).map((l) => l.replace(LEADING_NUMBER, "")).filter((l) => l !== "");
  if (!ingredients.length && !steps.length) return null;
  return {
    title, ingredients, steps, servings: text(obj.servings), source: text(obj.source_url) ?? text(obj.source),
    notes: text(obj.notes),
  };
}

const TITLE = new Set(["title", "name", "nom", "titre", "recette", "recipe"]);
const INGREDIENTS = new Set(["ingredients", "ingredient", "ingrédients", "ingrédient"]);
const STEPS = new Set(["directions", "instructions", "steps", "method", "preparation", "préparation", "etapes", "étapes"]);
const SERVINGS = new Set(["servings", "portions", "personnes", "yield", "parts"]);
const SOURCE = new Set(["source", "url", "source_url", "lien", "link"]);
const NOTES = new Set(["notes", "note", "commentaire", "comments"]);

export function csv(content: string): ForeignRecipe[] {
  const first = content.split("\n", 1)[0] ?? "";
  const count = (c: string) => first.split(c).length - 1;
  const rows = csvRows(content, count(";") > count(",") ? ";" : ",");
  const header = rows[0]?.map((h) => h.trim().toLowerCase());
  if (!header) return [];
  const column = (names: Set<string>) => header.findIndex((h) => names.has(h));
  const title = column(TITLE);
  const ingredients = column(INGREDIENTS);
  const steps = column(STEPS);
  if (title < 0 || (ingredients < 0 && steps < 0)) return [];
  const servings = column(SERVINGS);
  const source = column(SOURCE);
  const notes = column(NOTES);
  const out: ForeignRecipe[] = [];
  for (const row of rows.slice(1)) {
    const cell = (i: number) => (i >= 0 ? row[i]?.trim() || null : null);
    const name = cell(title);
    if (!name) continue;
    const ingredientLines = splitCell(cell(ingredients));
    const stepLines = splitCell(cell(steps)).map((s) => s.replace(LEADING_NUMBER, ""));
    if (!ingredientLines.length && !stepLines.length) continue;
    out.push({ title: name, ingredients: ingredientLines, steps: stepLines, servings: cell(servings), source: cell(source), notes: cell(notes) });
  }
  return out;
}

/** Une cellule contient plusieurs lignes, ou des éléments séparés par « | ». */
function splitCell(value: string | null): string[] {
  return (value ?? "").split(/[\n|]/).map(trimBullets).filter((l) => l !== "");
}

/** Lignes CSV (guillemets doublés, retours à la ligne dans une cellule entre guillemets). */
function csvRows(content: string, separator: string): string[][] {
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = "";
  let quoted = false;
  for (let i = 0; i < content.length; i++) {
    const c = content[i];
    if (quoted && c === '"' && content[i + 1] === '"') {
      cell += '"';
      i++;
    } else if (c === '"') quoted = !quoted;
    else if (!quoted && c === separator) {
      row.push(cell);
      cell = "";
    } else if (!quoted && (c === "\n" || c === "\r")) {
      if (c === "\r" && content[i + 1] === "\n") i++;
      row.push(cell);
      cell = "";
      if (row.some((x) => x.trim())) rows.push(row);
      row = [];
    } else cell += c;
  }
  row.push(cell);
  if (row.some((x) => x.trim())) rows.push(row);
  return rows;
}
