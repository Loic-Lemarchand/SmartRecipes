// functions/parse-recipe/youtube.ts
// Recettes depuis YouTube (2026-12-07, #1 de l'étude) : la description complète de la vidéo et la
// transcription (sous-titres publiés par la chaîne, sinon automatiques) sont données à l'IA, au
// lieu de la seule légende Open Graph (souvent coupée). Même anti-SSRF que les pages ; rien n'est
// stocké. Sans sous-titres ni description utile : null (l'appelant garde la légende).

import { AppError } from "../_shared/errors.ts";
import { assertSafeUrl, type PageHttp } from "./fetch-page.ts";

const YOUTUBE_HOSTS = [
  "youtube.com",
  "www.youtube.com",
  "m.youtube.com",
  "youtu.be",
  "music.youtube.com",
];
const TIMEOUT_MS = 4_000;
const MAX_TRANSCRIPT = 12_000;
const MAX_DESCRIPTION = 5_000;

export function isYouTube(host: string): boolean {
  return YOUTUBE_HOSTS.includes(host.toLowerCase());
}

export interface CaptionTrack {
  baseUrl: string;
  languageCode: string;
  kind?: string;
}

export interface YouTubeVideo {
  title: string | null;
  description: string | null;
  tracks: CaptionTrack[];
}

/** `ytInitialPlayerResponse` de la page : titre, description, pistes de sous-titres. */
export function extractYouTube(html: string): YouTubeVideo | null {
  const marker = html.indexOf("ytInitialPlayerResponse");
  if (marker < 0) return null;
  const start = html.indexOf("{", marker);
  const json = start < 0 ? null : balancedObject(html, start);
  if (!json) return null;
  let data: Record<string, unknown>;
  try {
    data = JSON.parse(json);
  } catch {
    return null;
  }
  const details = (data.videoDetails ?? {}) as Record<string, unknown>;
  const captions =
    ((data.captions as Record<string, unknown> | undefined)?.playerCaptionsTracklistRenderer ??
      {}) as Record<string, unknown>;
  const tracks = Array.isArray(captions.captionTracks)
    ? (captions.captionTracks as Record<string, unknown>[])
      .filter((t) => typeof t.baseUrl === "string")
      .map((t) => ({
        baseUrl: t.baseUrl as string,
        languageCode: typeof t.languageCode === "string" ? t.languageCode : "",
        kind: typeof t.kind === "string" ? t.kind : undefined,
      }))
    : [];
  return {
    title: typeof details.title === "string" ? details.title : null,
    description: typeof details.shortDescription === "string" ? details.shortDescription : null,
    tracks,
  };
}

/** Objet JSON équilibré à partir de [start] (accolades hors chaînes). */
function balancedObject(text: string, start: number): string | null {
  let depth = 0;
  let inString = false;
  for (let i = start; i < text.length; i++) {
    const c = text[i];
    if (inString) {
      if (c === "\\") i++;
      else if (c === '"') inString = false;
    } else if (c === '"') {
      inString = true;
    } else if (c === "{") {
      depth++;
    } else if (c === "}") {
      depth--;
      if (depth === 0) return text.slice(start, i + 1);
    }
  }
  return null;
}

/** Piste préférée : langue demandée, puis français, puis anglais ; publiée avant automatique. */
export function pickTrack(tracks: CaptionTrack[], locale: string): CaptionTrack | null {
  if (tracks.length === 0) return null;
  const languages = [locale, "fr", "en"];
  const rank = (t: CaptionTrack) => {
    const lang = languages.findIndex((l) => t.languageCode.toLowerCase().startsWith(l));
    return (lang < 0 ? languages.length : lang) * 2 + (t.kind === "asr" ? 1 : 0);
  };
  return [...tracks].sort((a, b) => rank(a) - rank(b))[0];
}

/** Texte des sous-titres (format XML « timedtext ») : lignes jointes, entités décodées. */
export function captionText(xml: string): string {
  const lines: string[] = [];
  for (const match of xml.matchAll(/<text\b[^>]*>([\s\S]*?)<\/text>/g)) {
    const line = decodeEntities(decodeEntities(match[1])).replace(/<[^>]+>/g, "").replace(
      /\s+/g,
      " ",
    ).trim();
    if (line && line !== lines[lines.length - 1]) lines.push(line);
  }
  return lines.join(" ").slice(0, MAX_TRANSCRIPT);
}

function decodeEntities(text: string): string {
  return text
    .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n)))
    .replace(/&#x([0-9a-f]+);/gi, (_, n) => String.fromCodePoint(parseInt(n, 16)))
    .replace(/&quot;/g, '"')
    .replace(/&apos;|&#39;/g, "'")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&amp;/g, "&");
}

/**
 * Contenu à analyser pour une vidéo YouTube : titre, description et transcription. null si rien
 * d'utile (l'appelant se rabat sur la légende Open Graph).
 */
export async function youtubeContent(
  html: string,
  locale: string,
  http: PageHttp,
): Promise<string | null> {
  const video = extractYouTube(html);
  if (!video) return null;
  const track = pickTrack(video.tracks, locale);
  const transcript = track ? await fetchCaptions(track.baseUrl, http) : "";
  const description = (video.description ?? "").slice(0, MAX_DESCRIPTION);
  if (description.trim().length < 40 && transcript.length < 40) return null;
  return [
    video.title ?? "",
    description ? `Description de la vidéo :\n${description}` : "",
    transcript ? `Transcription de la vidéo :\n${transcript}` : "",
  ].filter((part) => part.trim()).join("\n\n");
}

async function fetchCaptions(baseUrl: string, http: PageHttp): Promise<string> {
  let url: URL;
  try {
    url = assertSafeUrl(baseUrl);
  } catch (e) {
    if (e instanceof AppError) return "";
    throw e;
  }
  if (!isYouTube(url.hostname)) return "";
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  try {
    const res = await http(url.toString(), { redirect: "error", signal: controller.signal });
    if (!res.ok) return "";
    return captionText(await res.text());
  } catch {
    return "";
  } finally {
    clearTimeout(timer);
  }
}
