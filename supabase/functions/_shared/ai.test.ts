// functions/_shared/ai.test.ts
// Coût de l'IA (2026-11-07) : choix du fournisseur, prix, jetons, DeepSeek simulé.

import { assert, assertEquals, assertRejects } from "std/assert";
import { routeFor } from "./ai.ts";
import { callDeepSeekJson, deepseekPeak } from "./deepseek.ts";
import { callMammouthJson, PAUSE_MS, pauseMammouth, resetMammouthPauses } from "./mammouth.ts";
import { callAiJson } from "./ai.ts";
import { callWorkersAiJson } from "./workersai.ts";
import { geminiUsage, type JsonTask, LIGHT_MODELS, modelChain } from "./gemini.ts";
import { costUsd, emptyUsage } from "./usage.ts";
import { AppError } from "./errors.ts";

const TEXT_TASK: JsonTask<unknown> = {
  prompt: "p",
  schema: {},
  validate: (raw) => ({ ok: true, value: raw }),
};
const IMAGE_TASK: JsonTask<unknown> = {
  ...TEXT_TASK,
  images: [{ mime: "image/jpeg", data: "AAAA" }],
};
const MONDAY_8H = new Date("2026-11-09T08:00:00Z"); // heures pleines DeepSeek
const MONDAY_12H = new Date("2026-11-09T12:00:00Z");

Deno.test("routage : Gemini seul sans clé DeepSeek ou avec des images", () => {
  assertEquals(routeFor(TEXT_TASK, "deepseek", false), ["gemini"]);
  assertEquals(routeFor(IMAGE_TASK, "deepseek", true), ["gemini"]);
});

Deno.test("routage : Gemini d'abord par défaut, DeepSeek en secours", () => {
  assertEquals(routeFor(TEXT_TASK, "gemini", true), ["gemini", "deepseek"]);
  assertEquals(routeFor(TEXT_TASK, "deepseek", true), ["deepseek", "gemini"]);
  assertEquals(routeFor(TEXT_TASK, "deepseek-offpeak", true, MONDAY_8H), ["gemini", "deepseek"]);
  assertEquals(routeFor(TEXT_TASK, "deepseek-offpeak", true, MONDAY_12H), ["deepseek", "gemini"]);
  assert(deepseekPeak(MONDAY_8H));
  assert(!deepseekPeak(new Date("2026-11-08T08:00:00Z"))); // dimanche
});

Deno.test("gamme light : Flash-Lite seuls, jamais le modèle standard", () => {
  const chain = modelChain(undefined, "light", undefined);
  assertEquals(chain, LIGHT_MODELS);
  assert(!chain.includes("gemini-2.5-flash"));
});

Deno.test("jetons Gemini : réflexion comptée en sortie, champs absents à zéro", () => {
  assertEquals(
    geminiUsage({
      usageMetadata: { promptTokenCount: 1200, candidatesTokenCount: 300, thoughtsTokenCount: 50 },
    }),
    { inputTokens: 1200, cachedTokens: 0, outputTokens: 350 },
  );
  assertEquals(geminiUsage(null), { inputTokens: 0, cachedTokens: 0, outputTokens: 0 });
});

Deno.test("coût : Flash-Lite, cache, image et modèle inconnu", () => {
  const lite = {
    ...emptyUsage("gemini", "gemini-2.5-flash-lite"),
    inputTokens: 1_000_000,
    outputTokens: 1_000_000,
  };
  assertEquals(costUsd(lite), 0.5);
  const cached = {
    ...emptyUsage("gemini", "gemini-2.5-flash"),
    inputTokens: 1_000_000,
    cachedTokens: 1_000_000,
  };
  assertEquals(costUsd(cached), 0.075);
  assertEquals(costUsd({ ...emptyUsage("gemini", "gemini-2.5-flash-image"), images: 2 }), 0.078);
  const unknown = { ...emptyUsage("gemini", "gemini-9.0-flash"), outputTokens: 1_000_000 };
  assertEquals(costUsd(unknown), 9);
});

Deno.test("DeepSeek : JSON lu, jetons relevés, réglage refusé retiré", async () => {
  Deno.env.set("DEEPSEEK_API_KEY", "test");
  try {
    const bodies: Record<string, unknown>[] = [];
    const http = (_url: string, init: RequestInit) => {
      const body = JSON.parse(String(init.body));
      bodies.push(body);
      if (bodies.length === 1) return Promise.resolve(new Response("{}", { status: 400 }));
      return Promise.resolve(
        new Response(
          JSON.stringify({
            choices: [{ message: { content: '```json\n{"answer":"ok"}\n```' } }],
            usage: { prompt_tokens: 500, prompt_cache_hit_tokens: 400, completion_tokens: 20 },
          }),
          { status: 200 },
        ),
      );
    };
    const out = await callDeepSeekJson(TEXT_TASK, http);
    assertEquals(out.value, { answer: "ok" });
    assertEquals(out.usage?.provider, "deepseek");
    assertEquals(out.usage?.inputTokens, 500);
    assertEquals(out.usage?.cachedTokens, 400);
    assert("thinking" in bodies[0]);
    assert(!("thinking" in bodies[1]));
    await assertRejects(() => callDeepSeekJson(IMAGE_TASK, http), AppError);
  } finally {
    Deno.env.delete("DEEPSEEK_API_KEY");
  }
});

Deno.test("routage : Mammouth d'abord par défaut, Gemini en secours, jamais pour les images", () => {
  assertEquals(routeFor(TEXT_TASK, "mammouth", false, MONDAY_12H, true), ["mammouth", "gemini"]);
  assertEquals(routeFor(TEXT_TASK, "mammouth", true, MONDAY_12H, true), [
    "mammouth",
    "gemini",
    "deepseek",
  ]);
  assertEquals(routeFor(TEXT_TASK, "gemini", false, MONDAY_12H, true), ["gemini", "mammouth"]);
  assertEquals(routeFor(TEXT_TASK, "deepseek", true, MONDAY_12H, true), [
    "deepseek",
    "mammouth",
    "gemini",
  ]);
  assertEquals(routeFor(IMAGE_TASK, "mammouth", true, MONDAY_12H, true), ["gemini"]);
  // Sans clé Mammouth : comme avant.
  assertEquals(routeFor(TEXT_TASK, "mammouth", false, MONDAY_12H, false), ["gemini"]);
});

Deno.test("Mammouth : modèle par défaut, JSON lu, jetons relevés, réglage refusé retiré (Luna)", async () => {
  Deno.env.set("MAMMOUTH_API_KEY", "test");
  try {
    const calls: { url: string; body: Record<string, unknown> }[] = [];
    const http = (url: string, init: RequestInit) => {
      calls.push({ url, body: JSON.parse(String(init.body)) });
      if (calls.length === 1) return Promise.resolve(new Response("{}", { status: 400 }));
      return Promise.resolve(
        new Response(
          JSON.stringify({
            choices: [{ message: { content: '{"answer":"ok"}' } }],
            usage: {
              prompt_tokens: 1600,
              completion_tokens: 420,
              prompt_tokens_details: { cached_tokens: 0 },
            },
          }),
          { status: 200 },
        ),
      );
    };
    Deno.env.set("MAMMOUTH_MODEL", "gpt-6-luna");
    const out = await callMammouthJson(TEXT_TASK, http);
    assertEquals(out.value, { answer: "ok" });
    assertEquals(out.usage?.provider, "mammouth");
    assertEquals(out.usage?.model, "gpt-6-luna");
    assertEquals(out.usage?.outputTokens, 420);
    assertEquals(calls[0].url, "https://api.mammouth.ai/v1/chat/completions");
    assertEquals(calls[0].body.reasoning_effort, "none");
    assert(!("reasoning_effort" in calls[1].body));
    assertEquals(costUsd(out.usage!), 0.00037);
    await assertRejects(() => callMammouthJson(IMAGE_TASK, http), AppError);
    // Modèle par défaut (Gemini 2.5 Flash-Lite) : pas de réglage de réflexion envoyé.
    Deno.env.delete("MAMMOUTH_MODEL");
    calls.length = 1;
    const lite = await callMammouthJson(TEXT_TASK, http);
    assertEquals(lite.usage?.model, "gemini-2.5-flash-lite");
    assert(!("reasoning_effort" in calls[1].body));
    // Petites tâches : Luna, réflexion coupée.
    calls.length = 1;
    const small = await callMammouthJson({ ...TEXT_TASK, tier: "light" }, http);
    assertEquals(small.usage?.model, "gpt-6-luna");
    assertEquals(calls[1].body.reasoning_effort, "none");
  } finally {
    Deno.env.delete("MAMMOUTH_API_KEY");
    Deno.env.delete("MAMMOUTH_MODEL");
  }
});

Deno.test("Mammouth : crédit épuisé ou panne → indisponible (Gemini prend le relais)", async () => {
  Deno.env.set("MAMMOUTH_API_KEY", "test");
  try {
    for (const status of [402, 429, 503]) {
      resetMammouthPauses();
      const http = () => Promise.resolve(new Response("{}", { status }));
      const error = await assertRejects(() => callMammouthJson(TEXT_TASK, http), AppError);
      assertEquals((error as AppError).code, "AI_UNAVAILABLE");
    }
  } finally {
    Deno.env.delete("MAMMOUTH_API_KEY");
  }
});

Deno.test("Mammouth refuse (429) : pause de 30 s, les appels suivants vont tout de suite chez Google", async () => {
  Deno.env.set("MAMMOUTH_API_KEY", "test");
  Deno.env.set("GEMINI_API_KEY", "test");
  resetMammouthPauses();
  try {
    let mammouthCalls = 0;
    const mammouthHttp = () => {
      mammouthCalls++;
      return Promise.resolve(new Response("{}", { status: 429 }));
    };
    const geminiHttp = () =>
      Promise.resolve(
        new Response(
          JSON.stringify({
            candidates: [{ content: { parts: [{ text: '{"answer":"google"}' }] } }],
          }),
          { status: 200 },
        ),
      );
    // 1er appel : Mammouth refuse, Google répond.
    const first = await callAiJson(TEXT_TASK, { fn: "t", action: "t", mammouthHttp, geminiHttp });
    assertEquals(first.value, { answer: "google" });
    assertEquals(mammouthCalls, 1);
    // 2e appel : Mammouth n'est même pas contacté.
    const second = await callAiJson(TEXT_TASK, { fn: "t", action: "t", mammouthHttp, geminiHttp });
    assertEquals(second.value, { answer: "google" });
    assertEquals(mammouthCalls, 1);
    assert(second.trace.includes("paused"), second.trace);
    // Pause terminée : Mammouth est de nouveau essayé.
    pauseMammouth("gemini-2.5-flash-lite", Date.now() - PAUSE_MS - 1);
    await callAiJson(TEXT_TASK, { fn: "t", action: "t", mammouthHttp, geminiHttp });
    assertEquals(mammouthCalls, 2);
  } finally {
    resetMammouthPauses();
    Deno.env.delete("MAMMOUTH_API_KEY");
    Deno.env.delete("GEMINI_API_KEY");
  }
});

Deno.test("routage : Cloudflare en tout dernier secours des tâches texte, jamais pour les images", () => {
  assertEquals(routeFor(TEXT_TASK, "mammouth", false, MONDAY_12H, true, true), [
    "mammouth",
    "gemini",
    "cloudflare",
  ]);
  assertEquals(routeFor(TEXT_TASK, "mammouth", true, MONDAY_12H, true, true), [
    "mammouth",
    "gemini",
    "deepseek",
    "cloudflare",
  ]);
  assertEquals(routeFor(TEXT_TASK, "mammouth", false, MONDAY_12H, false, true), [
    "gemini",
    "cloudflare",
  ]);
  // Images (2026-12-13) : Gemini, puis le modèle de vision de Cloudflare en secours.
  assertEquals(routeFor(IMAGE_TASK, "mammouth", false, MONDAY_12H, true, true), [
    "gemini",
    "cloudflare",
  ]);
  assertEquals(routeFor(IMAGE_TASK, "cloudflare", false, MONDAY_12H, true, true), ["cloudflare"]);
  assertEquals(routeFor(TEXT_TASK, "mammouth", false, MONDAY_12H, true, false), [
    "mammouth",
    "gemini",
  ]);
});

Deno.test("Cloudflare : URL du compte, mode JSON retiré si refusé, coût nul, allocation épuisée → indisponible", async () => {
  Deno.env.set("CLOUDFLARE_ACCOUNT_ID", "compte123");
  Deno.env.set("CLOUDFLARE_AI_TOKEN", "test");
  try {
    const calls: { url: string; body: Record<string, unknown> }[] = [];
    const http = (url: string, init: RequestInit) => {
      calls.push({ url, body: JSON.parse(String(init.body)) });
      if (calls.length === 1) return Promise.resolve(new Response("{}", { status: 400 }));
      return Promise.resolve(
        new Response(
          JSON.stringify({
            choices: [{ message: { content: '{"answer":"cf"}' } }],
            usage: { prompt_tokens: 2500, completion_tokens: 1000 },
          }),
          { status: 200 },
        ),
      );
    };
    const out = await callWorkersAiJson(TEXT_TASK, http);
    assertEquals(out.value, { answer: "cf" });
    assertEquals(
      calls[0].url,
      "https://api.cloudflare.com/client/v4/accounts/compte123/ai/v1/chat/completions",
    );
    assert("response_format" in calls[0].body);
    assert(!("response_format" in calls[1].body));
    assertEquals(out.usage?.provider, "cloudflare");
    assertEquals(costUsd(out.usage!), 0);
    const quota = () => Promise.resolve(new Response("{}", { status: 429 }));
    const error = await assertRejects(() => callWorkersAiJson(TEXT_TASK, quota), AppError);
    assertEquals((error as AppError).code, "AI_UNAVAILABLE");
    // Images : modèle de vision, photo en data URL avant le texte.
    calls.length = 1;
    const seen = await callWorkersAiJson(IMAGE_TASK, http);
    assertEquals(seen.value, { answer: "cf" });
    const sent = calls[1].body as { model: string; messages: { content: unknown }[] };
    assertEquals(sent.model, "@cf/meta/llama-4-scout-17b-16e-instruct");
    const parts = sent.messages[1].content as { type: string; image_url?: { url: string } }[];
    assertEquals(parts.map((part) => part.type), ["image_url", "text"]);
    assertEquals(parts[0].image_url?.url, "data:image/jpeg;base64,AAAA");
  } finally {
    Deno.env.delete("CLOUDFLARE_ACCOUNT_ID");
    Deno.env.delete("CLOUDFLARE_AI_TOKEN");
  }
});
