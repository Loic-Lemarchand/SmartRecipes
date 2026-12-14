// functions/tidy-shopping-list/index.ts
// Rangement d'une liste de courses par Gemini (design §11.6). Consomme une unité du quota IA
// (remboursée en cas d'échec). Réponse : { groups: TidyGroup[], diagnostics }. Le téléphone
// garde sa liste telle quelle si l'appel échoue.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { withSiteCors } from "../_shared/cors.ts";
import { logInfo, logWarn, userHash } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { type GeminiHttp } from "../_shared/gemini.ts";
import { callAiJson } from "../_shared/ai.ts";
import { consumeQuota, refundQuota } from "../parse-recipe/quota.ts";
import { TIDY_JSON_SCHEMA, type TidyGroup, TidyInputSchema, tidyPrompt, validateTidy } from "./tidy.ts";

const MAX_BODY_BYTES = 256 * 1024;

export interface TidyDeps {
  admin: SupabaseClient;
  userId: string;
  /** Invité sans compte : quota d'IA réduit. */
  guest?: boolean;
  geminiHttp?: GeminiHttp;
}

export interface TidyOk {
  groups: TidyGroup[];
  diagnostics: string;
}

/** Cœur de la fonction, indépendant du transport (testable avec un Gemini simulé). */
export async function handleTidy(body: unknown, deps: TidyDeps): Promise<TidyOk> {
  const parsed = TidyInputSchema.safeParse(body);
  if (!parsed.success) throw new AppError("INVALID_INPUT");
  const input = parsed.data;

  await consumeQuota(deps.admin, deps.userId, deps.guest);
  try {
    const { value, trace } = await callAiJson(
      { prompt: tidyPrompt(input), schema: TIDY_JSON_SCHEMA, validate: (raw) => validateTidy(raw, input), tier: "light" },
      { admin: deps.admin, userId: deps.userId, fn: "tidy-shopping-list", action: "tidy", geminiHttp: deps.geminiHttp },
    );
    return { groups: value, diagnostics: trace };
  } catch (e) {
    await refundQuota(deps.admin, deps.userId);
    throw e;
  }
}

if (import.meta.main) {
  // CORS : le site appelle aussi cette fonction (site-web.md §3 bis).
  Deno.serve(withSiteCors(async (req: Request) => {
    const started = Date.now();
    try {
      const contentLength = Number(req.headers.get("Content-Length") ?? "0");
      if (contentLength > MAX_BODY_BYTES) return errorResponse("PAYLOAD_TOO_LARGE");
      const user = await requireUser(req);
      const body = await req.json().catch(() => ({}));
      const result = await handleTidy(body, { admin: supabaseAdmin(), userId: user.id, guest: user.anonymous });
      logInfo({
        fn: "tidy-shopping-list",
        event: "tidy_ok",
        reason: result.diagnostics,
        durationMs: Date.now() - started,
        userHash: await userHash(user.id),
      });
      return jsonResponse(result);
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({
          fn: "tidy-shopping-list",
          event: "tidy_error",
          code: e.code,
          reason: e.extras.hint,
          durationMs: Date.now() - started,
        });
        return errorResponse(e.code, e.extras);
      }
      const reason = `unexpected_${e instanceof Error ? e.name : typeof e}`.replace(/[^A-Za-z0-9_]/g, "");
      logWarn({ fn: "tidy-shopping-list", event: "tidy_error", code: "UNEXPECTED", reason });
      return errorResponse("AI_INVALID_RESPONSE", { hint: reason });
    }
  }));
}
