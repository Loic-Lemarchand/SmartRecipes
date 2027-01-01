// « Ce soir ? » avec la vraie IA (CI : .github/workflows/essais-ia.yml), sur une bibliothèque inventée.
// Ailleurs, l'essai est ignoré. L'IA varie : l'essai n'échoue que s'il est faux deux fois de suite.
import { assertEquals } from "std/assert";
import { fakeAdmin } from "../parse-recipe/essais/check.ts";
import { unavailable, useRelay } from "../parse-recipe/essais/relais.ts";
import { ABSURD, JANUARY } from "./essais.ts";
import { handleTonight } from "./index.ts";

const RELAY = Deno.env.get("ESSAIS_RELAIS");
const reason = await unavailable(RELAY);
if (reason === null) useRelay(RELAY!);
else console.log(`::warning::Essai « Ce soir ? » avec la vraie IA ignoré : ${reason}.`);

async function problems(): Promise<string[]> {
  const { picks, diagnostics } = await handleTonight(JANUARY, { admin: fakeAdmin(), userId: "essai" });
  const titles = new Map(JANUARY.candidates.map((c) => [c.ref, c.title]));
  console.log(`  ${diagnostics}\n${picks.map((p) => `  ${titles.get(p.ref)} : ${p.reason}`).join("\n")}`);
  const refs = picks.map((p) => p.ref);
  return [
    ...refs.filter((r) => ABSURD.includes(r)).map((r) => `absurde ce soir : ${titles.get(r)}`),
    ...(refs.includes("m2") && refs.includes("m3") ? ["deux carbonaras"] : []),
    ...(refs.length < 3 ? [`seulement ${refs.length} choix`] : []),
    ...picks.filter((p) => p.reason === "").map((p) => `sans raison : ${titles.get(p.ref)}`),
  ];
}

Deno.test({
  name: "ce soir : choix logique un vendredi de janvier",
  ignore: reason !== null,
  sanitizeOps: false,
  sanitizeResources: false,
  fn: async () => {
    const first = await problems();
    if (first.length > 0) assertEquals(await problems(), []);
  },
});
