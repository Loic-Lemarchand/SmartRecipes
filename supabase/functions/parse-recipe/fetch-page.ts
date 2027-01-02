// functions/parse-recipe/fetch-page.ts
// Téléchargement de page sécurisé (design §6.2) : 4 s, 2 Mo, 5 redirections revalidées, anti-SSRF.

import { AppError } from "../_shared/errors.ts";

const TIMEOUT_MS = 4_000;
const MAX_BYTES = 2 * 1024 * 1024;
const MAX_REDIRECTS = 5;

const PRIVATE_V4 = [
  /^10\./,
  /^127\./,
  /^169\.254\./,
  /^192\.168\./,
  /^172\.(1[6-9]|2[0-9]|3[0-1])\./,
];

/** Valide une URL contre les règles anti-SSRF (design §6.2). Lève AppError(SOURCE_INACCESSIBLE). */
export function assertSafeUrl(raw: string): URL {
  let url: URL;
  try {
    url = new URL(raw);
  } catch {
    throw new AppError("SOURCE_INACCESSIBLE");
  }
  if (url.protocol !== "http:" && url.protocol !== "https:") throw new AppError("SOURCE_INACCESSIBLE");
  const host = url.hostname.toLowerCase();
  if (host === "localhost" || host.endsWith(".localhost")) throw new AppError("SOURCE_INACCESSIBLE");
  if (url.port && url.port !== "80" && url.port !== "443") throw new AppError("SOURCE_INACCESSIBLE");

  // IP littérale privée / loopback / link-local.
  if (/^\d{1,3}(\.\d{1,3}){3}$/.test(host)) {
    if (PRIVATE_V4.some((re) => re.test(host))) throw new AppError("SOURCE_INACCESSIBLE");
  }
  if (host === "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")) {
    throw new AppError("SOURCE_INACCESSIBLE");
  }
  return url;
}

export interface FetchedPage {
  finalUrl: string;
  html: string;
}

/** Interface réseau injectable pour les tests. */
export type PageHttp = (url: string, init: RequestInit) => Promise<Response>;

/** Télécharge le HTML d'une page avec revalidation manuelle des redirections. */
export async function fetchPage(rawUrl: string, http: PageHttp = fetch): Promise<FetchedPage> {
  let current = assertSafeUrl(rawUrl);
  for (let hop = 0; hop <= MAX_REDIRECTS; hop++) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
    let res: Response;
    try {
      res = await http(current.toString(), {
        redirect: "manual",
        signal: controller.signal,
        headers: {
          "User-Agent": "Mozilla/5.0 (Linux; Android 14) FaitoutBot/1.0",
          "Accept-Language": "fr,en",
        },
      });
    } catch {
      clearTimeout(timer);
      throw new AppError("SOURCE_INACCESSIBLE");
    }
    clearTimeout(timer);

    if (res.status >= 300 && res.status < 400) {
      const location = res.headers.get("Location");
      if (!location || hop === MAX_REDIRECTS) throw new AppError("SOURCE_INACCESSIBLE");
      current = assertSafeUrl(new URL(location, current).toString());
      continue;
    }
    if (res.status >= 400) throw new AppError("SOURCE_INACCESSIBLE");

    const contentType = res.headers.get("Content-Type") ?? "";
    if (!contentType.includes("text/html") && !contentType.includes("application/xhtml+xml")) {
      throw new AppError("SOURCE_INACCESSIBLE");
    }

    const html = await readLimited(res, MAX_BYTES, contentType);
    return { finalUrl: current.toString(), html };
  }
  throw new AppError("SOURCE_INACCESSIBLE");
}

async function readLimited(res: Response, maxBytes: number, contentType: string): Promise<string> {
  const buf = await res.arrayBuffer();
  const bytes = new Uint8Array(buf).slice(0, maxBytes);
  return decodePage(bytes, contentType);
}

/**
 * UTF-8, sinon l'encodage annoncé par le serveur ou la page (vieux blogs en windows-1252 : « crème »
 * devenait « cr�me »).
 */
function decodePage(bytes: Uint8Array, contentType: string): string {
  try {
    // `stream` : un caractère coupé par la limite de taille n'est pas une erreur.
    return new TextDecoder("utf-8", { fatal: true }).decode(bytes, { stream: true });
  } catch { /* autre encodage */ }
  const start = new TextDecoder("windows-1252").decode(bytes.subarray(0, 4096));
  const announced = [...`${contentType} ${start}`.matchAll(/charset\s*=\s*["']?([\w-]+)/gi)].map((m) => m[1]);
  const charset = announced.find((c) => !/^utf-?8$/i.test(c)) ?? "windows-1252";
  try {
    return new TextDecoder(charset).decode(bytes);
  } catch {
    return new TextDecoder().decode(bytes);
  }
}
