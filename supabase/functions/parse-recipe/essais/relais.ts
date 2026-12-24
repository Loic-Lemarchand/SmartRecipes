// Accès à la vraie IA depuis la CI, sans clé (voir functions/ci-relay) : les appels aux fournisseurs
// passent par le relais, avec le jeton d'identité que GitHub remet à cette exécution. Le code essayé
// reste celui de la branche : consignes, chaîne de modèles, replis et nettoyage compris.

const AUDIENCE = "mijote-essais-import";
const PROVIDERS = ["https://generativelanguage.googleapis.com/", "https://api.mammouth.ai/"];
const TOKEN_LIFE_MS = 3 * 60_000;

const network = globalThis.fetch;
const refusals = new Set<string>();
let token = { value: "", until: 0 };

async function githubToken(): Promise<string> {
  if (Date.now() < token.until) return token.value;
  const res = await network(`${Deno.env.get("ACTIONS_ID_TOKEN_REQUEST_URL")}&audience=${AUDIENCE}`, {
    headers: { Authorization: `Bearer ${Deno.env.get("ACTIONS_ID_TOKEN_REQUEST_TOKEN")}` },
  });
  if (!res.ok) throw new Error(`jeton GitHub refusé (${res.status})`);
  token = { value: (await res.json()).value, until: Date.now() + TOKEN_LIFE_MS };
  return token.value;
}

/** Raison pour laquelle la vraie IA n'est pas joignable d'ici, ou null. */
export async function unavailable(relay: string | undefined): Promise<string | null> {
  if (!relay || !Deno.env.get("ACTIONS_ID_TOKEN_REQUEST_URL")) return "hors de la CI du dépôt (ou demande venant d'un fork)";
  const res = await network(relay, { method: "POST", headers: { "x-github-token": await githubToken() }, body: "{}" });
  await res.body?.cancel();
  // 400 : jeton accepté, demande vide refusée.
  if (res.status === 400) return null;
  if (res.status === 404) return "le relais ci-relay n'est pas déployé";
  throw new Error(`relais : réponse ${res.status}`);
}

export function useRelay(relay: string): void {
  for (const key of ["GEMINI_API_KEY", "MAMMOUTH_API_KEY"]) Deno.env.set(key, "relais");
  globalThis.fetch = async (input, init) => {
    const url = String(input instanceof Request ? input.url : input);
    if (!PROVIDERS.some((p) => url.startsWith(p))) return network(input, init);
    const res = await network(relay, {
      method: "POST",
      signal: init?.signal,
      headers: { "Content-Type": "application/json", "x-github-token": await githubToken() },
      body: JSON.stringify({ url, body: JSON.parse(String(init?.body)) }),
    });
    // Un refus du relais est un défaut des essais, pas une panne de l'IA à contourner.
    if (!res.headers.has("x-relais")) console.error(`relais : ${res.status} ${(await res.clone().text()).slice(0, 100)}`);
    // Raison d'un refus du fournisseur, une fois par raison ; journal public : aucune clé, même masquée.
    if (!res.ok) {
      const why = `${new URL(url).hostname} ${res.status} : ${(await res.clone().text()).replace(/\s+/g, " ").slice(0, 300)}`
        .replace(/\b(?:sk|AIza)[\w*.-]+/g, "[clé]").replace(/User=\d+/g, "User=…");
      if (!refusals.has(why)) console.log(`  ${why}`);
      refusals.add(why);
    }
    return res;
  };
}
