// functions/delete-account/index.ts
// Suppression de compte (design §6.5, EX-63). 1) supprime tous les objets recipe-images/{uid}/… par
// parcours récursif (list ne liste qu'un niveau) ; 2) auth.admin.deleteUser (cascade SQL). Échec de
// l'étape 1 → 500 DELETE_FAILED sans supprimer l'utilisateur (idempotent, relançable).

import type { SupabaseClient } from "@supabase/supabase-js";
import { AppError, errorResponse } from "../_shared/errors.ts";
import { withSiteCors } from "../_shared/cors.ts";
import { logWarn } from "../_shared/log.ts";
import { requireUser } from "../_shared/auth.ts";
import { supabaseAdmin } from "../_shared/supabase-admin.ts";

const BUCKET = "recipe-images";
const PAGE = 1000;
const REMOVE_BATCH = 100;
const MAX_DEPTH = 4;

/** Entrée de Storage.list : fichier si id non nul, dossier si id nul. */
interface StorageEntry {
  name: string;
  id: string | null;
}

/** Abstraction minimale du Storage pour les tests. */
export interface StorageGateway {
  list(prefix: string, limit: number, offset: number): Promise<StorageEntry[]>;
  remove(paths: string[]): Promise<void>;
}

/** Parcourt récursivement [prefix] et collecte tous les chemins de fichiers (design §6.5). */
export async function listAll(gw: StorageGateway, prefix: string, depth = 0): Promise<string[]> {
  if (depth > MAX_DEPTH) return [];
  const files: string[] = [];
  let offset = 0;
  while (true) {
    const page = await gw.list(prefix, PAGE, offset);
    if (page.length === 0) break;
    for (const entry of page) {
      const path = prefix ? `${prefix}/${entry.name}` : entry.name;
      if (entry.id !== null) {
        files.push(path); // fichier
      } else {
        files.push(...await listAll(gw, path, depth + 1)); // dossier
      }
    }
    if (page.length < PAGE) break;
    offset += PAGE;
  }
  return files;
}

/** Supprime tous les objets de l'utilisateur, en deux passages pour vérifier qu'il ne reste rien. */
export async function deleteUserStorage(gw: StorageGateway, userId: string): Promise<void> {
  for (let pass = 0; pass < 2; pass++) {
    const paths = await listAll(gw, userId);
    if (paths.length === 0) return;
    for (let i = 0; i < paths.length; i += REMOVE_BATCH) {
      await gw.remove(paths.slice(i, i + REMOVE_BATCH));
    }
  }
}

/** Coeur de la fonction, testable : supprime le Storage puis l'utilisateur. */
export async function handleDelete(
  userId: string,
  gw: StorageGateway,
  deleteUser: (id: string) => Promise<void>,
): Promise<void> {
  // Étape 1 : Storage. Échec → DELETE_FAILED, l'utilisateur n'est PAS supprimé (idempotent).
  try {
    await deleteUserStorage(gw, userId);
  } catch {
    throw new AppError("DELETE_FAILED");
  }
  // Étape 2 : suppression de l'utilisateur (cascade SQL on delete).
  await deleteUser(userId);
}

export function storageGatewayFor(admin: SupabaseClient): StorageGateway {
  const bucket = admin.storage.from(BUCKET);
  return {
    async list(prefix, limit, offset) {
      const { data, error } = await bucket.list(prefix, { limit, offset });
      if (error) throw error;
      return (data ?? []).map((d) => ({ name: d.name, id: (d as { id: string | null }).id }));
    },
    async remove(paths) {
      const { error } = await bucket.remove(paths);
      if (error) throw error;
    },
  };
}

if (import.meta.main) {
  Deno.serve(withSiteCors(async (req: Request) => {
    try {
      const user = await requireUser(req);
      const admin = supabaseAdmin();
      await handleDelete(
        user.id,
        storageGatewayFor(admin),
        async (id) => {
          const { error } = await admin.auth.admin.deleteUser(id);
          if (error) throw error;
        },
      );
      return new Response(null, { status: 204 });
    } catch (e) {
      if (e instanceof AppError) {
        logWarn({ fn: "delete-account", event: "delete_error", code: e.code });
        return errorResponse(e.code, e.extras);
      }
      logWarn({ fn: "delete-account", event: "delete_error", code: "UNEXPECTED" });
      return errorResponse("DELETE_FAILED");
    }
  }));
}
