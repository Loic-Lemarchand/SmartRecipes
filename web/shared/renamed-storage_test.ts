import { deepStrictEqual as assertEquals } from "node:assert";
import { renameStorageKeys } from "./renamed-storage.ts";

function memory(entries: Record<string, string>): Storage {
  const map = new Map(Object.entries(entries));
  return {
    get length() {
      return map.size;
    },
    key: (i: number) => [...map.keys()][i] ?? null,
    getItem: (k: string) => map.get(k) ?? null,
    setItem: (k: string, v: string) => void map.set(k, v),
    removeItem: (k: string) => void map.delete(k),
    clear: () => map.clear(),
    dump: () => Object.fromEntries(map),
  } as unknown as Storage;
}
const dump = (s: Storage) => (s as unknown as { dump(): Record<string, string> }).dump();

Deno.test("les clés de Mijote passent sous Faitout, le reste ne bouge pas", () => {
  const s = memory({ "mijote.site": "session", "mijote-console-auth": "admin", "mijote.kitchen.u1": "{}", autre: "x" });
  renameStorageKeys(s);
  assertEquals(dump(s), { "faitout.site": "session", "faitout-console-auth": "admin", "faitout.kitchen.u1": "{}", autre: "x" });
});

Deno.test("une valeur déjà enregistrée sous Faitout est gardée", () => {
  const s = memory({ "mijote.lang": "en", "faitout.lang": "fr" });
  renameStorageKeys(s);
  assertEquals(dump(s), { "faitout.lang": "fr" });
});
