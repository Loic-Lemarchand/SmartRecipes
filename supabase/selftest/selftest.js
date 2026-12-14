// Test automatique de toutes les fonctions d'IA, via la fonction ai-selftest (base simulée).
// node selftest.js [filtre] [provider]   → résultats dans selftest-<date>.json + résumé à l'écran.
const fs = require("fs");
const path = require("path");
const URL = "https://gddlqvgzoyixfzxctmyq.supabase.co/functions/v1/ai-selftest";
const token = fs.readFileSync(path.join(__dirname, "..", ".selftest-token"), "utf8").trim();
const img = (n) => fs.readFileSync(path.join(__dirname, "images", n)).toString("base64");
const ocr = (...names) => ({ kind: "OCR", images: names.map((n) => ({ mime: "image/jpeg", data_base64: img(n) })), locale: "fr" });

const QUICHE = { title: "Quiche lorraine", servings: 4,
  ingredients: ["1 pâte brisée", "200 g de lardons fumés", "3 œufs", "20 cl de crème fraîche", "20 cl de lait", "100 g de gruyère râpé", "sel, poivre, muscade"],
  steps: ["Préchauffer le four à 180 °C.", "Foncer un moule avec la pâte.", "Faire revenir les lardons 5 minutes.", "Battre les œufs avec la crème et le lait.", "Verser sur les lardons, parsemer de gruyère.", "Enfourner 35 minutes."] };

// Texte tel que l'OCR du téléphone le lirait sur les captures du butter chicken (interface comprise).
const BUTTER_OCR = `7:59 5G 48
0:07 / 3:55 Introduction
Ocena Milly
Today we will see how to make "butter chicken",
.com).
INGRÉDIENTS (4 personnes) :
Poulet :
- 500g d'escalope de poulet, coupée en cubes de 3x3cm
- 1 càs de jus de citron
- 1 càs de yaourt à la grecque
- 1 càc de gingembre/ail râpé (facultatif)
- 1/2 càc de paprika
- 1/2 càc de garam masala
- 1/2 càc de curcuma (j'ai oublié dans la vidéo)
- 1/4 càc de sel
- 1 càs d'huile neutre (pour la cuisson)
Purée de tomate :
- 650g de tomate, coupée grossièrement
- 1 oignon, coupé finement
- 4 gousses d'ail, coupées finement
- 15g de gingembre, pelé et coupé finement
- 20 noix de cajou, trempés dans l'eau chaude pendant 1h
- 1 càc de sel
- 1 càc de garam masala
- 1/2 càc de piment (Kashmiri si possible)
- 1/4 càc de graine de coriandre
- 1/4 càc de cumin
- 1 càs d'huile neutre (pour cuire)
- 100g d'eau (pour mixer)
7:59 5G 48
Sauce :
- 30g de beurre
- 1 petit morceau de cannelle
- 2 clous de girofle
- 2 cardamomes vertes
- 1 càc de paprika (pour la couleur)
- 100g d'eau (ou 150g, selon la texture souhaitée)
Garniture :
- 10g de coriandre fraîche, coupée finement
- 1 càc de feuilles de fenugrec séchées, écrasées (facultatif)
- 80mL de crème fraîche
PRODUITS SUR AMAZON :`;

const CASES = [
  // --- Import de photos (l'IA lit les images) ---
  { id: "photo-quiche", fn: "parse-recipe", payload: ocr("quiche.jpg"), expect: "recette 7 ingrédients, 6 étapes, 4 pers., 15+35 min" },
  { id: "photo-butterchicken-2-captures", fn: "parse-recipe", payload: ocr("butterchicken-1.jpg", "butterchicken-2.jpg"), expect: "≈32 ingrédients en 4 groupes, sans doublon, 0 étape (dans la vidéo), PAS « pas de recette »" },
  { id: "photo-tiramisu-2-captures", fn: "parse-recipe", payload: ocr("tiramisu-1.jpg", "tiramisu-2.jpg"), expect: "7 ingrédients, 6 étapes sans doublon de l'étape 2, 6 parts, sans commentaires" },
  { id: "photo-manuscrit", fn: "parse-recipe", payload: ocr("manuscrit.jpg"), expect: "crumble, 5 ingrédients, 3 étapes, 6 pers." },
  { id: "photo-anglais", fn: "parse-recipe", payload: { ...ocr("anglais.jpg"), locale: "en" }, expect: "pancakes, langue en, 6 ingrédients, 3 étapes" },
  { id: "photo-pas-recette", fn: "parse-recipe", payload: ocr("pas-recette.jpg"), expect: "refus : NO_RECIPE_FOUND" },
  // --- Import de texte (texte lu par l'OCR du téléphone, ou collé) ---
  { id: "texte-ocr-butterchicken", fn: "parse-recipe", payload: { kind: "TEXT", text: BUTTER_OCR, locale: "fr" }, expect: "comme la photo : ingrédients seuls, pas un refus" },
  { id: "texte-pas-recette", fn: "parse-recipe", payload: { kind: "TEXT", text: "Mes meilleurs flans de Paris (thread)\n1/ La Panifacture 11e (j'y vais TOUS LES JOURS), le flan est une folie\n2/ Boulangerie Utopie 11e : flan vanille noire, 10/10\n3/ Maison Thévenin 6e, plus cher mais incroyable", locale: "fr" }, expect: "refus : NO_RECIPE_FOUND" },
  // --- Import par lien ---
  { id: "lien-marmiton", fn: "parse-recipe", payload: { kind: "URL", url: "https://www.marmiton.org/recettes/recette_quiche-lorraine_30283.aspx", locale: "fr" }, expect: "JSON_LD, ingrédients + étapes, étiquettes" },
  // --- IA avancée ---
  { id: "assistant-question", fn: "recipe-ai", payload: { action: "ask", recipe: QUICHE, question: "Je peux remplacer la crème par quoi ?", step_index: 3, locale: "fr" }, expect: "réponse courte, utile, en français" },
  { id: "etiquettes", fn: "recipe-ai", payload: { action: "enrich", recipe: QUICHE, locale: "fr" }, expect: "plat, porc, française, four ; pas végétarien" },
  { id: "nutrition", fn: "recipe-ai", payload: { action: "nutrition", recipe: QUICHE, locale: "fr" }, expect: "≈ 600–800 kcal par personne" },
  { id: "mots-cles-photo", fn: "recipe-ai", payload: { action: "keywords", recipe: QUICHE, locale: "fr" }, expect: "requêtes anglaises « quiche lorraine »" },
  { id: "recette-inventee", fn: "recipe-ai", payload: { action: "generate", ingredients: ["œufs", "courgettes", "feta", "oignon", "pâtes", "tomates cerises"], servings: 2, locale: "fr" }, expect: "recette réaliste pour 2, ingrédients de la liste" },
  { id: "illustration", fn: "recipe-ai", payload: { action: "illustrate", recipe: QUICHE, locale: "fr" }, expect: "image (ou SVG de repli)" },
  { id: "frigo-vide-pas-aliment", fn: "recipe-ai", payload: { action: "pantry", images: [img("pas-recette.jpg")], locale: "fr" }, expect: "liste vide (capture sans aliment)" },
  // --- Courses et communauté ---
  { id: "rangement-courses", fn: "tidy-shopping-list", payload: { locale: "fr", items: [
    { id: "1", name: "lardons" }, { id: "2", name: "Lardons fumés", quantity: 200, unit: "g" }, { id: "3", name: "tomates cerises" },
    { id: "4", name: "lait", quantity: 1, unit: "l" }, { id: "5", name: "PQ" }, { id: "6", name: "beurre doux" }, { id: "7", name: "pommes" } ] }, expect: "rayons cohérents, lardons fusionnés" },
  { id: "relecture-communaute", fn: "review", payload: { content: { format: 1, title: "Quiche lorraine", description: null, servings: 4, prep_time: 15, cook_time: 35, total_time: 50,
    difficulty: "EASY", cuisine: "française", tags: [], diet_flags: [], language: "fr", origin: "IMPORTED", source_url: null, source_name: null, thumb_path: null, source_updated_at: "2026-11-09T00:00:00Z",
    ingredients: QUICHE.ingredients.map((name) => ({ group_name: null, quantity: null, quantity_max: null, unit: null, name, note: null })),
    steps: QUICHE.steps.map((text) => ({ text, timer_seconds: null })) },
    candidates: [{ id: "f1", title: "Quiche lorraine", similarity: 0.9, variant_count: 3 }, { id: "f2", title: "Quiche aux poireaux", similarity: 0.5, variant_count: 1 }] }, expect: "bon score, rattachée au plat n°1" },
];

// Mon frigo : photos ajoutées dans images/frigo-*.jpg (si présentes).
for (const f of fs.readdirSync(path.join(__dirname, "images")).filter((n) => n.startsWith("frigo-"))) {
  CASES.push({ id: `frigo-${f}`, fn: "recipe-ai", payload: { action: "pantry", images: [img(f)], locale: "fr" }, expect: "aliments visibles, noms génériques" });
}

async function run(c, provider) {
  const r = await fetch(URL, { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ token, fn: c.fn, payload: c.payload, provider, mammouthTimeoutMs: Number(process.env.MM_TIMEOUT) || undefined, cfTimeoutMs: provider === "cloudflare" ? 38000 : undefined }) });
  const out = await r.json().catch(() => ({ ok: false, code: `http_${r.status}` }));
  return { ...c, payload: undefined, provider: provider ?? "défaut", ...out };
}

function brief(res) {
  const r = res.result;
  if (!res.ok) return `ÉCHEC ${res.code} ${res.hint ?? ""}`;
  if (r.recipe) {
    const x = r.recipe;
    return `${r.extraction ?? ""} « ${x.title} » ${x.ingredients.length} ingr. / ${x.steps.length} ét. / ${x.servings ?? "?"} pers. / ${x.prep_time ?? "?"}+${x.cook_time ?? "?"} min / ${x.language} / [${x.tags.join(", ")}]`;
  }
  if (r.image) return `image ${r.image.mime} ${Math.round(r.image.data_base64.length * 0.75 / 1024)} Ko`;
  if (r.svg) return `SVG ${r.svg.length} car.`;
  if (r.answer) return `« ${r.answer.slice(0, 160)} »`;
  if (r.items) return `${r.items.length} aliments : ${r.items.map((i) => i.name + (i.sure ? "" : "?")).join(", ")}`;
  if (r.queries) return r.queries.join(" | ");
  if (r.nutrition) return JSON.stringify(r.nutrition).slice(0, 200);
  if (r.enrichment) return JSON.stringify(r.enrichment).slice(0, 200);
  if (r.groups) return r.groups.map((g) => `${g.aisle}: ${(g.items ?? []).map((i) => i.name).join(", ")}`).join(" ; ").slice(0, 300);
  if (r.value) return JSON.stringify(r.value).slice(0, 220);
  return JSON.stringify(r).slice(0, 200);
}

(async () => {
  const [filter, provider] = process.argv.slice(2);
  const cases = CASES.filter((c) => !filter || filter === "all" || c.id.includes(filter));
  const results = [];
  for (let i = 0; i < cases.length; i += 4) {
    results.push(...await Promise.all(cases.slice(i, i + 4).map((c) => run(c, provider))));
  }
  const file = path.join(__dirname, `selftest-${Date.now()}.json`);
  fs.writeFileSync(file, JSON.stringify(results, null, 1));
  let total = 0;
  for (const r of results) {
    const cost = (r.usages ?? []).reduce((a, u) => a + Number(u.cost_usd ?? 0), 0);
    total += cost;
    const who = (r.usages ?? []).map((u) => u.model).join("+") || "-";
    console.log(`\n■ ${r.id}  (${r.ms} ms, $${cost.toFixed(5)}, ${who})\n  attendu : ${r.expect}\n  obtenu  : ${brief(r)}`);
  }
  console.log(`\nTotal $${total.toFixed(4)} → ${file}`);
})();
