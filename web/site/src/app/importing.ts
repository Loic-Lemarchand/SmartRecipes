// Import d'une recette (W10, site-web.md §3 bis), comme l'écran Importer de l'application : lien,
// texte collé, photos (plusieurs pages d'une recette, ou une recette par photo), vidéo (images
// extraites dans le navigateur) et fichier `.smartrecipes`. Les analyses passent par
// `parse-recipe` (mêmes quotas que l'application) ; rien n'est enregistré sans vérification, sauf
// « une recette par photo » et le fichier, qui enregistrent directement (comme les recettes « en
// cuisson » et la réception d'un fichier dans l'application).
import type { SupabaseClient } from "@supabase/supabase-js";
import type { RecipeDraft } from "@shared/bounds.ts";
import { type ArchivedRecipe, type SharedRecipe } from "@shared/archive.ts";
import { resolveUnit } from "@shared/ingredients.ts";
import { detectTimer } from "@shared/kitchen.ts";
import { analyzeLocally, parseLocally } from "@shared/localParse.ts";
import { parseQuantity } from "@shared/quantity.ts";
import { callFunction, FunctionError, type ParsedRecipe, saveRecipe } from "./data.ts";
import { storePhoto } from "./detail.ts";
import { fromFile } from "./photos.ts";

/** Comme parse-recipe : 6 images au plus, 2 Mo chacune. */
export const MAX_IMAGES = 6;
const MAX_IMAGE_BYTES = 2 * 1024 * 1024;
const IMAGE_SIDE = 1600;
export const TEXT_MIN = 20;
export const TEXT_MAX = 20_000;

export interface ImagePart {
  mime: "image/jpeg";
  data_base64: string;
}

async function call(db: SupabaseClient, body: Record<string, unknown>): Promise<ParsedRecipe> {
  const result = await callFunction<{ recipe: ParsedRecipe }>(db, "parse-recipe", body);
  if (!result?.recipe) throw new FunctionError("NO_RECIPE_FOUND");
  return result.recipe;
}

export function parseText(db: SupabaseClient, text: string, locale: string, knownTags: string[]): Promise<ParsedRecipe> {
  return call(db, { kind: "TEXT", text: text.trim().slice(0, TEXT_MAX), locale, known_tags: knownTags.slice(0, 200) });
}

/** Texte lu : par l'IA, ou par l'analyse locale quand l'IA n'a pas pu servir (`local`). */
export interface TextReading {
  recipe: ParsedRecipe;
  local: boolean;
}

/** IA hors d'atteinte : tout brouillon local vaut mieux que rien (ImportRepositoryImpl de l'application). */
const UNREACHABLE = new Set(["AI_UNAVAILABLE", "AI_TIMEOUT", "NETWORK", "QUOTA_EXCEEDED"]);

/**
 * Texte collé, comme l'application : l'IA d'abord ; si elle échoue, analyse locale sans IA pour ne
 * jamais bloquer l'import. « Aucune recette » et une session refusée restent définitifs. IA
 * injoignable : n'importe quel résultat local ; IA joignable mais réponse inutilisable : seulement
 * une analyse locale complète. Sinon l'erreur d'origine est relancée.
 */
export async function readText(db: SupabaseClient, text: string, locale: string, knownTags: string[]): Promise<TextReading> {
  try {
    return { recipe: await parseText(db, text, locale, knownTags), local: false };
  } catch (e) {
    const code = e instanceof FunctionError ? e.code : "NETWORK";
    if (code === "NO_RECIPE_FOUND" || code === "UNAUTHORIZED") throw e;
    const source = text.trim().slice(0, TEXT_MAX);
    const local = UNREACHABLE.has(code) || code.startsWith("HTTP_5") ? parseLocally(source) : localComplete(source);
    if (!local) throw e;
    return { recipe: local, local: true };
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

export function parseImages(db: SupabaseClient, images: ImagePart[], locale: string, knownTags: string[]): Promise<ParsedRecipe> {
  return call(db, { kind: "OCR", images: images.slice(0, MAX_IMAGES), locale, known_tags: knownTags.slice(0, 200) });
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
export async function videoFrames(file: Blob, count = MAX_IMAGES): Promise<ImagePart[]> {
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
    title: p.title ?? "", description: p.description ?? null, servings: p.servings ?? null, prep_time: p.prep_time ?? null,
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
    title: r.title, description: r.description ?? null, servings: r.servings ?? null, prep_time: r.prep_time_min ?? null,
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
