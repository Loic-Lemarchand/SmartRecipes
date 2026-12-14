// functions/admin/admin.test.ts — verrous et règles de la fonction d'administration.

import { assertEquals, assertRejects } from "std/assert";
import { AppError } from "../_shared/errors.ts";
import { type AdminDeps, corsHeaders, handleAdmin, parseRequest } from "./index.ts";

const ADMIN = "aaaaaaaa-0000-4000-8000-000000000001";
const USER = "bbbbbbbb-0000-4000-8000-000000000002";
const OTHER_ADMIN = "cccccccc-0000-4000-8000-000000000003";

function fakeDeps(opts: { isAdmin?: boolean } = {}) {
  const calls: string[] = [];
  const deps: AdminDeps = {
    requireAdmin: (jwt) => {
      if (jwt !== "ok" || opts.isAdmin === false) return Promise.reject(new AppError("FORBIDDEN"));
      return Promise.resolve(ADMIN);
    },
    target: (id) =>
      Promise.resolve(
        id === USER ? { email: "Ugo@Example.com", isAdmin: false }
        : id === OTHER_ADMIN ? { email: "zoe@example.com", isAdmin: true }
        : null,
      ),
    setBan: (id, blocked) => { calls.push(`ban:${id}:${blocked}`); return Promise.resolve(); },
    sendReset: (email) => { calls.push(`reset:${email}`); return Promise.resolve(); },
    deleteUser: (id) => { calls.push(`delete:${id}`); return Promise.resolve(); },
    log: (_a, action, target) => { calls.push(`log:${action}:${target}`); return Promise.resolve(); },
    familyCandidates: () => Promise.resolve([]),
    submit: () => { calls.push("submit"); return Promise.resolve({ variant_id: "v", version_id: "w", status: "VERIFIED" }); },
  };
  return { deps, calls };
}

async function code(p: Promise<unknown>): Promise<string> {
  const e = await assertRejects(() => p);
  return (e as AppError).code;
}

Deno.test("un jeton qui ne passe pas admin_require ne fait rien", async () => {
  const { deps, calls } = fakeDeps();
  assertEquals(await code(handleAdmin("bad", { action: "block", user_id: USER }, deps)), "FORBIDDEN");
  assertEquals(calls, []);
});

Deno.test("le verrou passe avant la lecture du corps", async () => {
  const { deps } = fakeDeps({ isAdmin: false });
  assertEquals(await code(handleAdmin("ok", null, deps)), "FORBIDDEN");
});

Deno.test("bloquer un utilisateur : ban puis journal", async () => {
  const { deps, calls } = fakeDeps();
  await handleAdmin("ok", { action: "block", user_id: USER }, deps);
  assertEquals(calls, [`ban:${USER}:true`, `log:user.block:${USER}`]);
});

Deno.test("jamais sur soi-même ni sur un autre administrateur", async () => {
  const { deps, calls } = fakeDeps();
  assertEquals(await code(handleAdmin("ok", { action: "block", user_id: ADMIN }, deps)), "FORBIDDEN");
  assertEquals(await code(handleAdmin("ok", { action: "delete", user_id: OTHER_ADMIN, confirm_email: "zoe@example.com" }, deps)), "FORBIDDEN");
  assertEquals(calls, []);
});

Deno.test("supprimer exige l'e-mail exact (casse ignorée), journal avant suppression", async () => {
  const { deps, calls } = fakeDeps();
  assertEquals(await code(handleAdmin("ok", { action: "delete", user_id: USER, confirm_email: "autre@example.com" }, deps)), "INVALID_INPUT");
  assertEquals(calls, []);
  await handleAdmin("ok", { action: "delete", user_id: USER, confirm_email: " ugo@example.COM " }, deps);
  assertEquals(calls, [`log:user.delete:${USER}`, `delete:${USER}`]);
});

Deno.test("réinitialisation du mot de passe envoyée à l'adresse du compte", async () => {
  const { deps, calls } = fakeDeps();
  await handleAdmin("ok", { action: "reset_password", user_id: USER }, deps);
  assertEquals(calls, ["reset:Ugo@Example.com", `log:user.reset_password:${USER}`]);
});

Deno.test("utilisateur inconnu", async () => {
  const { deps } = fakeDeps();
  assertEquals(await code(handleAdmin("ok", { action: "unblock", user_id: "dddddddd-0000-4000-8000-000000000004" }, deps)), "NOT_FOUND");
});

Deno.test("corps invalide", () => {
  for (const body of [null, {}, { action: "drop", user_id: USER }, { action: "block", user_id: "x" }, { action: "delete", user_id: USER }]) {
    let c = "";
    try { parseRequest(body); } catch (e) { c = (e as AppError).code; }
    assertEquals(c, "INVALID_INPUT");
  }
});

Deno.test("CORS : seulement l'origine de la console", () => {
  assertEquals(corsHeaders("https://console.example", "https://console.example")["Access-Control-Allow-Origin"], "https://console.example");
  assertEquals(corsHeaders("https://evil.example", "https://console.example")["Access-Control-Allow-Origin"], undefined);
  assertEquals(corsHeaders("https://console.example", undefined)["Access-Control-Allow-Origin"], undefined);
});
