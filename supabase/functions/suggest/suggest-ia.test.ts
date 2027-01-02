// Suggestions avec la vraie IA (CI : .github/workflows/essais-ia.yml), sur des recettes inventées.
// Ailleurs, l'essai est ignoré. L'IA varie : un essai n'échoue que s'il est faux deux fois de suite.
import { assertEquals } from "std/assert";
import { fakeAdmin } from "../parse-recipe/essais/check.ts";
import { unavailable, useRelay } from "../parse-recipe/essais/relais.ts";
import { ABSURD, COMMUNITY, JANUARY, WEEK } from "./essais.ts";
import { handleSuggest } from "./index.ts";
import type { Pick, SuggestInput } from "./suggest.ts";

const RELAY = Deno.env.get("ESSAIS_RELAIS");
const reason = await unavailable(RELAY);
if (reason === null) useRelay(RELAY!);
else console.log(`::warning::Essai des suggestions avec la vraie IA ignoré : ${reason}.`);

type Check = (picks: Pick[], refs: string[]) => string[];

async function problems(input: SuggestInput, check: Check): Promise<string[]> {
  const { picks, diagnostics } = await handleSuggest(input, { admin: fakeAdmin(), userId: "essai" });
  const titles = new Map(input.candidates.map((c) => [c.ref, c.title]));
  console.log(`  ${diagnostics}\n${picks.map((p) => `  ${p.slot ?? ""} ${titles.get(p.ref)} : ${p.reason}`).join("\n")}`);
  return [
    ...check(picks, picks.map((p) => p.ref)),
    ...picks.filter((p) => p.reason === "").map((p) => `sans raison : ${titles.get(p.ref)}`),
  ];
}

function essai(name: string, input: SuggestInput, check: Check) {
  Deno.test({
    name,
    ignore: reason !== null,
    sanitizeOps: false,
    sanitizeResources: false,
    fn: async () => {
      const first = await problems(input, check);
      if (first.length > 0) assertEquals(await problems(input, check), []);
    },
  });
}

const absurd = (refs: string[], bad: string[]) => refs.filter((r) => bad.includes(r)).map((r) => `absurde : ${r}`);
const twoCarbonaras = (refs: string[]) => (refs.includes("m2") && refs.includes("m3") ? ["deux carbonaras"] : []);

essai("ce soir : choix logique un vendredi de janvier", JANUARY, (_, refs) => [
  ...absurd(refs, ABSURD),
  ...twoCarbonaras(refs),
  ...(refs.length < 3 ? [`seulement ${refs.length} choix`] : []),
]);

essai("semaine : un vrai dîner par jour, les plats longs le week-end", WEEK, (picks, refs) => [
  ...absurd(refs, ABSURD),
  ...twoCarbonaras(refs),
  ...picks.filter((p) => p.ref === "m9" && p.slot !== "2027-01-16").map((p) => `bourguignon le ${p.slot}`),
  ...(picks.length < WEEK.days.length ? [`seulement ${picks.length} jours`] : []),
]);

essai("Communauté : dans ses goûts, et de vrais dîners pour la semaine", COMMUNITY, (picks) => {
  const you = picks.filter((p) => p.slot === "you").map((p) => p.ref);
  const week = picks.filter((p) => p.slot === "week").map((p) => p.ref);
  return [
    ...absurd([...you, ...week], ["c7", "c8"]),
    ...absurd(week, ["c3", "c9"]),
    ...(you.some((r) => ["c1", "c2"].includes(r)) ? [] : ["rien d'indien dans « Pour vous »"]),
    ...(week.length < 2 ? [`seulement ${week.length} plats pour la semaine`] : []),
  ];
});
