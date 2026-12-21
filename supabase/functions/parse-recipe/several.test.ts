// Plusieurs recettes dans une source : liste proposée, puis une recette choisie à la fois.
import { assert, assertEquals, assertRejects } from "std/assert";
import { AppError } from "../_shared/errors.ts";
import { handleParse } from "./index.ts";
import { chunks, focus, listedLinks, MAX_CONTENT, readableWithLinks, readFound, segments, severalFound } from "./several.ts";
import { jsonLdNodes } from "./jsonld.ts";

for (const key of ["MAMMOUTH_API_KEY", "DEEPSEEK_API_KEY", "CLOUDFLARE_AI_TOKEN"]) Deno.env.delete(key);
Deno.env.set("GEMINI_API_KEY", "test");

function fakeAdmin() {
  const calls: string[] = [];
  return {
    calls,
    from: () => ({ insert: () => Promise.resolve({ error: null }) }),
    rpc: (name: string) => {
      calls.push(name);
      return Promise.resolve({ data: name === "consume_ai_quota" ? [{ allowed: true, used: 1 }] : null, error: null });
    },
    // deno-lint-ignore no-explicit-any
  } as any;
}

const EMPTY = {
  title: null, description: null, servings: null, prep_time: null, cook_time: null, total_time: null, difficulty: null,
  ingredients: [], steps: [], tags: [], cuisine: null, diet_flags: [], image_url: null, source_url: null,
  source_name: null, language: "fr", confidence: 0,
};
const TARTE = {
  ...EMPTY, title: "Tarte aux pommes", confidence: 0.9,
  ingredients: [{ quantity: 3, unit: null, name: "pommes", note: null, group: null }],
  steps: [{ order: 1, text: "Cuire" }],
};
const found = (title: string, more: Record<string, unknown> = {}) => ({ title, start: null, link: null, images: [], ...more });

/** Faux Gemini : [answer] reçoit la consigne et renvoie l'objet JSON. */
function gemini(answer: (prompt: string) => unknown) {
  const prompts: string[] = [];
  const http = (_url: string, init: RequestInit) => {
    const parts = JSON.parse(String(init.body)).contents[0].parts;
    const prompt = parts[parts.length - 1].text as string;
    prompts.push(prompt);
    const text = JSON.stringify(answer(prompt));
    return Promise.resolve(new Response(JSON.stringify({ candidates: [{ finishReason: "STOP", content: { parts: [{ text }] } }] })));
  };
  return { http, prompts };
}
const page = (html: string) => () =>
  Promise.resolve(new Response(html, { headers: { "Content-Type": "text/html" } }));

const TEXT = `Mon carnet

Tarte aux pommes
Pour 6 personnes
3 pommes, 100 g de sucre, 1 pâte brisée
Étaler la pâte, couper les pommes, cuire 30 minutes.

Crème brûlée
Pour 4 personnes
5 jaunes d'œufs, 50 cl de crème, 100 g de sucre
Mélanger, cuire 1 h à 100 °C, caraméliser.`;

Deno.test("texte à deux recettes : passages exacts, dans l'ordre", async () => {
  const admin = fakeAdmin();
  const { http } = gemini(() => ({
    ...EMPTY,
    recipes_found: [
      found("Tarte aux pommes", { start: "Tarte aux pommes Pour 6 personnes 3 pommes" }),
      found("Crème brûlée", { start: "Creme brulee - Pour 4 personnes" }),
    ],
  }));
  const out = await handleParse({ kind: "TEXT", text: `  ${TEXT}`, multi: true }, { admin, userId: "u", geminiHttp: http });
  assertEquals(out.recipe, null);
  const cut = out.choices!.map((c) => `  ${TEXT}`.slice(c.start, c.end));
  assert(cut[0].startsWith("Tarte aux pommes") && cut[0].trimEnd().endsWith("30 minutes."), cut[0]);
  assert(cut[1].startsWith("Crème brûlée") && cut[1].endsWith("caraméliser."), cut[1]);
  assertEquals(admin.calls, ["consume_ai_quota"], "un quota pour la lecture, pas de remboursement");
});

Deno.test("une seule recette, ou ancienne application : réponse inchangée", async () => {
  const one = gemini(() => ({ ...TARTE, recipes_found: [found("Tarte aux pommes")] }));
  const multi = await handleParse({ kind: "TEXT", text: TEXT, multi: true }, { admin: fakeAdmin(), userId: "u", geminiHttp: one.http });
  assertEquals([multi.recipe?.title, multi.choices], ["Tarte aux pommes", undefined]);

  const old = gemini(() => TARTE);
  const single = await handleParse({ kind: "TEXT", text: TEXT }, { admin: fakeAdmin(), userId: "u", geminiHttp: old.http });
  assertEquals(single.recipe?.title, "Tarte aux pommes");
  assert(!old.prompts[0].includes("recipes_found"));
});

Deno.test("recette choisie : seul son titre est demandé, jamais un nouveau menu", async () => {
  const { http, prompts } = gemini(() => ({ ...TARTE, recipes_found: [found("A"), found("B")] }));
  const out = await handleParse(
    { kind: "TEXT", text: TEXT, multi: true, only: "Tarte aux pommes" },
    { admin: fakeAdmin(), userId: "u", geminiHttp: http },
  );
  assertEquals(out.recipe?.title, "Tarte aux pommes");
  assert(prompts[0].includes("UNIQUEMENT celle intitulée « Tarte aux pommes »"));
});

Deno.test("aucune recette : NO_RECIPE_FOUND et remboursement", async () => {
  const admin = fakeAdmin();
  const { http } = gemini(() => ({ ...EMPTY, recipes_found: [] }));
  await assertRejects(() => handleParse({ kind: "TEXT", text: TEXT, multi: true }, { admin, userId: "u", geminiHttp: http }), AppError);
  assertEquals(admin.calls, ["consume_ai_quota", "refund_ai_quota"]);
});

Deno.test("long texte : parcouru par morceaux, un seul quota, rien n'est coupé", async () => {
  const filler = "Un paragraphe de souvenirs de famille.\n\n".repeat(2000);
  const text = `${filler}${TEXT.replace("Mon carnet", "")}\n\n${filler}`;
  assert(text.length > 2 * MAX_CONTENT);
  const admin = fakeAdmin();
  const { http, prompts } = gemini((p) => ({
    recipes_found: [
      ...(p.includes("Tarte aux pommes") ? [found("Tarte aux pommes", { start: "Tarte aux pommes Pour 6 personnes" })] : []),
      ...(p.includes("Crème brûlée") ? [found("Crème brûlée", { start: "Crème brûlée Pour 4 personnes" })] : []),
    ],
  }));
  const out = await handleParse({ kind: "TEXT", text, multi: true }, { admin, userId: "u", geminiHttp: http });
  assertEquals(prompts.length, chunks(text).length);
  assertEquals(out.choices!.map((c) => text.slice(c.start, c.end).slice(0, 5)), ["Tarte", "Crème"]);
  assertEquals(admin.calls, ["consume_ai_quota"]);
});

Deno.test("long texte à une seule recette : extraite directement", async () => {
  const text = "Bla bla de blog.\n\n".repeat(4000) + TEXT.slice(0, TEXT.indexOf("Crème"));
  const { http, prompts } = gemini((p) =>
    p.startsWith("Tu repères")
      ? { recipes_found: p.includes("3 pommes") ? [found("Tarte aux pommes", { start: "Tarte aux pommes Pour 6" })] : [] }
      : TARTE
  );
  const out = await handleParse({ kind: "TEXT", text, multi: true }, { admin: fakeAdmin(), userId: "u", geminiHttp: http });
  assertEquals(out.recipe?.title, "Tarte aux pommes");
  assert(prompts.at(-1)!.length < 10_000, "seul le passage est relu");
});

const ld = (name: string) => ({ "@type": "Recipe", name, image: `https://x.fr/${name}.jpg`, recipeIngredient: ["1 œuf"], recipeInstructions: "Cuire" });
const ldPage = (data: unknown) => `<html><head><meta property="og:image" content="https://x.fr/page.jpg">
  <script type="application/ld+json">${JSON.stringify(data)}</script></head><body></body></html>`;

Deno.test("page à plusieurs fiches schema.org : menu sans quota, puis la bonne fiche", async () => {
  const pageHttp = page(ldPage({ "@graph": [ld("Tarte"), ld("Flan"), ld("tarte")] }));
  const { http } = gemini(() => ({ tags: ["dessert"] }));
  const admin = fakeAdmin();
  const deps = { admin, userId: "u", pageHttp, geminiHttp: http };
  const list = await handleParse({ kind: "URL", url: "https://x.fr/a", multi: true }, deps);
  assertEquals(list.choices, [{ title: "Tarte" }, { title: "Flan" }]);
  const flan = await handleParse({ kind: "URL", url: "https://x.fr/a", multi: true, only: "FLAN" }, deps);
  assertEquals([flan.recipe?.title, flan.recipe?.image_url], ["Flan", "https://x.fr/Flan.jpg"]);
  const old = await handleParse({ kind: "URL", url: "https://x.fr/a" }, deps);
  assertEquals(old.recipe?.title, "Tarte");
  assertEquals(admin.calls.length, 0);
});

Deno.test("page de liste (ItemList) : une recette par lien ; liens sans rapport ignorés", () => {
  const list = (urls: string[]) =>
    jsonLdNodes(ldPage({ "@type": "ItemList", itemListElement: urls.map((url) => ({ "@type": "ListItem", url })) }));
  assertEquals(listedLinks(list(["/recettes/recette_tarte-aux-pommes_12345.aspx", "/recettes/flan"]), "https://x.fr/top"), [
    { title: "Tarte aux pommes", url: "https://x.fr/recettes/recette_tarte-aux-pommes_12345.aspx" },
    { title: "Flan", url: "https://x.fr/recettes/flan" },
  ]);
  assertEquals(listedLinks(list(["/chaussures/1-bottes", "/chaussures/2-bottines"]), "https://x.fr/boutique"), []);
});

Deno.test("article qui renvoie vers des recettes : liens repérés par l'IA", async () => {
  const html = `<html><body><nav><a href="/menu">Toutes nos rubriques</a></nav><h1>Nos soupes</h1>
    <a href="/soupe-poireau?a=1&amp;b=2">Soupe de poireaux</a> <a href="/veloute">Velouté de potiron</a>
    <a href="javascript:void(0)">Un lien sans page</a></body></html>`;
  const { links, text } = readableWithLinks(html, "https://x.fr/soupes");
  assertEquals(links, ["https://x.fr/soupe-poireau?a=1&b=2", "https://x.fr/veloute"]);
  assert(text.includes("Velouté de potiron [L2]") && !text.includes("rubriques"));
  const { http } = gemini(() => ({ ...EMPTY, recipes_found: [found("Soupe", { link: 1 }), found("Velouté", { link: 2 }), found("X", { link: 9 })] }));
  const out = await handleParse(
    { kind: "URL", url: "https://x.fr/soupes", multi: true },
    { admin: fakeAdmin(), userId: "u", pageHttp: page(html), geminiHttp: http },
  );
  assertEquals(out.choices, [{ title: "Soupe", url: links[0] }, { title: "Velouté", url: links[1] }]);
});

Deno.test("une recette et des suggestions : pas de menu", () => {
  const list = readFound({ recipes_found: [found("Tarte"), found("À lire aussi", { link: 1 }), found("Autre", { link: 2 })] });
  assertEquals(severalFound(list, ["u1", "u2"], true), null);
});

Deno.test("photos : numéros des images de chaque recette", async () => {
  const image = { mime: "image/jpeg", data_base64: "AAAAAAAAAAAAAAAAAAAA" };
  const { http } = gemini(() => ({ ...EMPTY, recipes_found: [found("Tarte", { images: [2, 1, 7] }), found("Flan", { images: [2] })] }));
  const out = await handleParse(
    { kind: "OCR", images: [image, image], multi: true },
    { admin: fakeAdmin(), userId: "u", geminiHttp: http },
  );
  assertEquals(out.choices, [{ title: "Tarte", images: [0, 1] }, { title: "Flan", images: [1] }]);
});

Deno.test("sommaire en tête d'un livre : le passage est celui de la recette, pas la ligne du sommaire", () => {
  const book = `Sommaire\nTarte aux pommes\nCrème brûlée\n\n${TEXT}`;
  const out = segments(book, readFound([found("Tarte aux pommes", { start: "Tarte aux pommes Pour 6 personnes" }), found("Crème brûlée"), found("Fantôme")]));
  assertEquals(book.slice(out[0].start, out[0].end).split("\n")[1], "Pour 6 personnes");
  assertEquals(book.slice(out[1].start, out[1].end).split("\n")[1], "Pour 4 personnes");
  assertEquals(out[2], { title: "Fantôme" });
  const long = `Sommaire Flan maison ${"x ".repeat(MAX_CONTENT)} Flan maison Ingrédients : 4 œufs`;
  assert(focus(long, "Flan maison").endsWith("4 œufs"));
});
