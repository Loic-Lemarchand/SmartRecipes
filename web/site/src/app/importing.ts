// Import d'une recette (W10, site-web.md §3 bis), comme l'écran Importer de l'application : lien,
// texte collé, photos (plusieurs pages d'une recette, ou une recette par photo), vidéo (images
// extraites dans le navigateur) et fichier `.smartrecipes`. Les analyses passent par
// `parse-recipe` (mêmes quotas que l'application) ; rien n'est enregistré sans vérification, sauf
// « une recette par photo » et le fichier, qui enregistrent directement (comme les recettes « en
// cuisson » et la réception d'un fichier dans l'application). Une source peut contenir plusieurs
// recettes : elles sont alors proposées dans un menu (IM1), et chacune devient une cuisson.
import type { SupabaseClient } from "@supabase/supabase-js";
import type { RecipeDraft } from "@shared/bounds.ts";
import { type ArchivedRecipe, type SharedRecipe } from "@shared/archive.ts";
import { resolveUnit } from "@shared/ingredients.ts";
import { detectTimer } from "@shared/kitchen.ts";
import { analyzeLocally, parseLocally } from "@shared/localParse.ts";
import { parseQuantity } from "@shared/quantity.ts";
import { BATCH_SIZE, type BatchPart, linksIn, mergeBatches, type RecipeChoice, splitText } from "@shared/several.ts";
import { callFunction, FunctionError, type ParsedRecipe, saveRecipe } from "./data.ts";
import { storePhoto } from "./detail.ts";
import { fromFile } from "./photos.ts";

/** Comme l'application : 30 photos, envoyées par lots de 6 (parse-recipe), 2 Mo chacune. */
export const MAX_IMAGES = 30;
export const VIDEO_FRAMES = 12;
const MAX_IMAGE_BYTES = 2 * 1024 * 1024;
const IMAGE_SIDE = 1600;
export const TEXT_MIN = 20;
/** Un livre entier (limite de parse-recipe). */
export const TEXT_MAX = 400_000;

export interface ImagePart {
  mime: "image/jpeg";
  data_base64: string;
}

interface Answer {
  recipe: ParsedRecipe | null;
  choices?: RecipeChoice[];
}

/**
 * Source lue : une recette (`local` : par l'analyse sans IA), ou plusieurs parmi lesquelles choisir.
 * Les passages des choix se rapportent au texte tel que le rend `sentText`.
 */
export type Reading =
  | { kind: "one"; recipe: ParsedRecipe; local: boolean }
  | { kind: "several"; choices: RecipeChoice[] };

/** `only` : titre de la recette choisie dans une source qui en contient plusieurs. */
async function call(db: SupabaseClient, body: Record<string, unknown>, only?: string): Promise<Answer> {
  const result = await callFunction<Answer>(db, "parse-recipe", { ...body, multi: true, only: only?.trim().slice(0, 200) || undefined });
  if (!result?.recipe && !result?.choices?.length) throw new FunctionError("NO_RECIPE_FOUND");
  return result;
}

function reading({ recipe, choices }: Answer): Reading {
  return recipe ? { kind: "one", recipe, local: false } : { kind: "several", choices: choices ?? [] };
}

/** Texte tel qu'il est envoyé et gardé. */
export function sentText(text: string): string {
  return text.trim().slice(0, TEXT_MAX);
}

/** Import depuis une adresse web (Edge Function `parse-recipe`, mêmes quotas que l'application). */
export async function readUrl(db: SupabaseClient, url: string, locale: string, only?: string): Promise<Reading> {
  return reading(await call(db, { kind: "URL", url, locale }, only));
}

/** Texte lu par l'IA, une seule recette (« Améliorer avec l'IA »). */
export async function parseText(db: SupabaseClient, text: string, locale: string, knownTags: string[]): Promise<ParsedRecipe> {
  const result = await callFunction<{ recipe: ParsedRecipe | null }>(db, "parse-recipe", {
    kind: "TEXT", text: sentText(text), locale, known_tags: knownTags.slice(0, 200),
  });
  if (!result?.recipe) throw new FunctionError("NO_RECIPE_FOUND");
  return result.recipe;
}

/** IA hors d'atteinte : tout brouillon local vaut mieux que rien (ImportRepositoryImpl de l'application). */
const UNREACHABLE = new Set(["AI_UNAVAILABLE", "AI_TIMEOUT", "NETWORK", "QUOTA_EXCEEDED"]);

/**
 * Texte collé, comme l'application : l'IA d'abord ; si elle échoue, analyse locale sans IA pour ne
 * jamais bloquer l'import. « Aucune recette » et une session refusée restent définitifs. IA
 * injoignable : n'importe quel résultat local ; IA joignable mais réponse inutilisable : seulement
 * une analyse locale complète, jamais plusieurs recettes mélangées en une seule. Sinon l'erreur
 * d'origine est relancée. Un message fait de plusieurs liens n'a pas besoin de l'IA.
 */
export async function readText(
  db: SupabaseClient,
  text: string,
  locale: string,
  knownTags: string[],
  only?: string,
): Promise<Reading> {
  const source = sentText(text);
  const links = only ? null : linksIn(source);
  if (links) return { kind: "several", choices: links };
  try {
    return reading(await call(db, { kind: "TEXT", text: source, locale, known_tags: knownTags.slice(0, 200) }, only));
  } catch (e) {
    const code = e instanceof FunctionError ? e.code : "NETWORK";
    if (code === "NO_RECIPE_FOUND" || code === "UNAUTHORIZED") throw e;
    const split = splitText(source);
    if (split.kind === "several" && !only) return { kind: "several", choices: split.choices };
    if (split.kind !== "single") throw e;
    const local = UNREACHABLE.has(code) || code.startsWith("HTTP_5") ? parseLocally(source) : localComplete(source);
    if (!local) throw e;
    return { kind: "one", recipe: local, local: true };
  }
}

function localComplete(text: string): ParsedRecipe | null {
  const analysis = analyzeLocally(text);
  return analysis?.complete ? analysis.recipe : null;
}

export type ImportError = "invalidUrl" | "SOURCE_INACCESSIBLE" | "NO_RECIPE_FOUND" | "QUOTA_EXCEEDED" | "RATE_LIMITED" | "AI" | "other";

export function importError(e: unknown): ImportError {
  const code = e instanceof FunctionError ? e.code : "other";
  if (code === "SOURCE_INACCESSIBLE" || code === "NO_RECIPE_FOUND" || code === "QUOTA_EXCEEDED" || code === "RATE_LIMITED") return code;
  if (code.startsWith("AI_")) return "AI";
  return "other";
}

/** Photos lues par lots ; une recette à cheval sur deux lots reste une seule recette (mergeBatches). */
export async function readImages(
  db: SupabaseClient,
  images: ImagePart[],
  locale: string,
  knownTags: string[],
  only?: string,
): Promise<Reading> {
  const all = images.slice(0, MAX_IMAGES);
  const parts: BatchPart<ParsedRecipe>[] = [];
  for (let first = 0; first < all.length; first += BATCH_SIZE) {
    const batch = all.slice(first, first + BATCH_SIZE);
    try {
      const answer = await call(db, { kind: "OCR", images: batch, locale, known_tags: knownTags.slice(0, 200) }, only);
      parts.push({ images: batch.map((_, i) => first + i), recipe: answer.recipe, choices: answer.choices ?? [] });
    } catch (e) {
      // Un lot sans recette (photo du plat, page de garde) n'empêche pas de lire les autres.
      const skip = e instanceof FunctionError && e.code === "NO_RECIPE_FOUND" && all.length > BATCH_SIZE;
      if (!skip) throw e;
    }
  }
  const merged = mergeBatches(parts, only !== undefined);
  if (!merged.recipe && !merged.choices.length) throw new FunctionError("NO_RECIPE_FOUND");
  return reading(merged);
}

// ---------------------------------------------------------------------------------------------
// Images : réduites (1 600 px), en JPEG, sous 2 Mo

function toBase64(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result).replace(/^data:[^,]*,/, ""));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(blob);
  });
}

async function jpeg(source: CanvasImageSource, width: number, height: number): Promise<ImagePart> {
  const scale = Math.min(1, IMAGE_SIDE / Math.max(width, height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(width * scale));
  canvas.height = Math.max(1, Math.round(height * scale));
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("CANVAS");
  ctx.fillStyle = "#fff";
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(source, 0, 0, canvas.width, canvas.height);
  for (const quality of [0.85, 0.7, 0.55]) {
    const blob = await new Promise<Blob | null>((r) => canvas.toBlob(r, "image/jpeg", quality));
    if (blob && blob.size <= MAX_IMAGE_BYTES) return { mime: "image/jpeg", data_base64: await toBase64(blob) };
  }
  throw new Error("TOO_LARGE");
}

/** Photo choisie → image prête pour l'analyse (orientation EXIF appliquée). */
export async function imagePart(file: Blob): Promise<ImagePart> {
  const bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
  try {
    return await jpeg(bitmap, bitmap.width, bitmap.height);
  } finally {
    bitmap.close();
  }
}

/** Vidéo → quelques images réparties sur sa durée (VideoFrames de l'application). */
export async function videoFrames(file: Blob, count = VIDEO_FRAMES): Promise<ImagePart[]> {
  const url = URL.createObjectURL(file);
  const video = document.createElement("video");
  video.muted = true;
  video.playsInline = true;
  video.preload = "auto";
  video.src = url;
  try {
    await new Promise<void>((resolve, reject) => {
      video.onloadeddata = () => resolve();
      video.onerror = () => reject(new Error("UNREADABLE"));
    });
    const duration = Number.isFinite(video.duration) ? video.duration : 0;
    if (!duration || !video.videoWidth) throw new Error("UNREADABLE");
    const frames: ImagePart[] = [];
    for (let i = 0; i < count; i++) {
      // Évite le tout début et la toute fin (écrans titre, fondu).
      const at = duration * (i + 0.5) / count;
      await new Promise<void>((resolve) => {
        video.onseeked = () => resolve();
        video.currentTime = at;
      });
      frames.push(await jpeg(video, video.videoWidth, video.videoHeight));
    }
    return frames;
  } finally {
    video.removeAttribute("src");
    video.load();
    URL.revokeObjectURL(url);
  }
}

// ---------------------------------------------------------------------------------------------
// Enregistrement direct (une recette par photo, fichier)

/** Recette lue par parse-recipe → brouillon à enregistrer. */
export function parsedDraft(p: ParsedRecipe): RecipeDraft {
  return {
    title: p.title ?? "", description: p.description ?? null, notes: p.notes ?? null, servings: p.servings ?? null, prep_time: p.prep_time ?? null,
    cook_time: p.cook_time ?? null, total_time: p.total_time ?? null, cuisine: p.cuisine ?? null, tags: p.tags ?? [],
    source_url: p.source_url ?? null, source_name: p.source_name ?? null, language: p.language ?? null,
    ingredients: (p.ingredients ?? []).map((i) => {
      const raw = i.unit?.trim() || null;
      // Analyse locale : la ligne entière est dans le nom (« 250 g de farine ») ; on la découpe ici.
      const whole = (i.quantity ?? null) === null && raw === null ? parseQuantity(i.name) : null;
      if (whole && whole.quantity !== null && whole.name.trim()) {
        return {
          name: whole.name, quantity: whole.quantity, quantity_max: whole.quantityMax, unit: whole.unit ?? whole.customUnit,
          note: whole.note ?? i.note ?? null, group_name: i.group?.trim() || null, original_text: i.name,
        };
      }
      return {
        name: i.name, quantity: i.quantity ?? null, quantity_max: null, unit: resolveUnit(raw) ?? raw, note: i.note ?? null,
        group_name: i.group?.trim() || null, original_text: null,
      };
    }),
    steps: [...(p.steps ?? [])].sort((a, b) => a.order - b.order)
      .map((s) => ({ text: s.text, timer_seconds: s.timer_seconds ?? detectTimer(s.text) })),
  };
}

/** Recette d'un fichier `.smartrecipes` → brouillon à enregistrer. */
export function archivedDraft(r: ArchivedRecipe): RecipeDraft {
  return {
    title: r.title, description: r.description ?? null, notes: r.notes ?? null, servings: r.servings ?? null, prep_time: r.prep_time_min ?? null,
    cook_time: r.cook_time_min ?? null, total_time: r.total_time_min ?? null, cuisine: r.cuisine ?? null, tags: r.tags,
    source_url: r.source_url ?? null, source_name: r.source_name ?? null, language: r.language ?? null,
    ingredients: r.ingredients.map((i) => ({
      name: i.name, quantity: i.quantity ?? null, quantity_max: i.quantity_max ?? null,
      unit: i.unit ?? i.custom_unit ?? null, note: i.note ?? null, group_name: i.group ?? null, original_text: i.original_text ?? null,
    })),
    steps: r.steps.map((s) => ({ text: s.text, timer_seconds: s.timer_seconds ?? null })),
  };
}

function nulls(n: number): null[] {
  return Array.from({ length: n }, () => null);
}

export async function saveDraft(db: SupabaseClient, owner: string, draft: RecipeDraft, untitled: string): Promise<string> {
  return saveRecipe(db, owner, { draft, ingredientIds: nulls(draft.ingredients.length), stepIds: nulls(draft.steps.length) }, null, "IMPORTED", untitled);
}

/**
 * Recette reçue dans un fichier : enregistrée avec sa difficulté, ses régimes et sa photo (une
 * photo illisible n'empêche pas l'import). Renvoie l'identifiant et si la photo a été gardée.
 */
export async function saveShared(
  db: SupabaseClient,
  owner: string,
  shared: SharedRecipe,
  untitled: string,
): Promise<{ id: string; photoFailed: boolean }> {
  const r = shared.recipe;
  const id = await saveDraft(db, owner, archivedDraft(r), untitled);
  const extra: Record<string, unknown> = {};
  if (r.difficulty && ["EASY", "MEDIUM", "HARD"].includes(r.difficulty)) extra.difficulty = r.difficulty;
  if (r.diet_flags.length) extra.diet_flags = r.diet_flags;
  if (Object.keys(extra).length) {
    await db.from("recipes").update({ ...extra, updated_at: new Date().toISOString() }).eq("id", id);
  }
  let photoFailed = false;
  if (shared.photo) {
    try {
      const { photo, thumb } = await fromFile(new Blob([new Uint8Array(shared.photo)]));
      await storePhoto(db, owner, id, photo, thumb, { source: "OWN" });
    } catch {
      photoFailed = true;
    }
  }
  return { id, photoFailed };
}
