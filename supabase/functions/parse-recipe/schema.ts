// functions/parse-recipe/schema.ts
// Schéma d'entrée et de sortie (zod) + schéma JSON strict pour Gemini (design §6.2).

import { z } from "zod";

// --- Entrée ---
/** Images par import (pages d'un livre, captures d'écran successives). */
export const MAX_IMAGES = 6;
/** Taille maximale d'une image : 2 Mo décodés (le téléphone envoie ~300 à 700 Ko). */
export const MAX_IMAGE_BYTES = 2 * 1024 * 1024;

const ImageSchema = z.object({
  mime: z.enum(["image/jpeg", "image/png", "image/webp"]).default("image/jpeg"),
  data_base64: z.string().min(16).max(Math.ceil(MAX_IMAGE_BYTES / 3) * 4).regex(/^[A-Za-z0-9+/]+=*$/),
});

/** Un livre de recettes entier ; un long texte est parcouru par morceaux (several.ts). */
export const MAX_TEXT = 400_000;

export const InputSchema = z.object({
  kind: z.enum(["TEXT", "URL", "OCR"]),
  // Pas de trim : les positions renvoyées (`choices`) se rapportent au texte tel qu'il a été envoyé.
  text: z.string().max(MAX_TEXT).refine((t) => t.trim().length >= 20).optional(),
  url: z.string().max(2048).optional(),
  /** Ancien format d'une image unique (OCR) ; [images] est préféré. */
  image: ImageSchema.optional(),
  images: z.array(ImageSchema).max(MAX_IMAGES).optional(),
  /** Étiquettes déjà employées par l'utilisateur : Gemini les reprend (filtres cohérents). */
  known_tags: z.array(z.string().max(60)).max(200).optional(),
  /** L'application sait proposer un choix : plusieurs recettes → `choices` au lieu d'une recette. */
  multi: z.boolean().default(false),
  /** Recette choisie dans une source qui en contient plusieurs. */
  only: z.string().trim().min(1).max(200).optional(),
  locale: z.enum(["fr", "en"]).default("fr"),
  unit_system: z.enum(["METRIC", "IMPERIAL"]).default("METRIC"),
}).refine(
  (v) => {
    const images = (v.images?.length ?? 0) + (v.image ? 1 : 0);
    if (images > MAX_IMAGES) return false;
    if (v.kind === "URL") return !!v.url;
    if (v.kind === "TEXT") return !!v.text && images === 0;
    return !!v.text || images > 0; // OCR : images et/ou texte reconnu
  },
  { message: "text requis pour TEXT, url pour URL, images ou text pour OCR (6 images au plus)" },
);

export type ParseInput = z.infer<typeof InputSchema>;

// --- Sortie (ParsedRecipe) ---
export const IngredientSchema = z.object({
  quantity: z.number().min(0).max(100_000).nullable(),
  unit: z.string().max(20).nullable(),
  name: z.string().min(1).max(200),
  note: z.string().max(500).nullable(),
  group: z.string().max(80).nullable(),
});

export const StepSchema = z.object({
  order: z.number().int().min(1),
  text: z.string().min(1).max(4000),
  timer_seconds: z.number().int().min(1).max(86_400).optional(),
});

export const DIET_FLAGS = [
  "VEGETARIAN",
  "VEGAN",
  "GLUTEN_FREE",
  "LACTOSE_FREE",
  "NUT_FREE",
  "PORK_FREE",
] as const;

export const ParsedRecipeSchema = z.object({
  title: z.string().max(200).nullable(),
  description: z.string().max(4000).nullable(),
  /** Conseils, astuces, variantes, conservation : une ligne par note, jamais dans les étapes. */
  notes: z.string().max(4000).nullable(),
  servings: z.number().int().min(1).max(100).nullable(),
  prep_time: z.number().int().min(0).max(10_080).nullable(),
  cook_time: z.number().int().min(0).max(10_080).nullable(),
  total_time: z.number().int().min(0).max(10_080).nullable(),
  difficulty: z.enum(["EASY", "MEDIUM", "HARD"]).nullable(),
  ingredients: z.array(IngredientSchema).max(150),
  steps: z.array(StepSchema).max(100),
  tags: z.array(z.string().min(1).max(40)).max(30),
  cuisine: z.string().max(60).nullable(),
  diet_flags: z.array(z.enum(DIET_FLAGS)),
  image_url: z.string().max(2048).nullable(),
  source_url: z.string().max(2048).nullable(),
  source_name: z.string().max(200).nullable(),
  language: z.string().regex(/^[a-z]{2}$/).nullable(),
  confidence: z.number().min(0).max(1),
});

export type ParsedRecipe = z.infer<typeof ParsedRecipeSchema>;

/** Schéma JSON strict transmis à Gemini (responseJsonSchema). */
export const GEMINI_JSON_SCHEMA = {
  type: "object",
  additionalProperties: false,
  required: [
    "title", "description", "notes", "servings", "prep_time", "cook_time", "total_time", "difficulty",
    "ingredients", "steps", "tags", "cuisine", "diet_flags", "image_url", "source_url",
    "source_name", "language", "confidence",
  ],
  properties: {
    title: { type: ["string", "null"], maxLength: 200 },
    description: { type: ["string", "null"], maxLength: 4000 },
    notes: { type: ["string", "null"], maxLength: 4000 },
    servings: { type: ["integer", "null"], minimum: 1, maximum: 100 },
    prep_time: { type: ["integer", "null"], minimum: 0, maximum: 10080 },
    cook_time: { type: ["integer", "null"], minimum: 0, maximum: 10080 },
    total_time: { type: ["integer", "null"], minimum: 0, maximum: 10080 },
    difficulty: { type: ["string", "null"], enum: ["EASY", "MEDIUM", "HARD", null] },
    ingredients: {
      type: "array",
      maxItems: 150,
      items: {
        type: "object",
        additionalProperties: false,
        required: ["quantity", "unit", "name", "note", "group"],
        properties: {
          quantity: { type: ["number", "null"], minimum: 0, maximum: 100000 },
          unit: { type: ["string", "null"], maxLength: 20 },
          name: { type: "string", minLength: 1, maxLength: 200 },
          note: { type: ["string", "null"], maxLength: 500 },
          group: { type: ["string", "null"], maxLength: 80 },
        },
      },
    },
    steps: {
      type: "array",
      maxItems: 100,
      items: {
        type: "object",
        additionalProperties: false,
        required: ["order", "text"],
        properties: {
          order: { type: "integer", minimum: 1 },
          text: { type: "string", minLength: 1, maxLength: 4000 },
          timer_seconds: { type: "integer", minimum: 1, maximum: 86400 },
        },
      },
    },
    tags: { type: "array", maxItems: 30, items: { type: "string", minLength: 1, maxLength: 40 } },
    cuisine: { type: ["string", "null"], maxLength: 60 },
    diet_flags: { type: "array", items: { type: "string", enum: DIET_FLAGS } },
    image_url: { type: ["string", "null"], maxLength: 2048 },
    source_url: { type: ["string", "null"], maxLength: 2048 },
    source_name: { type: ["string", "null"], maxLength: 200 },
    language: { type: ["string", "null"], pattern: "^[a-z]{2}$" },
    confidence: { type: "number", minimum: 0, maximum: 1 },
  },
} as const;
