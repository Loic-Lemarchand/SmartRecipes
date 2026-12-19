// functions/_shared/errors.ts
// Toutes les erreurs ont la forme {"error": CODE, "retryable": bool, "retry_after_s"?: int}
// avec Content-Type application/json et Cache-Control: no-store (design §6.1).

export type ErrorCode =
  | "INVALID_INPUT"
  | "UNAUTHORIZED"
  | "PAYLOAD_TOO_LARGE"
  | "SOURCE_INACCESSIBLE"
  | "NO_RECIPE_FOUND"
  | "QUOTA_EXCEEDED"
  | "AI_INVALID_RESPONSE"
  | "AI_UNAVAILABLE"
  | "AI_TIMEOUT"
  | "CODE_INVALID"
  | "RATE_LIMITED"
  | "AUTH_UNAVAILABLE"
  | "DELETE_FAILED"
  | "NOT_FOUND"
  | "NOT_SYNCED"
  | "PSEUDO_REQUIRED"
  | "CONTENT_INCOMPLETE"
  | "PUBLISH_LIMIT"
  | "PUBLISH_FAILED"
  | "ACCOUNT_REQUIRED"
  | "SUSPENDED"
  | "MERGE_FAILED"
  | "FORBIDDEN"
  | "PURCHASE_INVALID"
  | "STORE_UNAVAILABLE";

const HTTP: Record<ErrorCode, number> = {
  INVALID_INPUT: 400,
  UNAUTHORIZED: 401,
  PAYLOAD_TOO_LARGE: 413,
  SOURCE_INACCESSIBLE: 422,
  NO_RECIPE_FOUND: 422,
  QUOTA_EXCEEDED: 429,
  AI_INVALID_RESPONSE: 502,
  AI_UNAVAILABLE: 503,
  AI_TIMEOUT: 504,
  CODE_INVALID: 401,
  RATE_LIMITED: 429,
  AUTH_UNAVAILABLE: 503,
  DELETE_FAILED: 500,
  NOT_FOUND: 404,
  NOT_SYNCED: 409,
  PSEUDO_REQUIRED: 409,
  CONTENT_INCOMPLETE: 422,
  PUBLISH_LIMIT: 429,
  PUBLISH_FAILED: 500,
  ACCOUNT_REQUIRED: 403,
  SUSPENDED: 403,
  MERGE_FAILED: 500,
  FORBIDDEN: 403,
  PURCHASE_INVALID: 422,
  STORE_UNAVAILABLE: 503,
};

const RETRYABLE: Record<ErrorCode, boolean> = {
  INVALID_INPUT: false,
  UNAUTHORIZED: false,
  PAYLOAD_TOO_LARGE: false,
  SOURCE_INACCESSIBLE: true,
  NO_RECIPE_FOUND: false,
  QUOTA_EXCEEDED: false,
  AI_INVALID_RESPONSE: true,
  AI_UNAVAILABLE: true,
  AI_TIMEOUT: true,
  CODE_INVALID: false,
  RATE_LIMITED: true,
  AUTH_UNAVAILABLE: true,
  DELETE_FAILED: true,
  NOT_FOUND: false,
  NOT_SYNCED: true,
  PSEUDO_REQUIRED: false,
  CONTENT_INCOMPLETE: false,
  PUBLISH_LIMIT: false,
  PUBLISH_FAILED: true,
  ACCOUNT_REQUIRED: false,
  SUSPENDED: false,
  MERGE_FAILED: true,
  FORBIDDEN: false,
  PURCHASE_INVALID: false,
  STORE_UNAVAILABLE: true,
};

const JSON_HEADERS = {
  "Content-Type": "application/json",
  "Cache-Control": "no-store",
};

export interface ErrorExtras {
  retryAfterS?: number;
  hint?: string;
}

/** Construit une réponse d'erreur normalisée. */
export function errorResponse(code: ErrorCode, extras: ErrorExtras = {}): Response {
  const body: Record<string, unknown> = { error: code, retryable: RETRYABLE[code] };
  if (extras.retryAfterS !== undefined) body.retry_after_s = extras.retryAfterS;
  if (extras.hint !== undefined) body.hint = extras.hint;
  return new Response(JSON.stringify(body), { status: HTTP[code], headers: JSON_HEADERS });
}

/** Construit une réponse de succès JSON avec Cache-Control: no-store. */
export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: JSON_HEADERS });
}

/** Erreur typée transportant un code (capturée par le gestionnaire de la fonction). */
export class AppError extends Error {
  constructor(public readonly code: ErrorCode, public readonly extras: ErrorExtras = {}) {
    super(code);
  }
}
