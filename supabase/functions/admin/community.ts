// functions/admin/community.ts
// Publication dans la Communauté depuis la console (tâche P12) : l'administrateur relit un lot de
// recettes préparé sur son PC (page « Lots ») et publie une recette à la fois. Pas d'IA : la relecture
// humaine remplace la revue automatique. Le contenu est revalidé ici (bornes, régimes, étiquettes),
// puis tout passe par community_submit_version (rôle service), comme une publication depuis l'appli.
// L'identifiant de la recette source est déterministe (UUID v5 de la clé de source) : republier la
// même recette ajoute une version à la même variante au lieu d'en créer une seconde.

import { z } from "zod";
import { AppError } from "../_shared/errors.ts";
import { safeDietFlags, safeDietTags } from "../_shared/diet.ts";
import { cleanTags } from "../_shared/tags.ts";
import type { PublicContent } from "../community-publish/content.ts";

/** Espace de noms des recettes importées par lot (UUID v5). */
export const NS_LOT_IMPORT = "6b0f8d2e-4c1a-4e7b-9a53-2f1d8c7e9b40";

export interface FamilyCandidate {
  id: string;
  title: string;
  similarity: number;
  variant_count: number;
}

export interface ImportArgs {
  author: string;
  sourceRecipeId: string;
  familyId: string | null;
  familyTitle: string;
  content: PublicContent;
  aiScore: number;
}

export interface CommunityDeps {
  familyCandidates(title: string, limit: number): Promise<FamilyCandidate[]>;
  submit(args: ImportArgs): Promise<{ variant_id: string; version_id: string; status: string }>;
  log(adminId: string, action: string, target: string | null, details: Record<string, unknown>): Promise<void>;
}

const DIETS = ["VEGETARIAN", "VEGAN", "GLUTEN_FREE", "LACTOSE_FREE", "NUT_FREE", "PORK_FREE"] as const;
const minutes = z.number().int().min(0).max(10_080).nullable();
const text = (max: number) => z.string().trim().max(max);
const optText = (max: number) => z.string().trim().max(max).nullable().transform((s) => (s ? s : null));

const ContentSchema = z.object({
  title: text(200).min(1),
  description: optText(4000),
  notes: optText(4000).optional(),
  servings: z.number().int().min(1).max(100).nullable(),
  prep_time: minutes,
  cook_time: minutes,
  total_time: minutes,
  difficulty: z.enum(["EASY", "MEDIUM", "HARD"]).nullable(),
  cuisine: optText(60),
  tags: z.array(z.string().max(40)).max(30),
  diet_flags: z.array(z.enum(DIETS)).max(DIETS.length),
  language: z.enum(["fr", "en"]),
  source_url: z.string().url().max(2000).nullable(),
  source_name: optText(200),
  ingredients: z.array(z.object({
    group_name: optText(80),
    quantity: z.number().positive().max(100_000).nullable(),
    quantity_max: z.number().positive().max(100_000).nullable(),
    unit: optText(20),
    name: text(200).min(1),
    note: optText(500),
  })).min(3).max(150),
  steps: z.array(z.object({
    text: text(4000).min(1),
    timer_seconds: z.number().int().min(1).max(86_400).nullable(),
  })).min(2).max(100),
  source_updated_at: z.string().datetime({ offset: true }),
});

export const CandidatesSchema = z.object({
  action: z.literal("community_candidates"),
  title: text(200).min(1),
});

export const ImportSchema = z.object({
  action: z.literal("community_import"),
  /** « site:identifiant », par exemple « l-academie-du-gout:10061_2 » (web/shared/lot.ts sourceKey). */
  source_key: z.string().regex(/^[a-z0-9-]{1,60}:[A-Za-z0-9_.-]{1,80}$/),
  family_id: z.string().uuid().nullable(),
  family_title: text(200).nullable(),
  ai_score: z.number().min(0).max(1),
  content: ContentSchema,
});

export const COMMUNITY_ACTIONS = new Set(["community_candidates", "community_import"]);

function bytesOf(uuid: string): Uint8Array {
  const hex = uuid.replace(/-/g, "");
  return Uint8Array.from({ length: 16 }, (_, i) => parseInt(hex.slice(i * 2, i * 2 + 2), 16));
}

/** RFC 9562 §5.5 (même calcul que web/shared/ids.ts). */
export async function uuidV5(namespace: string, name: string): Promise<string> {
  const ns = bytesOf(namespace);
  const bytes = new TextEncoder().encode(name);
  const input = new Uint8Array(ns.length + bytes.length);
  input.set(ns);
  input.set(bytes, ns.length);
  const hash = new Uint8Array(await crypto.subtle.digest("SHA-1", input)).slice(0, 16);
  hash[6] = (hash[6] & 0x0f) | 0x50;
  hash[8] = (hash[8] & 0x3f) | 0x80;
  const hex = [...hash].map((b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/** Contenu reçu → contenu publié : champs serveur imposés, régimes et étiquettes revérifiés. */
export function sanitizeContent(raw: z.infer<typeof ContentSchema>): PublicContent {
  const names = raw.ingredients.map((i) => [i.name, i.note].filter(Boolean).join(" "));
  for (const i of raw.ingredients) {
    if (i.quantity_max != null && (i.quantity == null || i.quantity_max < i.quantity)) {
      throw new AppError("INVALID_INPUT", { hint: "quantity_max" });
    }
    if (i.unit != null && i.quantity == null) throw new AppError("INVALID_INPUT", { hint: "unit_without_quantity" });
  }
  return {
    format: 1,
    title: raw.title,
    description: raw.description,
    notes: raw.notes ?? null,
    servings: raw.servings,
    prep_time: raw.prep_time,
    cook_time: raw.cook_time,
    total_time: raw.total_time,
    difficulty: raw.difficulty,
    cuisine: raw.cuisine,
    tags: safeDietTags(cleanTags(raw.tags, 30), names),
    diet_flags: safeDietFlags([...new Set(raw.diet_flags)], names),
    language: raw.language,
    origin: "IMPORTED",
    source_url: raw.source_url,
    source_name: raw.source_name,
    ingredients: raw.ingredients,
    steps: raw.steps,
    thumb_path: null,
    image_credit: null,
    source_updated_at: raw.source_updated_at,
  };
}

/** Actions « community_* » de la fonction admin (l'appelant a déjà passé admin_require). */
export async function handleCommunity(
  adminId: string,
  body: Record<string, unknown>,
  deps: CommunityDeps,
): Promise<Record<string, unknown>> {
  if (body.action === "community_candidates") {
    const parsed = CandidatesSchema.safeParse(body);
    if (!parsed.success) throw new AppError("INVALID_INPUT");
    return { candidates: await deps.familyCandidates(parsed.data.title, 5) };
  }
  const parsed = ImportSchema.safeParse(body);
  if (!parsed.success) {
    throw new AppError("INVALID_INPUT", { hint: parsed.error.issues[0]?.path.join(".") || "content" });
  }
  const req = parsed.data;
  const content = sanitizeContent(req.content);
  const sourceRecipeId = await uuidV5(NS_LOT_IMPORT, req.source_key);
  const result = await deps.submit({
    author: adminId,
    sourceRecipeId,
    familyId: req.family_id,
    familyTitle: req.family_title || content.title,
    content,
    aiScore: req.ai_score,
  });
  await deps.log(adminId, "community.import", null, {
    source_key: req.source_key, variant_id: result.variant_id, version_id: result.version_id, status: result.status,
  });
  return { ...result, source_recipe_id: sourceRecipeId, content };
}
