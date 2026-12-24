import { assertEquals } from "std/assert";
import { AUDIENCE, handleRelay } from "./relay.ts";

const RSA = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
const pair = () =>
  crypto.subtle.generateKey({ ...RSA, modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]) }, true, ["sign", "verify"]);
const GITHUB = await pair();
const NOW = 1_800_000_000;
const CLAIMS = {
  iss: "https://token.actions.githubusercontent.com", aud: AUDIENCE, exp: NOW + 300, nbf: NOW - 10, repository_id: "1400704057",
  event_name: "pull_request", run_id: "1", run_attempt: "1",
  workflow_ref: "Loic-Lemarchand/SmartRecipes/.github/workflows/essais-ia.yml@refs/pull/18/merge",
};

const encode = (data: Uint8Array) => btoa(String.fromCharCode(...data)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const text = (value: unknown) => encode(new TextEncoder().encode(JSON.stringify(value)));

async function token(claims: object, key = GITHUB.privateKey, alg = "RS256") {
  const signed = `${text({ alg, kid: "k1" })}.${text(claims)}`;
  return `${signed}.${encode(new Uint8Array(await crypto.subtle.sign(RSA.name, key, new TextEncoder().encode(signed))))}`;
}

const MODEL = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent";
const DEMAND = { url: MODEL, body: { contents: [], generationConfig: { maxOutputTokens: 8192 } } };

async function call(jwt: string, demand: unknown = DEMAND) {
  const sent: { url: string; init?: RequestInit }[] = [];
  const jwk = await crypto.subtle.exportKey("jwk", GITHUB.publicKey);
  const res = await handleRelay(
    new Request("https://relais", { method: "POST", headers: { "x-github-token": jwt }, body: JSON.stringify(demand) }),
    {
      env: (name) => `cle-${name}`,
      now: () => NOW * 1000,
      http: (url, init) => {
        if (url.endsWith("/jwks")) return Promise.resolve(Response.json({ keys: [{ ...jwk, kid: "k1" }] }));
        sent.push({ url, init });
        return Promise.resolve(Response.json({ ok: true }, { status: 200 }));
      },
    },
  );
  return { status: res.status, body: await res.json(), sent };
}

Deno.test("relais : notre workflow est accepté, la clé est ajoutée côté serveur", async () => {
  const { status, body, sent } = await call(await token(CLAIMS));
  assertEquals([status, body], [200, { ok: true }]);
  assertEquals(sent[0].url, MODEL);
  assertEquals(new Headers(sent[0].init?.headers).get("x-goog-api-key"), "cle-GEMINI_API_KEY");
});

Deno.test("relais : jeton absent, falsifié, périmé, d'un autre dépôt ou d'un autre workflow refusé sans appel", async () => {
  const good = await token(CLAIMS);
  const [head, , signature] = good.split(".");
  const refused = [
    "", "a.b.c",
    await token(CLAIMS, (await pair()).privateKey),
    await token(CLAIMS, GITHUB.privateKey, "none"),
    `${head}.${text({ ...CLAIMS, run_id: "2" })}.${signature}`,
    await token({ ...CLAIMS, exp: NOW - 1 }),
    await token({ ...CLAIMS, aud: "autre" }),
    await token({ ...CLAIMS, iss: "https://exemple.fr" }),
    await token({ ...CLAIMS, repository_id: "42" }),
    await token({ ...CLAIMS, event_name: "pull_request_target" }),
    await token({ ...CLAIMS, workflow_ref: "Loic-Lemarchand/SmartRecipes/.github/workflows/apk.yml@refs/heads/main" }),
  ];
  for (const jwt of refused) {
    const { status, sent } = await call(jwt);
    assertEquals([status, sent.length], [403, 0]);
  }
});

Deno.test("relais : autre adresse, modèle cher ou réponse illimitée refusés", async () => {
  const jwt = await token(CLAIMS);
  const demands: [unknown, string][] = [
    [{ ...DEMAND, url: "https://exemple.fr/" }, "url"],
    [{ ...DEMAND, url: `${MODEL}?key=x` }, "url"],
    [{ ...DEMAND, url: MODEL.replace("3.1-flash-lite", "3-pro") }, "model"],
    [{ ...DEMAND, url: MODEL.replace("3.1-flash-lite", "2.5-flash-image") }, "model"],
    [{ ...DEMAND, body: { contents: [] } }, "max_tokens"],
    [{ url: "https://api.mammouth.ai/v1/chat/completions", body: { model: "gpt-6", max_tokens: 10 } }, "model"],
    [null, "bad_request"],
  ];
  for (const [demand, error] of demands) {
    const { status, body, sent } = await call(jwt, demand);
    assertEquals([status, body.error, sent.length], [400, error, 0]);
  }
});
