// Appels de la console : fonctions SQL admin_* (verrou admin_require côté base) et Edge Function « admin ».
import type { SupabaseClient } from "@supabase/supabase-js";
import type { PublicContent } from "@shared/lot.ts";
import { makeClient, supabaseMissing } from "@shared/supabase.ts";

/** Absent seulement dans l'aperçu local sans .env.local (mode démo, voir demo.ts). */
export const supabase: SupabaseClient = supabaseMissing ? (null as unknown as SupabaseClient) : makeClient("faitout-console-auth");

export class ApiError extends Error {
  constructor(public readonly code: string, message?: string) {
    super(message ?? code);
  }
}

async function rpc<T>(fn: string, args: Record<string, unknown> = {}): Promise<T> {
  const { data, error } = await supabase.rpc(fn, args);
  if (error) throw new ApiError(error.message.includes("not_admin") ? "not_admin" : error.message);
  return data as T;
}

export interface Dashboard {
  users: { accounts: number; guests: number; new_7d: number; new_30d: number; suspended: number; active_7d: number };
  signups_30d: { day: string; n: number }[];
  recipes: { total: number; created: number; imported: number; forked: number; new_7d: number };
  ai: { calls_today: number; calls_30d: number; cost_30d: number; images_30d: number; open_reports: number };
  ai_30d: { day: string; calls: number; cost: number }[];
  community: { variants: number; hidden: number; open_reports: number; versions: Record<string, number> };
  households: { families: number; groups: number; members: number };
}

export interface UserRow {
  id: string;
  email: string | null;
  pseudo: string | null;
  role: string;
  is_anonymous: boolean;
  created_at: string;
  last_sign_in_at: string | null;
  last_active_at: string | null;
  suspended_at: string | null;
  banned_until: string | null;
  recipes: number;
  ai_calls_30d: number;
  total: number;
}

export interface UserDetail {
  id: string;
  email: string | null;
  pseudo: string | null;
  role: string;
  is_anonymous: boolean;
  created_at: string;
  last_sign_in_at: string | null;
  last_active_at: string | null;
  email_confirmed_at: string | null;
  banned_until: string | null;
  suspended_at: string | null;
  providers: string[];
  sessions: number;
  language: string | null;
  counts: Record<string, number>;
  ai: { today: number | null; images_today: number | null; calls_30d: number; cost_30d: number; cost_total: number };
  audit: { action: string; at: string; details: Record<string, unknown> }[];
}

export interface ReportRow {
  variant_id: string;
  family_title: string;
  title: string;
  author_pseudo: string | null;
  hidden: boolean;
  open_reports: number;
  reasons: string[];
  last_note: string | null;
  last_report_at: string | null;
}

export interface AiUsageRow { day: string; provider: string; fn: string; calls: number; images: number; cost_usd: number }
export interface AiReportRow {
  id: string; user_id: string | null; kind: string; reason: string; excerpt: string | null; note: string | null;
  status: string; created_at: string;
}
export interface AuditRow {
  id: number; created_at: string; admin_email: string | null; action: string; target_user: string | null;
  target_email: string | null; details: Record<string, unknown>;
}

export interface FamilyCandidate { id: string; title: string; similarity: number; variant_count: number }
export interface ImportResult { variant_id: string; version_id: string; status: string; content: PublicContent }

/** Appel de l'Edge Function « admin » ; l'erreur garde le code renvoyé (hint, sinon error). */
async function invokeAdmin<T>(body: Record<string, unknown>): Promise<T> {
  const { data, error } = await supabase.functions.invoke("admin", { body });
  if (error) {
    let code = "error";
    try {
      const ctx = (error as { context?: Response }).context;
      const json = ctx ? await ctx.json() : null;
      code = json?.hint ?? json?.error ?? code;
    } catch { /* corps illisible */ }
    throw new ApiError(code);
  }
  return data as T;
}

export type UserFilter = "all" | "accounts" | "guests" | "suspended" | "admins";

export const api = {
  whoami: () => rpc<boolean>("admin_whoami"),
  dashboard: () => rpc<Dashboard>("admin_dashboard"),
  users: (search: string, filter: UserFilter, limit: number, offset: number) =>
    rpc<UserRow[]>("admin_users", { p_search: search, p_filter: filter, p_limit: limit, p_offset: offset }),
  user: (id: string) => rpc<UserDetail>("admin_user", { p_user: id }),
  setSuspended: (id: string, suspend: boolean, note: string | null) =>
    rpc<void>("admin_set_suspended", { p_user: id, p_suspend: suspend, p_note: note }),
  resetAiQuota: (id: string) => rpc<void>("admin_reset_ai_quota", { p_user: id }),
  signOutUser: (id: string) => rpc<number>("admin_sign_out_user", { p_user: id }),
  reports: () => rpc<ReportRow[]>("admin_community_reports"),
  setHidden: (variant: string, hidden: boolean) =>
    rpc<void>("admin_community_set_hidden", { p_variant: variant, p_hidden: hidden }),
  communityConfig: () => rpc<Record<string, unknown>>("admin_community_config"),
  setCommunityConfig: (key: string, value: unknown) =>
    rpc<void>("admin_set_community_config", { p_key: key, p_value: value }),
  aiUsage: (days: number) => rpc<AiUsageRow[]>("admin_ai_usage", { p_days: days }),
  aiReports: (status: string | null) => rpc<AiReportRow[]>("admin_ai_reports", { p_status: status }),
  aiReportDone: (id: string) => rpc<void>("admin_ai_report_done", { p_id: id }),
  audit: (limit: number, before: number | null) => rpc<AuditRow[]>("admin_audit", { p_limit: limit, p_before: before }),

  /** Actions sur auth.users, par l'Edge Function « admin ». */
  async account(body: { action: "block" | "unblock" | "reset_password"; user_id: string } |
    { action: "delete"; user_id: string; confirm_email: string }): Promise<void> {
    await invokeAdmin(body);
  },

  /** Plats existants au titre proche (pour ranger une recette dans la bonne famille). */
  async communityCandidates(title: string): Promise<FamilyCandidate[]> {
    return (await invokeAdmin<{ candidates: FamilyCandidate[] }>({ action: "community_candidates", title })).candidates;
  },
  /** Publie une recette relue d'un lot (auteur : l'administrateur connecté). */
  communityImport: (body: { source_key: string; family_id: string | null; family_title: string | null;
    ai_score: number; content: PublicContent }) => invokeAdmin<ImportResult>({ action: "community_import", ...body }),
};

/** Message lisible pour une erreur d'appel. */
export function errorText(e: unknown): string {
  const code = e instanceof ApiError ? e.code : e instanceof Error ? e.message : String(e);
  const known: Record<string, string> = {
    not_admin: "Session refusée par le serveur (rôle ou code à 6 chiffres). Reconnecte-toi.",
    not_allowed: "Action interdite sur un administrateur.",
    admin_target: "Action interdite sur un administrateur.",
    self: "Action interdite sur ton propre compte.",
    confirm_email: "L'adresse saisie ne correspond pas à celle du compte.",
    no_email: "Ce compte n'a pas d'adresse e-mail.",
    SITE_URL: "Le secret SITE_URL n'est pas réglé pour la fonction « admin ».",
    not_found: "Introuvable.",
    invalid_value: "Valeur refusée : le format doit rester le même.",
    PUBLISH_LIMIT: "Limite de publication atteinte.",
    content: "Contenu refusé par le serveur (incomplet ou hors bornes).",
    quantity_max: "Une quantité maximale est plus petite que la quantité.",
    unit_without_quantity: "Une unité sans quantité.",
    families: "Recherche des plats proches indisponible.",
    INVALID_INPUT: "Requête refusée par le serveur.",
  };
  return known[code] ?? `Erreur : ${code}`;
}
