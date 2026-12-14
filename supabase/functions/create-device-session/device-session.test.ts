// functions/create-device-session/device-session.test.ts
// Tests deno : `deno test --allow-all` depuis supabase/functions.

import { assert, assertEquals } from "std/assert";
import { generateCode, handleCreate, sha256Hex } from "./index.ts";
import { handleRedeem } from "../redeem-device-session/index.ts";
import { AppError } from "../_shared/errors.ts";

// --- Faux admin : table device_link_codes en mémoire + rpc redeem ---
interface Row { user_id: string; code_hash: string; target_node_id: string | null; expires_at: string; used_at: string | null }

function fakeAdmin(opts: { recentCodes?: number; email?: string | null } = {}) {
  const rows: Row[] = [];
  const logs: string[] = [];
  const admin = {
    rows,
    from(_table: string) {
      return {
        insert(row: Omit<Row, "used_at">) {
          rows.push({ ...row, used_at: null });
          return Promise.resolve({ error: null });
        },
        select(_cols: string, _opts: unknown) {
          return {
            eq() { return this; },
            gte() {
              // Simule le comptage pour la limite de fréquence.
              return Promise.resolve({ count: opts.recentCodes ?? 0 });
            },
          };
        },
      };
    },
    rpc(name: string, args: { p_code_hash: string; p_node_id: string }) {
      if (name === "redeem_device_link_code") {
        // Mêmes conditions que la fonction SQL (migration 0010), dont le contrôle du nœud cible.
        const row = rows.find((r) =>
          r.code_hash === args.p_code_hash && r.used_at === null && new Date(r.expires_at) > new Date() &&
          (r.target_node_id === null || r.target_node_id === args.p_node_id)
        );
        if (!row) return Promise.resolve({ data: null, error: null });
        row.used_at = new Date().toISOString();
        return Promise.resolve({ data: row.user_id, error: null });
      }
      return Promise.resolve({ data: null, error: null });
    },
    auth: {
      admin: {
        getUserById(id: string) {
          return Promise.resolve({ data: { user: { id, email: opts.email === undefined ? "a@b.co" : opts.email } }, error: null });
        },
        generateLink(_p: unknown) {
          return Promise.resolve({ data: { properties: { hashed_token: "HASHED_TOKEN_SECRET" } }, error: null });
        },
      },
    },
    logs,
    // deno-lint-ignore no-explicit-any
  } as any;
  return admin;
}

Deno.test("generateCode : 43 caractères base64url", () => {
  const code = generateCode();
  assertEquals(code.length, 43);
  assert(/^[A-Za-z0-9_-]+$/.test(code), "base64url sans padding");
});

Deno.test("sha256Hex : 64 caractères hex", async () => {
  const hex = await sha256Hex("abc");
  assertEquals(hex.length, 64);
  assert(/^[0-9a-f]+$/.test(hex));
});

Deno.test("create : stocke le hash, jamais le code en clair", async () => {
  const admin = fakeAdmin();
  const result = await handleCreate(admin, "u1", "node-1");
  assertEquals(result.expiresIn, 60);
  // La table ne contient que le hash, pas le code.
  const stored = admin.rows[0];
  assertEquals(stored.code_hash, await sha256Hex(result.code));
  assert(stored.code_hash !== result.code);
});

Deno.test("create : limite de fréquence 3/min → RATE_LIMITED", async () => {
  const admin = fakeAdmin({ recentCodes: 3 });
  let threw = false;
  try {
    await handleCreate(admin, "u1", null);
  } catch (e) {
    threw = e instanceof AppError && e.code === "RATE_LIMITED";
  }
  assert(threw);
});

Deno.test("redeem : code valide → token_hash, usage unique", async () => {
  const admin = fakeAdmin();
  const created = await handleCreate(admin, "u1", "node-1");

  const r1 = await handleRedeem(admin, created.code, "node-1");
  assertEquals(r1.type, "email");
  assertEquals(r1.tokenHash, "HASHED_TOKEN_SECRET");

  // 2e échange du même code → CODE_INVALID (déjà utilisé).
  let threw = false;
  try {
    await handleRedeem(admin, created.code, "node-1");
  } catch (e) {
    threw = e instanceof AppError && e.code === "CODE_INVALID";
  }
  assert(threw, "usage unique");
});

Deno.test("redeem : mauvais nœud → CODE_INVALID", async () => {
  const admin = fakeAdmin();
  const created = await handleCreate(admin, "u1", "node-1");
  let threw = false;
  try {
    await handleRedeem(admin, created.code, "node-AUTRE");
  } catch (e) {
    threw = e instanceof AppError && e.code === "CODE_INVALID";
  }
  assert(threw);
});

Deno.test("redeem : entrée invalide (code de mauvaise longueur) → INVALID_INPUT", async () => {
  const admin = fakeAdmin();
  let threw = false;
  try {
    await handleRedeem(admin, "trop-court", "node-1");
  } catch (e) {
    threw = e instanceof AppError && e.code === "INVALID_INPUT";
  }
  assert(threw);
});
