// Mêmes essais d'import qu'imports.test.ts, avec la vraie IA (CI : .github/workflows/essais-ia.yml).
// Ailleurs, ou tant que le relais n'est pas déployé, les essais sont ignorés et le disent. L'IA n'est
// pas parfaitement constante : un cas n'échoue que s'il est faux deux fois de suite.
import { AppError } from "../_shared/errors.ts";
import cases from "../../selftest/cases/local-import.json" with { type: "json" };
import { fakeAdmin, pageHttp, recipeProblems, textExpectation } from "./essais/check.ts";
import { PAGES, type RecipeCheck } from "./essais/pages.ts";
import { PHOTOS } from "./essais/photos.ts";
import { unavailable, useRelay } from "./essais/relais.ts";
import { handleParse, type ParseOk } from "./index.ts";

const RELAY = Deno.env.get("ESSAIS_RELAIS");
const reason = await unavailable(RELAY);
if (reason === null) useRelay(RELAY!);
// « ::warning:: » : visible sur la page de la CI, sinon une passe ignorée ressemble à une passe réussie.
else console.log(`::warning::Essais avec la vraie IA ignorés : ${reason}.`);

interface AiCase {
  id: string;
  input: Record<string, unknown>;
  pageHttp?: ReturnType<typeof pageHttp>;
  recipe?: RecipeCheck;
  choices?: readonly RecipeCheck[];
  refused?: boolean;
}

const ALL: AiCase[] = [
  ...PAGES.filter((p) => p.reader === "IA").map((p) => ({
    id: `page ${p.id}`,
    input: { kind: "URL", url: p.url, locale: p.locale ?? "fr" },
    pageHttp: pageHttp(p),
    recipe: p.recipe,
    choices: p.choices,
    refused: !!p.refused,
  })),
  // deno-lint-ignore no-explicit-any
  ...(cases as any[]).map((c) => ({
    id: `texte ${c.id}`,
    input: { kind: "TEXT", text: c.text, locale: c.locale },
    recipe: c.notRecipe ? undefined : textExpectation(c.expect),
    refused: c.notRecipe,
  })),
  ...PHOTOS.map((p) => ({
    id: `photo ${p.id}`,
    input: {
      kind: "OCR",
      locale: "fr",
      images: p.files.map((f) => ({ mime: "image/jpeg", data_base64: base64(new URL(`./essais/images/${f}`, import.meta.url)) })),
    },
    recipe: p.recipe,
  })),
];

function base64(file: URL): string {
  let binary = "";
  for (const byte of Deno.readFileSync(file)) binary += String.fromCharCode(byte);
  return btoa(binary);
}

async function parse(c: AiCase, only?: string): Promise<ParseOk> {
  const out = await handleParse({ ...c.input, multi: true, only }, { admin: fakeAdmin(), userId: "essai", pageHttp: c.pageHttp });
  console.log(`  ${out.diagnostics ?? "sans trace"}`);
  return out;
}

/** Écarts d'un import complet, menu compris ; vide si tout est juste. */
async function problems(c: AiCase): Promise<string[]> {
  let out: ParseOk;
  try {
    out = await parse(c);
  } catch (e) {
    if (!(e instanceof AppError)) throw e;
    return c.refused && e.code === "NO_RECIPE_FOUND" ? [] : [`erreur ${e.code} ${e.extras.hint ?? ""}`];
  }
  if (c.refused) {
    const got = out.recipe ? { titre: out.recipe.title, ing: out.recipe.ingredients, etapes: out.recipe.steps } : { menu: out.choices };
    return [`recette trouvée dans une source qui n'en contient pas : ${JSON.stringify(got).slice(0, 600)}`];
  }
  if (!c.choices) {
    return out.recipe ? recipeProblems(c.recipe!, out.recipe, true) : [`menu de ${out.choices?.length} recettes au lieu d'une recette`];
  }
  const titles = (out.choices ?? []).map((x) => x.title);
  if (titles.length !== c.choices.length) return [`menu : ${titles.join(" | ") || "aucun"}`];
  const found: string[] = [];
  for (const expected of c.choices) {
    const title = titles.find((t) => expected.title.test(t));
    const picked = title === undefined ? null : (await parse(c, title)).recipe;
    found.push(...(picked ? recipeProblems(expected, picked, true) : [`recette absente du menu : ${expected.title.source}`]));
  }
  return found;
}

for (const c of ALL) {
  Deno.test({
    name: `vraie IA, ${c.id}`,
    ignore: reason !== null,
    fn: async () => {
      const first = await problems(c);
      if (first.length === 0) return;
      console.log(`  premier essai : ${first.join(" ; ")}`);
      const second = await problems(c);
      if (second.length > 0) throw new Error(second.join("\n"));
    },
  });
}
