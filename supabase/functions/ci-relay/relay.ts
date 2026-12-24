// functions/ci-relay/relay.ts
// Relais d'IA réservé à la CI (2026-12-22) : les essais d'import (parse-recipe/imports-ia.test.ts) font
// tourner le code de la branche sur les vrais modèles, sans qu'aucune clé ne soit confiée à GitHub.
// GitHub signe un jeton d'identité pour chaque exécution (OIDC) ; seul NOTRE workflow de NOTRE dépôt
// est accepté. Les demandes venant d'un fork n'ont pas droit à ce jeton. Le relais ajoute la clé et
// transmet tel quel, vers deux adresses et les seuls modèles autorisés ; il ne lit pas la base.

import { isAllowedModel } from "../_shared/model-guard.ts";

const ISSUER = "https://token.actions.githubusercontent.com";
export const AUDIENCE = "mijote-essais-import";
/** Identifiant du dépôt Loic-Lemarchand/SmartRecipes : ne change pas s'il est renommé. */
const REPOSITORY_ID = "1400704057";
const WORKFLOW = "/.github/workflows/essais-ia.yml@";
const EVENTS = ["push", "pull_request", "schedule", "workflow_dispatch"];
const MAX_BODY = 3 * 1024 * 1024;
const MAX_OUTPUT_TOKENS = 8192;
/** Appels par exécution de la CI, par instance : garde-fou contre une boucle, pas un décompte exact. */
const MAX_CALLS = 300;

const GEMINI = /^https:\/\/generativelanguage\.googleapis\.com\/v1beta\/models\/([\w.-]+):generateContent$/;
const MAMMOUTH = "https://api.mammouth.ai/v1/chat/completions";

export interface RelayDeps {
  http: (url: string, init?: RequestInit) => Promise<Response>;
  env: (name: string) => string | undefined;
  now: () => number;
}

type Claims = Record<string, unknown>;

const calls = new Map<string, number>();

const refuse = (status: number, error: string) => Response.json({ error }, { status });

function bytes(base64url: string): Uint8Array<ArrayBuffer> {
  const binary = atob(base64url.replace(/-/g, "+").replace(/_/g, "/"));
  return Uint8Array.from(binary, (c) => c.charCodeAt(0));
}

const json = (part: string) => JSON.parse(new TextDecoder().decode(bytes(part)));

/** Contenu du jeton si la signature de GitHub est bonne et qu'il est destiné à ce relais, sinon null. */
export async function verifiedClaims(token: string, deps: RelayDeps): Promise<Claims | null> {
  try {
    const [head, body, signature] = token.split(".");
    const header = json(head);
    if (header.alg !== "RS256") return null;
    const keys = await deps.http(`${ISSUER}/.well-known/jwks`).then((r) => r.json());
    const jwk = keys.keys.find((k: { kid?: string }) => k.kid === header.kid);
    if (!jwk) return null;
    const algorithm = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
    const key = await crypto.subtle.importKey("jwk", { kty: jwk.kty, n: jwk.n, e: jwk.e }, algorithm, false, ["verify"]);
    if (!await crypto.subtle.verify(algorithm.name, key, bytes(signature), new TextEncoder().encode(`${head}.${body}`))) return null;
    const claims: Claims = json(body);
    const now = deps.now() / 1000;
    const inTime = Number(claims.exp) > now && !(Number(claims.nbf) > now + 60);
    return claims.iss === ISSUER && claims.aud === AUDIENCE && inTime ? claims : null;
  } catch {
    return null;
  }
}

const isOurs = (c: Claims) =>
  String(c.repository_id) === REPOSITORY_ID && EVENTS.includes(String(c.event_name)) &&
  String(c.workflow_ref).includes(WORKFLOW);

/** Demande transmise au fournisseur : adresse, en-tête de clé et corps contrôlés. Raison du refus sinon. */
// deno-lint-ignore no-explicit-any
function outgoing(url: unknown, body: any, env: RelayDeps["env"]): { url: string; headers: HeadersInit } | string {
  if (typeof url !== "string" || typeof body !== "object" || body === null) return "bad_request";
  const gemini = GEMINI.exec(url);
  const model = gemini ? gemini[1] : url === MAMMOUTH ? String(body.model) : null;
  if (model === null) return "url";
  if (!isAllowedModel(model) || model.includes("image")) return "model";
  const tokens = gemini ? body.generationConfig?.maxOutputTokens : body.max_tokens;
  if (!(tokens > 0 && tokens <= MAX_OUTPUT_TOKENS)) return "max_tokens";
  const key = env(gemini ? "GEMINI_API_KEY" : "MAMMOUTH_API_KEY");
  if (!key) return "key_missing";
  return { url, headers: gemini ? { "x-goog-api-key": key } : { Authorization: `Bearer ${key}` } };
}

export async function handleRelay(req: Request, deps: RelayDeps): Promise<Response> {
  if (req.method !== "POST") return refuse(405, "method");
  const claims = await verifiedClaims(req.headers.get("x-github-token") ?? "", deps);
  if (!claims || !isOurs(claims)) return refuse(403, "forbidden");

  const run = `${claims.run_id}/${claims.run_attempt}`;
  const count = (calls.get(run) ?? 0) + 1;
  calls.set(run, count);
  if (count > MAX_CALLS) return refuse(403, "too_many_calls");

  const text = await req.text();
  if (text.length > MAX_BODY) return refuse(413, "too_large");
  let demand: { url?: unknown; body?: unknown };
  try {
    demand = JSON.parse(text);
  } catch {
    return refuse(400, "bad_request");
  }
  const target = outgoing(demand?.url, demand?.body, deps.env);
  if (typeof target === "string") return refuse(400, target);
  const answer = await deps.http(target.url, {
    method: "POST",
    headers: { ...target.headers, "Content-Type": "application/json" },
    body: JSON.stringify(demand.body),
  });
  // « x-relais » distingue une réponse du fournisseur (même en erreur) d'un refus du relais.
  return new Response(await answer.text(), {
    status: answer.status,
    headers: { "Content-Type": "application/json", "x-relais": "fournisseur" },
  });
}
