// functions/_shared/gemini.ts
// Appel Gemini robuste et générique (design §6.2), partagé par parse-recipe et tidy-shopping-list.
// Chaque tâche fournit son prompt, son schéma JSON et sa validation tolérante ; ce module gère :
// - modèles FIGÉS par gamme et filtrés par model-guard.ts (garde-fou de coût, 2026-11-08) : un modèle retiré (404), saturé (429)
//   ou en erreur (5xx) passe au suivant ;
// - réflexion minimale adaptée à la famille (Gemini 3 : niveau « low », 2.5 : budget 0) ; si Google
//   refuse un réglage (400), nouvel essai sans CE réglage (déduit du message), sinon d'abord sans la
//   réflexion puis sans le schéma ; le réglage qui marche est retenu par modèle (instance chaude) ;
//   sans schéma imposé, le schéma est décrit dans le prompt ;
// - réponse nettoyée par la tâche (`validate`) au lieu d'être rejetée en bloc ;
// - échecs définitifs (clé refusée, région non prise en charge) : arrêt immédiat.
// Toutes les erreurs portent une raison courte et sans contenu (`hint`) pour le diagnostic.
// Le remboursement du quota est géré par l'appelant.

import { AppError } from "./errors.ts";
import { addUsage, emptyUsage, type Usage } from "./usage.ts";
import { allowedOnly, isAllowedModel } from "./model-guard.ts";

/** Retire les clôtures Markdown (```json … ```) qu'un modèle ajoute parfois autour du JSON. */
export function stripFences(text: string): string {
  const t = text.trim();
  const fenced = t.match(/^```(?:json)?\s*([\s\S]*?)\s*```$/i);
  if (fenced) return fenced[1];
  // Texte autour de l'objet : garder du premier « { » au dernier « } ».
  const start = t.indexOf("{");
  const end = t.lastIndexOf("}");
  return start >= 0 && end > start ? t.slice(start, end + 1) : t;
}

/** Résultat de la validation d'une réponse : valeur nettoyée, ou raison courte du refus. */
export type Validation<T> = { ok: true; value: T } | { ok: false; reason: string };

/** Une tâche JSON pour Gemini : prompt complet, schéma attendu, validation tolérante. */
export interface JsonTask<T> {
  prompt: string;
  schema: Record<string, unknown>;
  validate: (raw: unknown) => Validation<T>;
  /** Ancien format : une image JPEG en base64 (équivaut à `images: [{mime: "image/jpeg", data}]`). */
  imageBase64?: string;
  /** Images jointes, dans l'ordre (photos, captures d'écran), placées avant le prompt. */
  images?: InlineImage[];
  /** Délai par essai et budget total (ms) ; lire des images demande plus de temps que du texte. */
  attemptTimeoutMs?: number;
  budgetMs?: number;
  /**
   * Gamme de modèle (coût de l'IA, 2026-11-07) : « light » pour les petites tâches (étiquettes,
   * mots-clés, nutrition, assistant, rangement des courses, dessin SVG) sur Flash-Lite, ~6 fois
   * moins cher ; « standard » (défaut) pour lire une recette, des photos ou en inventer une.
   */
  tier?: Tier;
}

export type Tier = "light" | "standard";

/** Image transmise telle quelle à Gemini (partie `inline_data`). */
export interface InlineImage {
  mime: string;
  data: string;
}

/**
 * Adresse de l'API Gemini. `GEMINI_BASE_URL` ne sert qu'aux essais sur la pile locale (faux Gemini
 * de `tools/resilience`) ; jamais défini en production.
 */
export function geminiBaseUrl(): string {
  return (Deno.env.get("GEMINI_BASE_URL") || "https://generativelanguage.googleapis.com").replace(/\/+$/, "");
}

/**
 * Modèles adaptés à chaque gamme, essayés dans l'ordre (figés le 2026-11-08, garde-fou de coût) :
 * plus d'alias « latest » ni de modèles découverts chez Google, qui menaient à Gemini 3.x Flash
 * (5 à 10 fois plus cher). Les replis sont tous MOINS chers que le premier choix.
 * - « standard » : lire une recette (texte, page, photos), en inventer une, scanner le frigo ;
 * - « light » : étiquettes, mots-clés, nutrition, questions, rangement des courses, dessin SVG.
 */
export const FALLBACK_MODELS = ["gemini-2.5-flash", "gemini-3.1-flash-lite", "gemini-3.1-flash-lite-preview", "gemini-2.5-flash-lite"];
// Gemini 3 répond en quelques secondes avec une réflexion « low », mais une longue recette peut
// demander plus : 20 s par essai, 40 s au total (le téléphone attend 60 s).
const ATTEMPT_TIMEOUT_MS = 20_000;
const TOTAL_BUDGET_MS = 40_000;

/** Interface d'appel réseau, injectable pour les tests (branche IA mockée). */
export interface GeminiHttp {
  (url: string, init: RequestInit): Promise<Response>;
}

/** Issue d'un essai : recette, ou décision pour la suite. */
type Attempt<T = never> =
  | { kind: "ok"; value: T }
  | { kind: "relax"; reason: string; drop: Drop } // réglage refusé : même modèle sans ce réglage
  | { kind: "next"; reason: string; transient: boolean } // passer au modèle suivant
  | { kind: "fatal"; error: AppError };

/** Plus de découverte de modèles chez Google (garde-fou de coût, 2026-11-08) ; gardé pour les tests. */
export function resetModelDiscovery(): void {}

/** Petites tâches : Flash-Lite, puis équivalents aussi bon marché. */
export const LIGHT_MODELS = ["gemini-2.5-flash-lite", "gemini-2.0-flash-lite", "gemini-3.1-flash-lite"];

/**
 * Liste ordonnée et dédoublonnée, réservée aux modèles AUTORISÉS (model-guard.ts) :
 * - « standard » : GEMINI_MODEL (s'il est autorisé), puis [FALLBACK_MODELS] ;
 * - « light » : GEMINI_MODEL_LIGHT (s'il est autorisé), puis [LIGHT_MODELS] seuls : une petite
 *   tâche ne monte jamais sur le modèle standard.
 * Un secret qui nomme un modèle non autorisé est ignoré (journalisé), jamais appelé.
 */
export function modelChain(
  env = Deno.env.get("GEMINI_MODEL"),
  tier: Tier = "standard",
  lightEnv = Deno.env.get("GEMINI_MODEL_LIGHT"),
): string[] {
  const split = (value: string | undefined) => (value ?? "").split(",").map((m) => m.trim()).filter(Boolean);
  const wanted = tier === "light" ? [...split(lightEnv), ...LIGHT_MODELS] : [...split(env), ...FALLBACK_MODELS];
  const { allowed, blocked } = allowedOnly([...new Set(wanted)]);
  if (blocked.length > 0) console.warn(JSON.stringify({ event: "model_blocked", models: blocked.slice(0, 5) }));
  return allowed;
}

const shortName = (model: string): string => model.replace(/^gemini-/, "");

/**
 * Abréviation d'un essai pour le diagnostic : « 2.5-flash:404@180 », « 3.8-flash~t:timeout@12000 »
 * (~t = sans réglage de réflexion, ~s = sans schéma imposé, ~ = sans les deux ; @ = durée en ms ;
 * « 400t » = refus visant la réflexion, « 400s » le schéma, « 400u » message générique).
 */
function trailEntry(model: string, mode: Mode, reason: string, ms: number): string {
  const http = reason.match(/^gemini_http_(\d+)_[A-Z_]+?_(thinking|schema|unknown)(-[a-z_.]+)?$/);
  const code = http
    ? `${http[1]}${http[2][0]}${http[3] ?? ""}`
    : reason.match(/^gemini_http_(\d+)/)?.[1] ?? reason.split("_")[0];
  const marker = mode.schema && mode.thinking ? "" : mode.schema ? "~t" : mode.thinking ? "~s" : "~";
  return `${shortName(model)}${marker}:${code}@${Math.round(ms)}`;
}

/** Réponse inutilisable (vide, JSON illisible, hors schéma) : réessayer avec le schéma décrit dans le prompt. */
function answerProblem(mode: Mode, reason: string): Attempt {
  return mode.schema ? { kind: "relax", reason, drop: "schema" } : { kind: "next", reason, transient: false };
}

/**
 * Recette et trace des essais (« d:… » modèles découverts, puis « modèle:résultat@ms ») ; jetons
 * consommés par tous les essais (coût de l'IA).
 */
export interface JsonOutcome<T> {
  value: T;
  trace: string;
  usage?: Usage;
}

export async function callGeminiJson<T>(
  task: JsonTask<T>,
  http: GeminiHttp = fetch,
  now: () => number = Date.now,
  usage: Usage = emptyUsage("gemini"),
): Promise<JsonOutcome<T>> {
  const apiKey = Deno.env.get("GEMINI_API_KEY");
  if (!apiKey) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: "gemini_key_missing" });

  const deadline = now() + (task.budgetMs ?? TOTAL_BUDGET_MS);
  const attemptTimeout = task.attemptTimeoutMs ?? ATTEMPT_TIMEOUT_MS;
  const chain = modelChain(Deno.env.get("GEMINI_MODEL"), task.tier ?? "standard");
  const trail: string[] = [];
  let lastReason = "no_attempt";
  let allTransient = true;

  // Modèles retirés par Google (404) récemment : sautés, sauf s'il ne reste qu'eux.
  const usable = chain.filter((m) => (retiredUntil.get(m) ?? 0) <= now());
  for (const model of usable.length > 0 ? usable : chain) {
    let mode: Mode | null = workingModes.get(model) ?? ladderFor(model)[0];
    const refused = new Set<keyof Mode>();
    for (let tries = 0; mode && tries < LADDER.length; tries++) {
      const remaining = deadline - now();
      if (remaining <= 0) break;
      const started = now();
      const result: Attempt<T> = await attempt(
        http,
        apiKey,
        model,
        mode,
        task,
        Math.min(attemptTimeout, remaining),
        usage,
      );
      const ms = now() - started;
      if (result.kind === "ok") {
        trail.push(trailEntry(model, mode, "ok", ms));
        workingModes.set(model, mode);
        usage.model = model;
        return { value: result.value, trace: trail.join(","), usage };
      }
      if (result.kind === "fatal") throw result.error;
      lastReason = result.reason;
      trail.push(trailEntry(model, mode, result.reason, ms));
      if (result.kind === "next") {
        if (result.reason.startsWith("gemini_http_404")) retiredUntil.set(model, now() + RETIRED_TTL_MS);
        allTransient &&= result.transient;
        mode = null; // modèle suivant
      } else {
        allTransient = false;
        mode = nextMode(model, mode, result.drop, refused); // même modèle, sans le réglage refusé
      }
    }
    if (deadline - now() <= 0) break;
  }

  // Raison : la dernière en clair, puis la trace de tous les essais.
  const reason = `${lastReason}|${trail.join(",")}`;
  if (lastReason.startsWith("timeout")) throw new AppError("AI_TIMEOUT", { hint: hint(reason) });
  if (allTransient) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60, hint: hint(reason) });
  throw invalid(reason);
}

/** Réglages d'un essai : schéma JSON imposé par l'API, réflexion réduite au minimum. */
export interface Mode {
  schema: boolean;
  thinking: boolean;
}
/**
 * Échelle des réglages, du plus contraint au plus simple. Gemini 3.8 refuse par exemple le schéma
 * imposé mais accepte la réflexion « low » : il faut pouvoir revenir à « réflexion sans schéma ».
 */
export const LADDER: readonly Mode[] = [
  { schema: true, thinking: true },
  { schema: true, thinking: false },
  { schema: false, thinking: true },
  { schema: false, thinking: false },
];

/**
 * Gemini 3 et suivants refusent notre schéma imposé (400 générique, constaté sur 3.6 à 3.8) :
 * ils commencent sans schéma (décrit dans le prompt, réponse nettoyée), avec réflexion « low ».
 * Chaque requête tombant sur une instance neuve, la mémoire des réglages ne suffit pas.
 */
const LADDER_V3: readonly Mode[] = [
  { schema: false, thinking: true },
  { schema: false, thinking: false },
  { schema: true, thinking: true },
  { schema: true, thinking: false },
];

export function ladderFor(model: string): readonly Mode[] {
  return versionOf(model) >= 3 ? LADDER_V3 : LADDER;
}

/** Réglages qui ont marché pour chaque modèle (instance chaude) : on y va directement ensuite. */
const workingModes = new Map<string, Mode>();

/**
 * Modèles retirés (404) mémorisés 6 h par instance (2026-11-08) : chaque appel perdait 150 à 300 ms
 * par modèle retiré avant d'atteindre celui qui répond. L'ordre de la chaîne reste celui choisi.
 */
const RETIRED_TTL_MS = 6 * 60 * 60 * 1000;
const retiredUntil = new Map<string, number>();

/** Vide la mémoire des réglages et des modèles retirés (tests). */
export function resetWorkingModes(): void {
  workingModes.clear();
  retiredUntil.clear();
}

/**
 * Réglage visé par un refus : celui que cite Google, ou « inconnu » (message générique) ; dans ce
 * cas on descend simplement l'échelle.
 */
export type Drop = "thinking" | "schema" | "unknown";

/**
 * Barreau suivant de l'échelle après un refus : un réglage cité est exclu pour la suite ; un
 * modèle sans réglage de réflexion (2.0, alias) saute les barreaux qui ne diffèrent que par elle.
 * Null s'il ne reste rien à essayer.
 */
export function nextMode(model: string, current: Mode, drop: Drop, refused: Set<keyof Mode>): Mode | null {
  if (drop !== "unknown") refused.add(drop);
  const thinkable = thinkingConfigFor(model) !== undefined;
  const effective = (m: Mode) => `${m.schema}/${m.thinking && thinkable}`;
  const ladder = ladderFor(model);
  const start = ladder.findIndex((m) => m.schema === current.schema && m.thinking === current.thinking) + 1;
  for (const candidate of ladder.slice(start)) {
    if (refused.has("thinking") && candidate.thinking && thinkable) continue;
    if (refused.has("schema") && candidate.schema) continue;
    if (effective(candidate) === effective(current)) continue;
    return candidate;
  }
  return null;
}

const versionOf = (model: string): number => Number(model.match(/gemini-(\d+(?:\.\d+)?)/)?.[1] ?? "0");

/**
 * Réflexion minimale selon la famille : Gemini 3 et suivants se règlent par niveau (« low »,
 * accepté par tous), Gemini 2.5 par budget (0 = désactivée) ; 2.0 et les alias sans version
 * n'en reçoivent pas.
 */
export function thinkingConfigFor(model: string): Record<string, unknown> | undefined {
  const version = versionOf(model);
  if (version >= 3) return { thinkingLevel: "low" };
  if (version >= 2.5) return { thinkingBudget: 0 };
  return undefined;
}

async function attempt<T>(
  http: GeminiHttp,
  apiKey: string,
  model: string,
  mode: Mode,
  task: JsonTask<T>,
  timeoutMs: number,
  usage: Usage = emptyUsage("gemini"),
): Promise<Attempt<T>> {
  const prompt = task.prompt +
    (mode.schema ? "" : `\n\nSchéma JSON attendu (respecte exactement ces clés) :\n${JSON.stringify(task.schema)}`);
  // Images d'abord, puis la consigne (recommandation de Google pour les entrées multimodales).
  const images: InlineImage[] = [
    ...(task.imageBase64 ? [{ mime: "image/jpeg", data: task.imageBase64 }] : []),
    ...(task.images ?? []),
  ];
  const contentParts: unknown[] = [
    ...images.map((image) => ({ inline_data: { mime_type: image.mime, data: image.data } })),
    { text: prompt },
  ];
  const generationConfig: Record<string, unknown> = {
    responseMimeType: "application/json",
    temperature: 0.2,
    maxOutputTokens: 8192,
  };
  if (mode.schema) generationConfig.responseJsonSchema = task.schema;
  const thinking = mode.thinking ? thinkingConfigFor(model) : undefined;
  if (thinking) generationConfig.thinkingConfig = thinking;

  // Dernier rempart avant le réseau : un modèle non autorisé n'est jamais appelé.
  if (!isAllowedModel(model)) return { kind: "next", reason: "model_blocked", transient: false };
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  let response: Response;
  try {
    response = await http(
      `${geminiBaseUrl()}/v1beta/models/${model}:generateContent`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey },
        body: JSON.stringify({ contents: [{ role: "user", parts: contentParts }], generationConfig }),
        signal: controller.signal,
      },
    );
  } catch (e) {
    const aborted = e instanceof DOMException && e.name === "AbortError";
    return { kind: "next", reason: aborted ? "timeout" : "network", transient: true };
  } finally {
    clearTimeout(timer);
  }

  if (!response.ok) return classifyHttpError(response.status, await response.json().catch(() => null));

  const json = await response.json().catch(() => null);
  addUsage(usage, { model, ...geminiUsage(json) });
  const candidate = json?.candidates?.[0];
  const finishReason: string | undefined = candidate?.finishReason;
  const text = candidate?.content?.parts?.find((p: { text?: unknown }) => typeof p?.text === "string")?.text;

  if (finishReason && ["SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII"].includes(finishReason)) {
    return { kind: "fatal", error: invalid(`finish_${finishReason}`) };
  }
  if (json?.promptFeedback?.blockReason) return { kind: "fatal", error: invalid("prompt_blocked") };
  if (typeof text !== "string") return answerProblem(mode, "no_text");

  let parsed: unknown;
  try {
    parsed = JSON.parse(stripFences(text));
  } catch {
    // JSON coupé (MAX_TOKENS) ou texte libre : un autre essai peut réussir.
    return answerProblem(mode, `json_parse_${finishReason ?? "none"}`);
  }
  const result = task.validate(parsed);
  return result.ok ? { kind: "ok", value: result.value } : answerProblem(mode, result.reason);
}

/** Jetons d'une réponse Gemini (`usageMetadata`) ; zéros si absents. */
export function geminiUsage(json: unknown): Partial<Usage> {
  // deno-lint-ignore no-explicit-any
  const meta = (json as any)?.usageMetadata;
  const n = (v: unknown) => (typeof v === "number" && Number.isFinite(v) && v > 0 ? Math.round(v) : 0);
  return {
    inputTokens: n(meta?.promptTokenCount),
    cachedTokens: n(meta?.cachedContentTokenCount),
    // La réflexion est facturée comme de la sortie.
    outputTokens: n(meta?.candidatesTokenCount) + n(meta?.thoughtsTokenCount),
  };
}

/**
 * Réglage visé par un refus 400, déduit de mots-clés du message de Google. Seule la catégorie
 * est conservée : le message lui-même n'est ni renvoyé ni journalisé.
 */
export function refusedSetting(message: unknown): Drop {
  const text = typeof message === "string" ? message.toLowerCase() : "";
  if (/thinking|budget/.test(text)) return "thinking";
  if (/schema|response_json|responsejson|json/.test(text)) return "schema";
  return "unknown";
}

/** Noms de réglages connus cités par un refus (liste fermée : rien d'autre du message n'est gardé). */
const KNOWN_FIELDS = [
  "thinking_level", "thinking_budget", "thinkinglevel", "thinkingbudget", "response_json_schema", "responsejsonschema",
  "response_mime_type", "temperature", "max_output_tokens", "maxoutputtokens", "enum", "additional_properties",
  "additionalproperties", "nullable", "pattern", "maxlength", "minlength", "maximum", "minimum", "type",
];

export function mentionedFields(message: unknown): string {
  const text = typeof message === "string" ? message.toLowerCase() : "";
  return KNOWN_FIELDS.filter((field) => new RegExp(`\\b${field}\\b`).test(text)).slice(0, 3).join(".");
}

/** Décision selon l'erreur HTTP de Google (statut et raison seuls, jamais le message). */
export function classifyHttpError(status: number, body: unknown): Attempt {
  // deno-lint-ignore no-explicit-any
  const error = (body as any)?.error;
  const googleStatus: string = typeof error?.status === "string" ? error.status : "unknown";
  const reasons: string[] = Array.isArray(error?.details)
    // deno-lint-ignore no-explicit-any
    ? error.details.map((d: any) => d?.reason).filter((r: unknown): r is string => typeof r === "string")
    : [];
  const reason = `gemini_http_${status}_${googleStatus}`;

  if (reasons.includes("API_KEY_INVALID") || status === 401 || status === 403) {
    return { kind: "fatal", error: new AppError("AI_UNAVAILABLE", { retryAfterS: 3600, hint: hint(`${reason}_key`) }) };
  }
  if (googleStatus === "FAILED_PRECONDITION") {
    // Région non prise en charge ou facturation requise : aucun modèle ne passera.
    return { kind: "fatal", error: new AppError("AI_UNAVAILABLE", { retryAfterS: 3600, hint: hint(reason) }) };
  }
  if (status === 404) return { kind: "next", reason, transient: false }; // modèle retiré ou inconnu
  if (status === 429 || status >= 500) return { kind: "next", reason, transient: true };
  if (status === 400) {
    const drop = refusedSetting(error?.message);
    const fields = mentionedFields(error?.message);
    return { kind: "relax", reason: `${reason}_${drop}${fields ? `-${fields}` : ""}`, drop };
  }
  return { kind: "next", reason, transient: false };
}

/** Raison courte et sûre : lettres, chiffres et « _ . - : , | ~ @ » seulement, 160 caractères au plus. */
function hint(reason: string): string {
  return reason.replace(/[^A-Za-z0-9_.\-:,|~@]/g, "").slice(0, 160);
}

/**
 * `AI_INVALID_RESPONSE` avec une raison courte et sans contenu (statut HTTP, champ en défaut),
 * renvoyée dans `hint` et journalisée pour le diagnostic.
 */
export function invalid(reason: string): AppError {
  return new AppError("AI_INVALID_RESPONSE", { hint: hint(reason) });
}
