// Passe d'essai proche du réel de tous les imports (demandée par Loïc le 2026-12-22), lancée à chaque
// changement par la CI (.github/workflows/essais.yml). Pages : essais/pages.ts. L'IA est remplacée par
// un enregistreur : on vérifie la recette quand le programme la lit seul, sinon le texte exact donné
// à l'IA. La réponse de la vraie IA est vérifiée par imports-ia.test.ts.
import { assert, assertEquals } from "std/assert";
import { AppError } from "../_shared/errors.ts";
import { analyzeLocally } from "../../../web/shared/localParse.ts";
import cases from "../../selftest/cases/local-import.json" with { type: "json" };
import { fakeAdmin, pageHttp, recipeProblems, sourceProblems, textExpectation } from "./essais/check.ts";
import { type PageCase, PAGES } from "./essais/pages.ts";
import { handleParse } from "./index.ts";
import { sanitizeRecipe } from "./sanitize.ts";

for (const key of ["MAMMOUTH_API_KEY", "DEEPSEEK_API_KEY", "CLOUDFLARE_AI_TOKEN"]) Deno.env.delete(key);
Deno.env.set("GEMINI_API_KEY", "test");

const EMPTY = { title: null, ingredients: [], steps: [], recipes_found: [] };
const FILLED = { title: "Lue par l'IA", ingredients: [{ name: "sel" }], steps: [{ text: "Cuire." }], recipes_found: [] };

/** Import de [page] ; [sent] : contenus donnés à l'IA pour lire la recette (hors étiquettes). */
async function run(page: PageCase, options: { multi: boolean; only?: string }) {
  const sent: string[] = [];
  const calls: string[] = [];
  const geminiHttp = (_url: string, init: RequestInit) => {
    const prompt: string = JSON.parse(String(init.body)).contents[0].parts[0].text;
    const source = prompt.match(/\n<source>\n([\s\S]*)\n<\/source>/)?.[1];
    if (source !== undefined) sent.push(source);
    const answer = source === undefined ? { tags: ["plat"] } : page.refused ? EMPTY : FILLED;
    return Promise.resolve(Response.json({ candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(answer) }] } }] }));
  };
  const out = await handleParse(
    { kind: "URL", url: page.url, locale: page.locale ?? "fr", ...options },
    { admin: fakeAdmin(calls), userId: "essai", pageHttp: pageHttp(page), geminiHttp },
  );
  return { out, sent, calls };
}

const none = (problems: string[]) => assertEquals(problems, []);

for (const page of PAGES) {
  // Applications actuelles (multi) et anciennes versions encore installées.
  for (const multi of page.choices ? [true] : [true, false]) {
    Deno.test(`page ${page.id}${multi ? "" : " (ancienne application)"} : ${page.what}`, async () => {
      if (page.refused) {
        const error = await run(page, { multi }).then(() => null, (e) => e);
        assert(error instanceof AppError);
        assertEquals(error.code, page.refused);
        return;
      }
      const { out, sent, calls } = await run(page, { multi });
      if (page.reader !== "IA") {
        assertEquals(out.extraction, page.reader);
        assertEquals([sent, calls], [[], []], "lue sans IA ni quota");
        if (page.recipe) none(recipeProblems(page.recipe, out.recipe!));
        return;
      }
      assertEquals(sent.length, 1);
      none(sourceProblems((page.recipe ? [page.recipe] : page.choices!).flatMap((r) => r.ing), sent[0]));
    });
  }

  if (page.choices && page.reader !== "IA") {
    Deno.test(`page ${page.id} : menu, puis chaque recette cochée`, async () => {
      const { out } = await run(page, { multi: true });
      const choices = out.choices ?? [];
      assertEquals(choices.length, page.choices!.length);
      for (const [i, expected] of page.choices!.entries()) {
        assert(expected.title.test(choices[i].title), choices[i].title);
        assertEquals(choices[i].url, expected.url);
        if (expected.url) continue;
        const picked = await run(page, { multi: true, only: choices[i].title });
        none(recipeProblems(expected, picked.out.recipe!));
      }
    });
  }
}

Deno.test("une seule recette sur la page, des suggestions à côté : la recette, pas un menu", async () => {
  const page = PAGES.find((p) => p.id === "quantite-puis-nom")!;
  const html = `<div><a href="/r/soupe-au-pistou">Soupe au pistou de Provence</a></div>${page.html}`;
  const found = [{ title: "Tarte aux poireaux", start: null, link: null, images: [] }, { title: "Soupe", start: null, link: 1, images: [] }];
  const answers = [{ ...EMPTY, recipes_found: found }, FILLED];
  const calls: string[] = [];
  const out = await handleParse({ kind: "URL", url: page.url, multi: true }, {
    admin: fakeAdmin(calls),
    userId: "essai",
    pageHttp: pageHttp({ ...page, html }),
    geminiHttp: () =>
      Promise.resolve(Response.json({ candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(answers.shift()) }] } }] })),
  });
  assertEquals([out.recipe?.title, out.choices, answers.length], [FILLED.title, undefined, 0]);
  assertEquals(calls, ["consume_ai_quota"], "un seul quota");
});

Deno.test("unité sans quantité : gardée en note, l'application ne l'affiche pas seule", () => {
  const read = sanitizeRecipe({ ingredients: [{ name: "persil", unit: "brins", note: "frais" }, { name: "sel", quantity: 1, unit: "pincée" }] });
  assertEquals(read!.ingredients.map((i) => [i.unit, i.note]), [[null, "brins, frais"], ["pincée", null]]);
});

// --- Analyse sans IA (textes collés, OCR du téléphone) : portage web, mêmes règles que l'application ---
interface TextCase {
  id: string;
  notRecipe: boolean;
  text: string;
  // deno-lint-ignore no-explicit-any
  expect: any;
}
for (const c of cases as TextCase[]) {
  Deno.test(`texte ${c.id} : analyse sans IA`, () => {
    const local = analyzeLocally(c.text);
    if (c.notRecipe) return assert(!local?.complete, "un texte sans recette n'est jamais accepté");
    // Analyse incomplète : l'application demande alors à l'IA (essai dans imports-ia.test.ts).
    if (!local?.complete) return;
    none(recipeProblems(textExpectation(c.expect), local.recipe as never, true));
  });
}
