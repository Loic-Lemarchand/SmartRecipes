// CORS pour l'espace connecté du site (site-web.md §3) : seule l'origine du site est acceptée
// (secret SITE_URL, sinon l'adresse publique). L'application Android n'envoie pas d'en-tête Origin :
// rien ne change pour elle. La sécurité reste le jeton de l'utilisateur (requireUser).

const DEFAULT_SITE = "https://smartrecipes.pages.dev";

export function siteOrigin(): string {
  const configured = (Deno.env.get("SITE_URL") ?? "").trim().replace(/\/$/, "");
  return configured || DEFAULT_SITE;
}

/** En-têtes CORS si `origin` est celle du site ; sinon seulement `Vary`. */
export function siteCorsHeaders(origin: string | null, allowed: string = siteOrigin()): Record<string, string> {
  if (!origin || origin !== allowed) return { Vary: "Origin" };
  return {
    "Access-Control-Allow-Origin": origin,
    "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Access-Control-Max-Age": "600",
    Vary: "Origin",
  };
}

/** Enveloppe un gestionnaire : répond au pré-vol OPTIONS et ajoute les en-têtes CORS. */
export function withSiteCors(handler: (req: Request) => Promise<Response>): (req: Request) => Promise<Response> {
  return async (req) => {
    const cors = siteCorsHeaders(req.headers.get("Origin"));
    if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
    const res = await handler(req);
    const headers = new Headers(res.headers);
    for (const [k, v] of Object.entries(cors)) headers.set(k, v);
    return new Response(res.body, { status: res.status, statusText: res.statusText, headers });
  };
}
