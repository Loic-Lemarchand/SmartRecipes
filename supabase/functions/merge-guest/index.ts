// functions/merge-guest/index.ts
// Application sans compte (2026-11-07) : un invité (utilisateur anonyme) se connecte à un compte
// EXISTANT ; ses données y sont fusionnées. Appel authentifié par le compte, avec le jeton de
// l'invité dans le corps ({ guest_token }) :
// 1) vérifie que ce jeton est bien celui d'un invité, différent du compte ;
// 2) déplace ses photos recipe-images/{invité}/… vers recipe-images/{compte}/… ;
// 3) réattribue ses lignes (SQL merge_guest) ;
// 4) supprime l'invité (ce qui reste part en cascade).
// Créer un compte depuis l'invité (même identifiant) ne passe pas par ici.

import { AppError, errorResponse, jsonResponse } from "../_shared/errors.ts";
import { logInfo, logWarn, userHash } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";
import { listAll, type StorageGateway, storageGatewayFor } from "../delete-account/index.ts";

/** Opérations nécessaires, injectables pour les tests. */
export interface MergeDeps {
  /** Identifiant d'un jeton s'il appartient à un invité ; null sinon. */
  guestOf(token: string): Promise<string | null>;
  storage: StorageGateway;
  move(from: string, to: string): Promise<void>;
  mergeRows(guest: string, user: string): Promise<number>;
  deleteUser(id: string): Promise<void>;
}

export async function handleMerge(userId: string, body: unknown, deps: MergeDeps): Promise<{ recipes: number }> {
  // deno-lint-ignore no-explicit-any
  const token = (body as any)?.guest_token;
  if (typeof token !== "string" || token.length < 20 || token.length > 4096) throw new AppError("INVALID_INPUT");
  const guest = await deps.guestOf(token);
  if (!guest || guest === userId) throw new AppError("UNAUTHORIZED");

  for (const path of await listAll(deps.storage, guest)) {
    await deps.move(path, userId + path.slice(guest.length));
  }
  const recipes = await deps.mergeRows(guest, userId);
  await deps.deleteUser(guest);
  return { recipes };
}

if (import.meta.main) {
  Deno.serve(async (req: Request) => {
    const started = Date.now();
    try {
      const user = await requireUser(req);
      if (user.anonymous) throw new AppError("ACCOUNT_REQUIRED");
      const admin = supabaseAdmin();
      const body = await req.json().catch(() => ({}));
      const result = await handleMerge(user.id, body, {
        async guestOf(token) {
          const { data, error } = await admin.auth.getUser(token);
          return !error && data.user?.is_anonymous === true ? data.user.id : null;
        },
        storage: storageGatewayFor(admin),
        async move(from, to) {
          const { error } = await admin.storage.from("recipe-images").move(from, to);
          if (error) throw error;
        },
        async mergeRows(guest, target) {
          const { data, error } = await admin.rpc("merge_guest", { p_guest: guest, p_user: target });
          if (error) throw error;
          return typeof data === "number" ? data : 0;
        },
        async deleteUser(id) {
          const { error } = await admin.auth.admin.deleteUser(id);
          if (error) throw error;
        },
      });
      logInfo({ fn: "merge-guest", event: "merged", durationMs: Date.now() - started, userHash: await userHash(user.id) });
      return jsonResponse(result);
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "merge-guest", event: "merge_error", code: e.code });
        return errorResponse(e.code, e.extras);
      }
      logWarn({ fn: "merge-guest", event: "merge_error", code: "UNEXPECTED" });
      return errorResponse("MERGE_FAILED");
    }
  });
}
