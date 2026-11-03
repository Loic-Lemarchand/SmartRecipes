// functions/parse-recipe/gemini.ts
// Appel Gemini avec sortie JSON contrainte et timeout 8 s (design §6.2). Les erreurs sont
// converties en AppError ; le remboursement du quota est géré par l'appelant (index.ts).

import { AppError } from "../_shared/errors.ts";
import { GEMINI_JSON_SCHEMA, ParsedRecipe, ParsedRecipeSchema } from "./schema.ts";
import { systemPrompt, userMessage, type UserMessageParts } from "./prompt.ts";

const TIMEOUT_MS = 8_000;

export interface GeminiParams {
  locale: string;
  parts: UserMessageParts;
  imageBase64?: string;
}

/** Interface d'appel réseau, injectable pour les tests (branche IA mockée). */
export interface GeminiHttp {
  (url: string, init: RequestInit): Promise<Response>;
}

export async function callGemini(
  params: GeminiParams,
  http: GeminiHttp = fetch,
): Promise<ParsedRecipe> {
  const apiKey = Deno.env.get("GEMINI_API_KEY");
  const model = Deno.env.get("GEMINI_MODEL") ?? "gemini-2.5-flash";
  if (!apiKey) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60 });

  const contentParts: unknown[] = [
    { text: `${systemPrompt(params.locale)}\n\n${userMessage(params.parts)}` },
  ];
  if (params.imageBase64) {
    contentParts.push({ inline_data: { mime_type: "image/jpeg", data: params.imageBase64 } });
  }

  const body = {
    contents: [{ role: "user", parts: contentParts }],
    generationConfig: {
      responseMimeType: "application/json",
      responseJsonSchema: GEMINI_JSON_SCHEMA,
      temperature: 0.2,
      maxOutputTokens: 4096,
      thinkingConfig: { thinkingBudget: 0 },
    },
  };

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS);
  let response: Response;
  try {
    response = await http(
      `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`,
      {
        method: "POST",
        headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey },
        body: JSON.stringify(body),
        signal: controller.signal,
      },
    );
  } catch (e) {
    if (e instanceof DOMException && e.name === "AbortError") throw new AppError("AI_TIMEOUT");
    throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60 });
  } finally {
    clearTimeout(timer);
  }

  if (response.status === 429) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60 });
  if (response.status >= 500) throw new AppError("AI_UNAVAILABLE", { retryAfterS: 60 });
  if (!response.ok) throw new AppError("AI_INVALID_RESPONSE");

  const json = await response.json().catch(() => null);
  const text = json?.candidates?.[0]?.content?.parts?.[0]?.text;
  const finishReason = json?.candidates?.[0]?.finishReason;
  if (typeof text !== "string" || (finishReason && finishReason !== "STOP")) {
    throw new AppError("AI_INVALID_RESPONSE");
  }

  const parsed = parseJson(text);
  const result = ParsedRecipeSchema.safeParse(parsed);
  if (!result.success) throw new AppError("AI_INVALID_RESPONSE");
  return result.data;
}

function parseJson(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    throw new AppError("AI_INVALID_RESPONSE");
  }
}
