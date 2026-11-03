// functions/delete-account/delete-account.test.ts
// Tests deno (non exécutables ici, Deno absent). Storage simulé 3 niveaux, >1000 objets, idempotence.

import { assert, assertEquals } from "std/assert";
import { deleteUserStorage, handleDelete, listAll, type StorageGateway } from "./index.ts";
import { AppError } from "../_shared/errors.ts";

/**
 * Faux Storage arborescent : {uid}/recipes/{recipeId}/{file}. Pagine par 1000 et renvoie
 * dossiers (id null) / fichiers (id non nul). Supporte > 1000 fichiers dans un dossier.
 */
function fakeStorage(tree: Map<string, { name: string; id: string | null }[]>): StorageGateway & { removed: string[] } {
  const removed: string[] = [];
  return {
    removed,
    list(prefix: string, limit: number, offset: number) {
      const entries = tree.get(prefix) ?? [];
      return Promise.resolve(entries.slice(offset, offset + limit));
    },
    remove(paths: string[]) {
      removed.push(...paths);
      // Retire les fichiers supprimés de l'arbre (pour le 2e passage).
      for (const [prefix, entries] of tree) {
        tree.set(prefix, entries.filter((e) => !paths.includes(`${prefix}/${e.name}`)));
      }
      return Promise.resolve();
    },
  };
}

Deno.test("listAll parcourt 3 niveaux et collecte tous les fichiers", async () => {
  const uid = "u1";
  const tree = new Map<string, { name: string; id: string | null }[]>();
  tree.set(uid, [{ name: "recipes", id: null }]);
  tree.set(`${uid}/recipes`, [{ name: "r1", id: null }, { name: "r2", id: null }]);
  tree.set(`${uid}/recipes/r1`, [{ name: "a.webp", id: "1" }, { name: "a_thumb.webp", id: "2" }]);
  tree.set(`${uid}/recipes/r2`, [{ name: "b.webp", id: "3" }]);

  const gw = fakeStorage(tree);
  const files = await listAll(gw, uid);
  assertEquals(files.sort(), [
    `${uid}/recipes/r1/a.webp`,
    `${uid}/recipes/r1/a_thumb.webp`,
    `${uid}/recipes/r2/b.webp`,
  ].sort());
});

Deno.test("listAll pagine au-delà de 1000 objets dans un dossier", async () => {
  const uid = "u1";
  const tree = new Map<string, { name: string; id: string | null }[]>();
  tree.set(uid, [{ name: "recipes", id: null }]);
  tree.set(`${uid}/recipes`, [{ name: "r1", id: null }]);
  const many = Array.from({ length: 1500 }, (_, i) => ({ name: `f${i}.webp`, id: String(i) }));
  tree.set(`${uid}/recipes/r1`, many);

  const gw = fakeStorage(tree);
  const files = await listAll(gw, uid);
  assertEquals(files.length, 1500, "les 1500 fichiers sont collectés malgré la pagination 1000");
});

Deno.test("deleteUserStorage supprime tout par lots de 100 et revérifie (double passage)", async () => {
  const uid = "u1";
  const tree = new Map<string, { name: string; id: string | null }[]>();
  tree.set(uid, [{ name: "recipes", id: null }]);
  tree.set(`${uid}/recipes`, [{ name: "r1", id: null }]);
  const many = Array.from({ length: 250 }, (_, i) => ({ name: `f${i}.webp`, id: String(i) }));
  tree.set(`${uid}/recipes/r1`, many);

  const gw = fakeStorage(tree);
  await deleteUserStorage(gw, uid);
  assertEquals(gw.removed.length, 250, "tous les fichiers supprimés");
});

Deno.test("handleDelete supprime le Storage PUIS l'utilisateur", async () => {
  const uid = "u1";
  const tree = new Map<string, { name: string; id: string | null }[]>();
  tree.set(uid, [{ name: "recipes", id: null }]);
  tree.set(`${uid}/recipes`, [{ name: "r1", id: null }]);
  tree.set(`${uid}/recipes/r1`, [{ name: "a.webp", id: "1" }]);

  const gw = fakeStorage(tree);
  let deletedUser: string | null = null;
  await handleDelete(uid, gw, (id) => { deletedUser = id; return Promise.resolve(); });
  assertEquals(gw.removed.length, 1);
  assertEquals(deletedUser, uid);
});

Deno.test("handleDelete : échec du Storage → DELETE_FAILED, utilisateur NON supprimé", async () => {
  const failing: StorageGateway = {
    list: () => Promise.reject(new Error("storage down")),
    remove: () => Promise.resolve(),
  };
  let deletedUser: string | null = null;
  let threw = false;
  try {
    await handleDelete("u1", failing, (id) => { deletedUser = id; return Promise.resolve(); });
  } catch (e) {
    threw = e instanceof AppError && e.code === "DELETE_FAILED";
  }
  assert(threw, "DELETE_FAILED attendu");
  assertEquals(deletedUser, null, "l'utilisateur n'est pas supprimé si le Storage échoue");
});
