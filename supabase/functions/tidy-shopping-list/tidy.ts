// functions/tidy-shopping-list/tidy.ts
// Rangement d'une liste de courses par Gemini (design §11.6) : regroupe les doublons et variantes
// d'un même produit, nettoie les noms (produit à acheter, sans préparation), additionne les
// quantités compatibles et range par rayon. Logique pure : entrée, prompt, schéma, validation.
// Garantie : chaque article d'entrée se retrouve dans exactement un groupe (rien n'est perdu ni
// inventé) ; un article oublié par le modèle est gardé tel quel.

import { z } from "zod";
import type { Validation } from "../_shared/gemini.ts";

export const AISLES = [
  "PRODUCE", "MEAT_FISH", "DAIRY", "BAKERY", "GROCERY", "SPICES", "FROZEN", "DRINKS", "HOUSEHOLD", "OTHER",
] as const;
export const UNITS = [
  "G", "KG", "MG", "ML", "CL", "DL", "L", "TSP", "TBSP", "CUP", "PIECE", "CLOVE", "SLICE", "PACKET", "BUNCH", "CAN",
  "PINCH",
] as const;
type Aisle = typeof AISLES[number];
type Unit = typeof UNITS[number];

export const MAX_ITEMS = 150;

export const TidyInputSchema = z.object({
  locale: z.enum(["fr", "en"]).default("fr"),
  items: z.array(z.object({
    id: z.string().min(1).max(64),
    name: z.string().trim().min(1).max(200),
    quantity: z.number().min(0).max(1_000_000).nullish(),
    unit: z.string().max(20).nullish(),
    aisle: z.string().max(20).nullish(),
    note: z.string().max(500).nullish(),
  })).min(2).max(MAX_ITEMS),
});
export type TidyInput = z.infer<typeof TidyInputSchema>;

/** Un article de la liste rangée et les articles d'entrée qu'il remplace. */
export interface TidyGroup {
  ids: string[];
  name: string;
  quantity: number | null;
  unit: Unit | null;
  aisle: Aisle;
  note: string | null;
}

export const TIDY_JSON_SCHEMA = {
  type: "object",
  required: ["items"],
  properties: {
    items: {
      type: "array",
      maxItems: MAX_ITEMS,
      items: {
        type: "object",
        required: ["ids", "name", "quantity", "unit", "aisle", "note"],
        properties: {
          ids: { type: "array", items: { type: "string" } },
          name: { type: "string" },
          quantity: { type: ["number", "null"] },
          unit: { type: ["string", "null"], enum: [...UNITS, null] },
          aisle: { type: "string", enum: [...AISLES] },
          note: { type: ["string", "null"] },
        },
      },
    },
  },
} as const;

export function tidyPrompt(input: TidyInput): string {
  const lines = input.items.map((i) =>
    JSON.stringify({ id: i.id, name: i.name, quantity: i.quantity ?? null, unit: i.unit ?? null, note: i.note ?? null })
  );
  const language = input.locale === "en" ? "anglais" : "français";
  return `Tu ranges une liste de courses issue de plusieurs recettes. Réponds UNIQUEMENT en JSON.
Règles :
1. Un article par produit : regroupe les doublons et les variantes d'un même produit
   (« gingembre (pelé et émincé) » et « gingembre frais (râpé) » → un seul « Gingembre frais »).
2. Nom : le produit tel qu'on l'achète, court, en ${language}, sans préparation ni découpe ni quantité
   (« Ail » et non « d'ail écrasées et hachées » ; « Oignon blanc » et non « oignon blanc, coupé en dés »).
3. Quantités : additionne celles d'un même produit ; convertis les unités compatibles (g/kg, ml/cl/l) ;
   si des unités ne se convertissent pas, garde la principale et mets le reste dans « note ».
   Quantité inconnue : null.
4. unit : un de ${UNITS.join(", ")}, ou null (quantité sans unité, ex. 3 œufs → quantity 3, unit null).
5. aisle (rayon) : un de ${AISLES.join(", ")}.
6. ids : les id d'entrée regroupés dans cet article. Chaque id d'entrée apparaît dans EXACTEMENT un article.
7. note : seulement une précision utile à l'achat (« bio », « 2 boîtes de 400 g »), sinon null.
N'ajoute aucun produit, n'en supprime aucun.

Articles (un objet JSON par ligne) :
${lines.join("\n")}`;
}

const isObj = (v: unknown): v is Record<string, unknown> => typeof v === "object" && v !== null && !Array.isArray(v);

function cleanName(v: unknown): string | null {
  if (typeof v !== "string") return null;
  const t = v.replace(/\s+/g, " ").trim().slice(0, 120);
  return t ? t.charAt(0).toUpperCase() + t.slice(1) : null;
}

function quantity(v: unknown): number | null {
  const n = typeof v === "number" ? v : typeof v === "string" ? Number(v.replace(",", ".")) : NaN;
  return Number.isFinite(n) && n > 0 && n <= 1_000_000 ? Math.round(n * 1000) / 1000 : null;
}

function unit(v: unknown): Unit | null {
  if (typeof v !== "string") return null;
  const u = v.trim().toUpperCase();
  return (UNITS as readonly string[]).includes(u) ? u as Unit : null;
}

function aisle(v: unknown, fallback: Aisle): Aisle {
  const a = typeof v === "string" ? v.trim().toUpperCase() : "";
  return (AISLES as readonly string[]).includes(a) ? a as Aisle : fallback;
}

/**
 * Réponse du modèle → groupes valides couvrant chaque article d'entrée une fois : id inconnus
 * ignorés, id en double gardés dans le premier groupe, articles oubliés ajoutés tels quels.
 */
export function validateTidy(raw: unknown, input: TidyInput): Validation<TidyGroup[]> {
  const list = isObj(raw) && Array.isArray(raw.items) ? raw.items : Array.isArray(raw) ? raw : null;
  if (!list) return { ok: false, reason: "schema_items_missing" };

  const byId = new Map(input.items.map((i) => [i.id, i]));
  const used = new Set<string>();
  const groups: TidyGroup[] = [];
  for (const entry of list) {
    if (!isObj(entry) || !Array.isArray(entry.ids)) continue;
    const ids = entry.ids.filter((id): id is string => typeof id === "string" && byId.has(id) && !used.has(id));
    if (ids.length === 0) continue;
    const first = byId.get(ids[0])!;
    const name = cleanName(entry.name) ?? cleanName(first.name)!;
    ids.forEach((id) => used.add(id));
    groups.push({
      ids,
      name,
      quantity: quantity(entry.quantity),
      unit: unit(entry.unit),
      aisle: aisle(entry.aisle, aisle(first.aisle, "OTHER")),
      note: typeof entry.note === "string" && entry.note.trim() ? entry.note.trim().slice(0, 200) : null,
    });
  }
  if (groups.length === 0) return { ok: false, reason: "schema_no_group" };

  // Rien ne se perd : un article oublié reste tel quel.
  for (const item of input.items) {
    if (used.has(item.id)) continue;
    groups.push({
      ids: [item.id],
      name: cleanName(item.name)!,
      quantity: quantity(item.quantity),
      unit: unit(item.unit),
      aisle: aisle(item.aisle, "OTHER"),
      note: item.note ?? null,
    });
  }
  return { ok: true, value: groups };
}
