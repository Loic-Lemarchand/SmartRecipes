// tools/resilience/mock-gemini.ts
// Faux Gemini pour les essais de résistance sur la pile locale (jamais en production).
// Répond à toutes les fonctions IA avec des données conformes au schéma JSON demandé, et peut
// simuler les pannes : lenteur, erreurs 500 / 429, réponse illisible, refus de sécurité.
//
//   deno run --allow-net tools/resilience/mock-gemini.ts            (port 8787)
//   curl "http://localhost:8787/__mode?m=slow&delay=30000"           (réponses lentes)
//   curl "http://localhost:8787/__mode?m=ok"                         (retour à la normale)
//   curl "http://localhost:8787/__stats"                             (appels reçus, par mode)
//
// Modes : ok, slow (delay ms), error500, error429, garbage (JSON invalide), safety (réponse
// bloquée), empty (aucune recette : listes vides). Les fonctions pointent ici avec
// GEMINI_BASE_URL=http://host.docker.internal:8787 (voir functions.env).

type Json = null | boolean | number | string | Json[] | { [key: string]: Json };
type Schema = {
  type?: string | string[];
  enum?: Json[];
  properties?: Record<string, Schema>;
  required?: string[];
  items?: Schema;
  minItems?: number;
  maxItems?: number;
  minimum?: number;
  maximum?: number;
  minLength?: number;
  maxLength?: number;
};

const port = Number(Deno.env.get("PORT") ?? "8787");
let mode = "ok";
let delayMs = 0;
const stats: Record<string, number> = {};

const INGREDIENTS = ["farine", "lait", "œufs", "sucre", "beurre", "sel"];
const STEPS = ["Mélanger la farine et les œufs.", "Ajouter le lait peu à peu.", "Cuire 10 minutes à feu moyen."];
const SVG =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><circle cx="50" cy="50" r="40" fill="#e9a23b"/></svg>';

function pickType(schema: Schema): string {
  const types = Array.isArray(schema.type) ? schema.type : [schema.type ?? "object"];
  return types.find((t) => t !== "null") ?? "null";
}

function nullable(schema: Schema): boolean {
  return Array.isArray(schema.type) && schema.type.includes("null");
}

/** Champs texte facultatifs laissés vides (adresses, notes) : une valeur inventée serait suspecte. */
const NULLABLE_EMPTY = /url|note|group|source|cuisine|image|hint|reason/i;

function sample(schema: Schema, key = "", index = 0, empty = false): Json {
  if (schema.enum) return schema.enum.find((v) => v !== null) ?? null;
  const type = pickType(schema);
  if (nullable(schema) && NULLABLE_EMPTY.test(key)) return null;
  switch (type) {
    case "object": {
      const out: Record<string, Json> = {};
      for (const [name, prop] of Object.entries(schema.properties ?? {})) out[name] = sample(prop, name, index, empty);
      return out;
    }
    case "array": {
      const item = schema.items ?? {};
      if (item.enum) return [];
      const min = schema.minItems ?? 0;
      const wanted = empty ? min : Math.max(min, /tag/i.test(key) ? 2 : 3);
      const count = Math.min(wanted, schema.maxItems ?? wanted);
      return Array.from({ length: count }, (_, i) => sample(item, key.replace(/s$/, ""), i, empty));
    }
    case "string":
      return text(key, index, schema);
    case "integer":
    case "number":
      return number(key, index, schema, type === "integer");
    case "boolean":
      return false;
    default:
      return null;
  }
}

function text(key: string, index: number, schema: Schema): string {
  const value = (() => {
    if (/^title$|family|dish/i.test(key)) return "Crêpes du faux Gemini";
    if (/ingredient|^name$/i.test(key)) return INGREDIENTS[index % INGREDIENTS.length];
    if (/step|^text$|instruction/i.test(key)) return STEPS[index % STEPS.length];
    if (/tag/i.test(key)) return ["dessert", "rapide", "facile"][index % 3];
    if (/unit/i.test(key)) return "g";
    if (/language|locale/i.test(key)) return "fr";
    if (/svg/i.test(key)) return SVG;
    if (/aisle|rayon/i.test(key)) return "GROCERY";
    if (/description|answer|summary|comment/i.test(key)) return "Réponse simulée pour les essais.";
    if (/id$/i.test(key)) return String(index);
    return "essai";
  })();
  const min = schema.minLength ?? 0;
  const max = schema.maxLength ?? value.length;
  return value.padEnd(min, ".").slice(0, Math.max(max, min));
}

function number(key: string, index: number, schema: Schema, integer: boolean): number {
  const guess = (() => {
    if (/score|confidence/i.test(key)) return 0.9;
    if (/match/i.test(key)) return 0;
    if (/order|position|index/i.test(key)) return index + 1;
    if (/serving|people/i.test(key)) return 4;
    if (/time|minute/i.test(key)) return 15;
    if (/timer|second/i.test(key)) return 600;
    if (/quantity/i.test(key)) return [250, 50, 3, 40, 30, 1][index % 6];
    if (/kcal|calor/i.test(key)) return 420;
    return 1;
  })();
  const bounded = Math.min(Math.max(guess, schema.minimum ?? -Infinity), schema.maximum ?? Infinity);
  return integer ? Math.round(bounded) : bounded;
}

/** Schéma demandé : `responseJsonSchema`, sinon celui recopié à la fin de la consigne. */
function requestedSchema(body: Record<string, unknown>): Schema {
  const config = body.generationConfig as { responseJsonSchema?: Schema } | undefined;
  if (config?.responseJsonSchema) return config.responseJsonSchema;
  const parts = (body.contents as { parts?: { text?: string }[] }[] | undefined)?.[0]?.parts ?? [];
  const prompt = parts.map((p) => p.text ?? "").join("\n");
  const marker = prompt.lastIndexOf("Schéma JSON attendu");
  if (marker >= 0) {
    const start = prompt.indexOf("{", marker);
    try {
      return JSON.parse(prompt.slice(start)) as Schema;
    } catch {
      // consigne sans schéma lisible : objet vide
    }
  }
  return { type: "object", properties: {} };
}

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

function json(value: unknown, status = 200): Response {
  return new Response(JSON.stringify(value), { status, headers: { "content-type": "application/json" } });
}

Deno.serve({ port }, async (request) => {
  const url = new URL(request.url);
  if (url.pathname === "/__mode") {
    mode = url.searchParams.get("m") ?? "ok";
    delayMs = Number(url.searchParams.get("delay") ?? "0");
    return json({ mode, delayMs });
  }
  if (url.pathname === "/__stats") return json({ mode, delayMs, stats });
  if (url.pathname.endsWith("/models")) {
    return json({ models: [{ name: "models/gemini-2.5-flash", supportedGenerationMethods: ["generateContent"] }] });
  }
  if (!url.pathname.endsWith(":generateContent")) return json({ error: { message: "not found" } }, 404);

  stats[mode] = (stats[mode] ?? 0) + 1;
  const body = await request.json().catch(() => ({})) as Record<string, unknown>;
  if (mode === "slow") await sleep(delayMs || 30_000);
  if (mode === "error500") return json({ error: { code: 500, message: "internal", status: "INTERNAL" } }, 500);
  if (mode === "error429") {
    return json({ error: { code: 429, message: "quota", status: "RESOURCE_EXHAUSTED" } }, 429);
  }
  if (mode === "garbage") {
    return json({ candidates: [{ finishReason: "STOP", content: { parts: [{ text: "{pas du json" }] } }] });
  }
  if (mode === "safety") return json({ candidates: [{ finishReason: "SAFETY", content: { parts: [] } }] });
  const value = sample(requestedSchema(body), "", 0, mode === "empty");
  return json({ candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(value) }] } }] });
});

console.log(`faux Gemini sur http://localhost:${port} (mode ${mode})`);
