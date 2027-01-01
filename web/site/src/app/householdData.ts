// Familles et groupes (W16), mêmes fonctions du serveur que l'application
// (SupabaseHouseholdRepository) : créer, rejoindre, renommer, retirer un membre, quitter, recettes
// d'un groupe, recette d'un autre membre et sa copie privée.
import type { SupabaseClient } from "@supabase/supabase-js";
import type { RecipeDraft } from "@shared/bounds.ts";
import { normalizeInvitationCode } from "@shared/invitation.ts";
import { resolveUnit } from "@shared/ingredients.ts";
import { saveRecipe } from "./data.ts";

export type HouseholdKind = "FAMILY" | "GROUP";
export type HouseholdError = "ACCOUNT_REQUIRED" | "ALREADY_IN_FAMILY" | "NOT_OWNER" | "NOT_MEMBER" | "TOO_MANY_INVITATIONS" | "NETWORK" | "UNKNOWN";
export type JoinRefusal = "INVALID" | "EXPIRED" | "USED" | "FULL" | "ALREADY_MEMBER" | "ALREADY_IN_FAMILY" | "TOO_MANY_ATTEMPTS";
const REFUSALS: JoinRefusal[] = ["INVALID", "EXPIRED", "USED", "FULL", "ALREADY_MEMBER", "ALREADY_IN_FAMILY", "TOO_MANY_ATTEMPTS"];

export class HouseholdFailure extends Error {
  constructor(readonly error: HouseholdError) {
    super(error);
  }
}

/** Erreur métier tirée du message Postgres (`raise exception 'not_owner'`…), comme l'application. */
export function householdError(message: string): HouseholdError {
  if (message.includes("account_required") || message.includes("not_authenticated")) return "ACCOUNT_REQUIRED";
  if (message.includes("already_in_family")) return "ALREADY_IN_FAMILY";
  if (message.includes("not_owner") || message.includes("use_leave")) return "NOT_OWNER";
  if (message.includes("not_member")) return "NOT_MEMBER";
  if (message.includes("too_many_invitations")) return "TOO_MANY_INVITATIONS";
  return "UNKNOWN";
}

async function rpc<T>(db: SupabaseClient, fn: string, args: Record<string, unknown>): Promise<T> {
  let result;
  try {
    result = await db.rpc(fn, args);
  } catch {
    throw new HouseholdFailure("NETWORK");
  }
  if (result.error) {
    const e = result.error as { message?: string; details?: string };
    throw new HouseholdFailure(householdError(`${e.message ?? ""} ${e.details ?? ""}`));
  }
  return result.data as T;
}

export function createHousehold(db: SupabaseClient, kind: HouseholdKind, name: string): Promise<string> {
  return rpc<string>(db, "create_household", { p_kind: kind, p_name: name.trim().slice(0, 40) });
}

export type JoinResult = { joined: true; householdId: string; kind: HouseholdKind } | { joined: false; reason: JoinRefusal };

export async function joinHousehold(db: SupabaseClient, code: string): Promise<JoinResult> {
  const canonical = normalizeInvitationCode(code);
  if (!canonical) return { joined: false, reason: "INVALID" };
  const answer = await rpc<{ status: string; household_id?: string | null; kind?: string | null }>(
    db, "accept_household_invitation", { p_code: canonical },
  );
  if (answer?.status === "OK" && answer.household_id) {
    return { joined: true, householdId: answer.household_id, kind: answer.kind === "FAMILY" ? "FAMILY" : "GROUP" };
  }
  const reason = REFUSALS.find((r) => r === answer?.status) ?? "INVALID";
  return { joined: false, reason };
}

export async function renameHousehold(db: SupabaseClient, id: string, name: string) {
  await rpc(db, "rename_household", { p_household: id, p_name: name.trim().slice(0, 40) });
}

export async function removeMember(db: SupabaseClient, id: string, userId: string) {
  await rpc(db, "remove_household_member", { p_household: id, p_user: userId });
}

/** `keep` : garder une copie de la liste et du planning de la famille, sinon repartir à vide. */
export async function leave(db: SupabaseClient, id: string, keep: boolean) {
  await rpc(db, "leave_household", { p_household: id, p_keep: keep });
}

export interface GroupRecipe {
  recipe_id: string;
  title: string;
  total_time: number | null;
  servings: number | null;
  author: string | null;
  mine: boolean;
}

export async function groupRecipes(db: SupabaseClient, groupId: string): Promise<GroupRecipe[]> {
  return (await rpc<GroupRecipe[] | null>(db, "group_recipes_list", { p_group: groupId })) ?? [];
}

export async function shareToGroup(db: SupabaseClient, groupId: string, recipeId: string) {
  await rpc(db, "share_recipe_to_group", { p_group: groupId, p_recipe: recipeId });
}

export async function unshareFromGroup(db: SupabaseClient, groupId: string, recipeId: string) {
  await rpc(db, "unshare_recipe_from_group", { p_group: groupId, p_recipe: recipeId });
}

interface SharedRow {
  recipe: {
    id: string; title: string; description: string | null; notes?: string | null; servings: number | null; prep_time: number | null; cook_time: number | null;
    total_time: number | null; cuisine: string | null; tags: string[] | null; source_url: string | null; source_name: string | null;
    language: string | null;
  };
  ingredients: { id: string; position: number; group_name: string | null; quantity: number | null; quantity_max: number | null; unit: string | null; name: string; note: string | null; original_text: string | null }[];
  steps: { id: string; position: number; text: string; timer_seconds: number | null }[];
  author: string | null;
}

export type SharedRecipe = SharedRow;

/** Recette d'un autre membre (prévue au planning de ma famille ou partagée dans un de mes groupes), null sinon. */
export async function sharedRecipe(db: SupabaseClient, recipeId: string): Promise<SharedRecipe | null> {
  const row = await rpc<SharedRow | null>(db, "household_recipe", { p_recipe: recipeId });
  return row && typeof row === "object" && row.recipe ? row : null;
}

/** « D'après @pseudo » (CommunityCopies.attribution), suivi de la source d'origine. */
export function attribution(author: string | null, source: string | null, lang: "fr" | "en"): string {
  const from = author ? (lang === "fr" ? `D’après @${author}` : `From @${author}`) : (lang === "fr" ? "D’après la communauté" : "From the community");
  return [from, source?.trim() || null].filter(Boolean).join(" · ").slice(0, 200);
}

/** Copie privée dans mes recettes, sous de nouveaux identifiants, sans photo (FORKED). */
export async function copyShared(db: SupabaseClient, owner: string, shared: SharedRecipe, lang: "fr" | "en", untitled: string): Promise<string> {
  const r = shared.recipe;
  const draft: RecipeDraft = {
    title: r.title, description: r.description, notes: r.notes ?? null, servings: r.servings, prep_time: r.prep_time, cook_time: r.cook_time,
    total_time: r.total_time, cuisine: r.cuisine, tags: r.tags ?? [], source_url: r.source_url,
    source_name: attribution(shared.author, r.source_name, lang), language: r.language,
    ingredients: shared.ingredients.map((i) => ({
      name: i.name, quantity: i.quantity, quantity_max: i.quantity_max, unit: resolveUnit(i.unit) ?? i.unit, note: i.note,
      group_name: i.group_name, original_text: i.original_text,
    })),
    steps: shared.steps.map((s) => ({ text: s.text, timer_seconds: s.timer_seconds })),
  };
  const nulls = (n: number) => Array.from({ length: n }, () => null);
  return saveRecipe(db, owner, { draft, ingredientIds: nulls(draft.ingredients.length), stepIds: nulls(draft.steps.length) }, null, "FORKED", untitled);
}
