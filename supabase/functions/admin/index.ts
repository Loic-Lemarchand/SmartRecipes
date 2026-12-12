// functions/admin/index.ts
// Actions de la console d'administration qui touchent auth.users (site-web.md §5) : bloquer ou
// débloquer la connexion, envoyer un e-mail de réinitialisation du mot de passe, supprimer un compte.
// Verrou : le jeton de l'appelant doit passer public.admin_require() (rôle admin ET aal2) AVANT toute
// utilisation de la clé service_role. Jamais sur un administrateur ni sur soi-même. Tout est journalisé.
// Actions « community_* » (community.ts) : publier dans la Communauté une recette relue dans la page
// « Lots » de la console, et chercher les plats proches pour la ranger dans la bonne famille.
// CORS : seule l'origine de la console (secret ADMIN_ORIGIN) est acceptée.

import { createClient } from "@supabase/supabase-js";
import { AppError, errorResponse, jsonResponse, type ErrorCode } from "../_shared/errors.ts";
import { logWarn } from "../_shared/log.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { handleDelete, storageGatewayFor } from "../delete-account/index.ts";
import { COMMUNITY_ACTIONS, type CommunityDeps, type FamilyCandidate, handleCommunity } from "./community.ts";

export type AdminRequest =
  | { action: "block"; user_id: string }
  | { action: "unblock"; user_id: string }
  | { action: "reset_password"; user_id: string }
  | { action: "delete"; user_id: string; confirm_email: string };

export interface Target {
  email: string | null;
  isAdmin: boolean;
}

/** Tout ce qui parle à Supabase, remplaçable dans les tests. */
export interface AdminDeps extends CommunityDeps {
  /** Id de l'administrateur si le jeton passe admin_require(), sinon AppError. */
  requireAdmin(jwt: string): Promise<string>;
  target(userId: string): Promise<Target | null>;
  setBan(userId: string, blocked: boolean): Promise<void>;
  sendReset(email: string): Promise<void>;
  deleteUser(userId: string): Promise<void>;
  log(adminId: string, action: string, target: string | null, details: Record<string, unknown>): Promise<void>;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ACTIONS = new Set(["block", "unblock", "reset_password", "delete"]);

/** Valide le corps de la requête ; AppError(INVALID_INPUT) sinon. */
export function parseRequest(body: unknown): AdminRequest {
  if (typeof body !== "object" || body === null) throw new AppError("INVALID_INPUT");
  const b = body as Record<string, unknown>;
  if (typeof b.action !== "string" || !ACTIONS.has(b.action)) throw new AppError("INVALID_INPUT");
  if (typeof b.user_id !== "string" || !UUID.test(b.user_id)) throw new AppError("INVALID_INPUT");
  if (b.action === "delete") {
    if (typeof b.confirm_email !== "string" || b.confirm_email.length > 320) throw new AppError("INVALID_INPUT");
    return { action: "delete", user_id: b.user_id, confirm_email: b.confirm_email };
  }
  return { action: b.action as "block" | "unblock" | "reset_password", user_id: b.user_id };
}

/** Coeur testable : vérifie l'appelant et la cible, agit, journalise. */
export async function handleAdmin(jwt: string, body: unknown, deps: AdminDeps): Promise<Record<string, unknown>> {
  const adminId = await deps.requireAdmin(jwt);
  const action = typeof body === "object" && body !== null ? (body as Record<string, unknown>).action : null;
  if (typeof action === "string" && COMMUNITY_ACTIONS.has(action)) {
    return await handleCommunity(adminId, body as Record<string, unknown>, deps);
  }
  const req = parseRequest(body);
  if (req.user_id.toLowerCase() === adminId.toLowerCase()) throw new AppError("FORBIDDEN", { hint: "self" });
  const target = await deps.target(req.user_id);
  if (!target) throw new AppError("NOT_FOUND");
  if (target.isAdmin) throw new AppError("FORBIDDEN", { hint: "admin_target" });

  switch (req.action) {
    case "block":
    case "unblock":
      await deps.setBan(req.user_id, req.action === "block");
      await deps.log(adminId, `user.${req.action}`, req.user_id, {});
      return { ok: true };
    case "reset_password":
      if (!target.email) throw new AppError("INVALID_INPUT", { hint: "no_email" });
      await deps.sendReset(target.email);
      await deps.log(adminId, "user.reset_password", req.user_id, {});
      return { ok: true };
    case "delete": {
      const expected = (target.email ?? "").trim().toLowerCase();
      if (!expected || req.confirm_email.trim().toLowerCase() !== expected) {
        throw new AppError("INVALID_INPUT", { hint: "confirm_email" });
      }
      // Journal d'abord : l'action reste tracée même si la suppression échoue à mi-chemin.
      await deps.log(adminId, "user.delete", req.user_id, { email_domain: expected.split("@")[1] ?? null });
      await deps.deleteUser(req.user_id);
      return { ok: true };
    }
  }
}

/** En-têtes CORS pour l'origine de la console seulement. */
export function corsHeaders(origin: string | null, allowed: string | undefined): Record<string, string> {
  if (!origin || !allowed || origin !== allowed) return { Vary: "Origin" };
  return {
    "Access-Control-Allow-Origin": origin,
    "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Access-Control-Max-Age": "600",
    Vary: "Origin",
  };
}

function liveDeps(): AdminDeps {
  const url = Deno.env.get("SUPABASE_URL")!;
  const anon = Deno.env.get("SUPABASE_ANON_KEY")!;
  const siteUrl = (Deno.env.get("SITE_URL") ?? "").replace(/\/$/, "");
  const admin = supabaseAdmin();
  return {
    async requireAdmin(jwt) {
      const asCaller = createClient(url, anon, {
        auth: { autoRefreshToken: false, persistSession: false },
        global: { headers: { Authorization: `Bearer ${jwt}` } },
      });
      const { data, error } = await asCaller.rpc("admin_require");
      if (error || typeof data !== "string") throw new AppError("FORBIDDEN");
      return data;
    },
    async target(userId) {
      const { data, error } = await admin.auth.admin.getUserById(userId);
      if (error || !data.user) return null;
      const { data: profile } = await admin.from("profiles").select("role").eq("id", userId).maybeSingle();
      return { email: data.user.email ?? null, isAdmin: profile?.role === "admin" };
    },
    async setBan(userId, blocked) {
      // ~100 ans : GoTrue n'a pas de blocage « pour toujours ».
      const { error } = await admin.auth.admin.updateUserById(userId, { ban_duration: blocked ? "876000h" : "none" });
      if (error) throw error;
    },
    async sendReset(email) {
      if (!siteUrl) throw new AppError("AUTH_UNAVAILABLE", { hint: "SITE_URL" });
      const { error } = await admin.auth.resetPasswordForEmail(email, { redirectTo: `${siteUrl}/app/reset` });
      if (error) throw new AppError("AUTH_UNAVAILABLE");
    },
    async deleteUser(userId) {
      await handleDelete(userId, storageGatewayFor(admin), async (id) => {
        const { error } = await admin.auth.admin.deleteUser(id);
        if (error) throw error;
      });
    },
    async familyCandidates(title, limit) {
      const { data, error } = await admin.rpc("community_family_candidates", { p_title: title, p_limit: limit });
      if (error) throw new AppError("AUTH_UNAVAILABLE", { hint: "families" });
      return ((data ?? []) as FamilyCandidate[]).map((f) => ({ ...f, similarity: Number(f.similarity) }));
    },
    async submit(args) {
      const { data, error } = await admin.rpc("community_submit_version", {
        p_author: args.author,
        p_source_recipe_id: args.sourceRecipeId,
        p_forked_from: null,
        p_family_id: args.familyId,
        p_family_title: args.familyTitle,
        p_content: args.content,
        p_image_path: null,
        p_ai_score: args.aiScore,
        p_ai_reasons: [],
      });
      if (error) {
        if (error.message?.includes("content_incomplete")) throw new AppError("INVALID_INPUT", { hint: "content" });
        if (error.message?.includes("quota_exceeded")) throw new AppError("PUBLISH_LIMIT");
        throw error;
      }
      const row = (Array.isArray(data) ? data[0] : data) as { variant_id: string; version_id: string; status: string };
      return row;
    },
    async log(adminId, action, target, details) {
      const { error } = await admin.rpc("admin_log", {
        p_admin: adminId, p_action: action, p_target: target, p_details: details,
      });
      if (error) throw error;
    },
  };
}

if (import.meta.main) {
  Deno.serve(async (req: Request) => {
    const cors = corsHeaders(req.headers.get("Origin"), Deno.env.get("ADMIN_ORIGIN"));
    const withCors = (res: Response) => {
      for (const [k, v] of Object.entries(cors)) res.headers.set(k, v);
      return res;
    };
    if (req.method === "OPTIONS") return withCors(new Response(null, { status: 204 }));
    try {
      if (req.method !== "POST") throw new AppError("INVALID_INPUT");
      const match = (req.headers.get("Authorization") ?? "").match(/^Bearer\s+(.+)$/i);
      if (!match) throw new AppError("UNAUTHORIZED");
      const body = await req.json().catch(() => null);
      return withCors(jsonResponse(await handleAdmin(match[1], body, liveDeps())));
    } catch (e) {
      const code: ErrorCode = e instanceof AppError ? e.code : "AUTH_UNAVAILABLE";
      logWarn({ fn: "admin", event: "admin_error", code });
      return withCors(errorResponse(code, e instanceof AppError ? e.extras : {}));
    }
  });
}
