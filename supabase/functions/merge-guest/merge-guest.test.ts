// functions/merge-guest/merge-guest.test.ts

import { assertEquals, assertRejects } from "std/assert";
import { handleMerge, type MergeDeps } from "./index.ts";
import { AppError } from "../_shared/errors.ts";

const GUEST = "11111111-1111-1111-1111-111111111111";
const USER = "22222222-2222-2222-2222-222222222222";
const TOKEN = "x".repeat(40);

function fakeDeps(guestId: string | null) {
  const log: string[] = [];
  const deps: MergeDeps = {
    guestOf: () => Promise.resolve(guestId),
    storage: {
      list: (prefix) =>
        Promise.resolve(
          prefix === GUEST
            ? [{ name: "r1", id: null }]
            : prefix === `${GUEST}/r1`
            ? [{ name: "a.webp", id: "1" }, { name: "a_thumb.webp", id: "2" }]
            : [],
        ),
      remove: () => Promise.resolve(),
    },
    move: (from, to) => {
      log.push(`move ${from} -> ${to}`);
      return Promise.resolve();
    },
    mergeRows: (guest, user) => {
      log.push(`merge ${guest} -> ${user}`);
      return Promise.resolve(3);
    },
    deleteUser: (id) => {
      log.push(`delete ${id}`);
      return Promise.resolve();
    },
  };
  return { deps, log };
}

Deno.test("fusion : photos déplacées, lignes réattribuées, invité supprimé, dans cet ordre", async () => {
  const { deps, log } = fakeDeps(GUEST);
  const out = await handleMerge(USER, { guest_token: TOKEN }, deps);
  assertEquals(out, { recipes: 3 });
  assertEquals(log, [
    `move ${GUEST}/r1/a.webp -> ${USER}/r1/a.webp`,
    `move ${GUEST}/r1/a_thumb.webp -> ${USER}/r1/a_thumb.webp`,
    `merge ${GUEST} -> ${USER}`,
    `delete ${GUEST}`,
  ]);
});

Deno.test("fusion refusée : jeton absent, pas un invité, ou le compte lui-même", async () => {
  await assertRejects(() => handleMerge(USER, {}, fakeDeps(GUEST).deps), AppError);
  await assertRejects(() => handleMerge(USER, { guest_token: TOKEN }, fakeDeps(null).deps), AppError);
  await assertRejects(() => handleMerge(USER, { guest_token: TOKEN }, fakeDeps(USER).deps), AppError);
});
