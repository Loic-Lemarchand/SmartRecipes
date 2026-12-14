// functions/_shared/log.ts
// Seul point de journalisation (design §6.1). Format JSON {fn, event, code?, duration_ms?, user_hash?}.
// INTERDIT : corps de requête, texte de recette, URL complète (domaine seul), codes, token_hash,
// e-mail, en-têtes. Un test deno vérifie l'absence de code/token_hash dans la sortie console.

const encoder = new TextEncoder();

/** 8 premiers caractères hex du SHA-256 de l'id utilisateur (jamais l'id en clair). */
export async function userHash(userId: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", encoder.encode(userId));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 8);
}

export interface LogFields {
  fn: string;
  event: string;
  code?: string;
  durationMs?: number;
  userHash?: string;
  extraction?: string;
  /** Raison courte et sans contenu (ex. « gemini_http_400_INVALID_ARGUMENT »). */
  reason?: string;
}

function emit(level: "info" | "warn", fields: LogFields): void {
  const line: Record<string, unknown> = { fn: fields.fn, event: fields.event };
  if (fields.code !== undefined) line.code = fields.code;
  if (fields.durationMs !== undefined) line.duration_ms = fields.durationMs;
  if (fields.userHash !== undefined) line.user_hash = fields.userHash;
  if (fields.extraction !== undefined) line.extraction = fields.extraction;
  if (fields.reason !== undefined) line.reason = fields.reason;
  const out = JSON.stringify(line);
  if (level === "warn") console.warn(out);
  else console.log(out);
}

export function logInfo(fields: LogFields): void {
  emit("info", fields);
}

export function logWarn(fields: LogFields): void {
  emit("warn", fields);
}

/** Domaine d'une URL (sans « www. »), pour un log sans l'URL complète. */
export function hostOf(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\./, "");
  } catch {
    return "invalid";
  }
}
