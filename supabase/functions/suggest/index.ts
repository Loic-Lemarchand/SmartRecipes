// functions/suggest/index.ts
// L'IA choisit parmi les recettes envoyées (bibliothèque, Communauté) → { picks: [{ ref, reason, slot? }],
// diagnostics }. « Ce soir ? » : une fois par jour et par appareil ; Communauté : une fois par semaine ;
// planning : quand on touche « Proposer la semaine ». Consomme une unité du quota IA (remboursée en cas d'échec). IA avancée : comptes seulement.
// L'appareil garde ses propres règles si l'appel échoue.

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { requireAdvancedAi } from "../_shared/access.ts";
import { withSiteCors } from "../_shared/cors.ts";
import { logInfo, logWarn, userHash } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { type GeminiHttp } from "../_shared/gemini.ts";
import { callAiJson } from "../_shared/ai.ts";
import { consumeQuota, refundQuota } from "../parse-recipe/quota.ts";
import { type Pick, SuggestInputSchema, suggestPrompt, suggestSchema, validateSuggest } from "./suggest.ts";

const MAX_BODY_BYTES = 64 * 1024;

export interface SuggestDeps {
  admin: SupabaseClient;
  userId: string;
  guest?: boolean;
  geminiHttp?: GeminiHttp;
}

/** Cœur de la fonction, indépendant du transport (testable avec un Gemini simulé). */
export async function handleSuggest(body: unknown, deps: SuggestDeps): Promise<{ picks: Pick[]; diagnostics: string }> {
  const parsed = SuggestInputSchema.safeParse(body);
  if (!parsed.success) throw new AppError("INVALID_INPUT");
  const input = parsed.data;

  // Avant le quota : un refus ne consomme rien.
  await requireAdvancedAi(deps);
  await consumeQuota(deps.admin, deps.userId, deps.guest);
  try {
    const { value, trace } = await callAiJson(
      { prompt: suggestPrompt(input), schema: suggestSchema(input), validate: (raw) => validateSuggest(raw, input), tier: "light" },
      { admin: deps.admin, userId: deps.userId, fn: "suggest", action: input.kind, geminiHttp: deps.geminiHttp },
    );
    return { picks: value, diagnostics: trace };
  } catch (e) {
    await refundQuota(deps.admin, deps.userId);
    throw e;
  }
}

if (import.meta.main) {
  // CORS : le site appelle aussi cette fonction.
  Deno.serve(withSiteCors(async (req: Request) => {
    const started = Date.now();
    try {
      const contentLength = Number(req.headers.get("Content-Length") ?? "0");
      if (contentLength > MAX_BODY_BYTES) return errorResponse("PAYLOAD_TOO_LARGE");
      const user = await requireUser(req);
      const body = await req.json().catch(() => ({}));
      const result = await handleSuggest(body, { admin: supabaseAdmin(), userId: user.id, guest: user.anonymous });
      logInfo({
        fn: "suggest",
        event: "suggest_ok",
        reason: result.diagnostics,
        durationMs: Date.now() - started,
        userHash: await userHash(user.id),
      });
      return jsonResponse(result);
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "suggest", event: "suggest_error", code: e.code, reason: e.extras.hint, durationMs: Date.now() - started });
        return errorResponse(e.code, e.extras);
      }
      const reason = `unexpected_${e instanceof Error ? e.name : typeof e}`.replace(/[^A-Za-z0-9_]/g, "");
      logWarn({ fn: "suggest", event: "suggest_error", code: "UNEXPECTED", reason });
      return errorResponse("AI_INVALID_RESPONSE", { hint: reason });
    }
  }));
}
