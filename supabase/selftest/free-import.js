// Test des imports gratuits, de bout en bout : analyse locale d'abord (résultats du test Kotlin
// LocalImportBenchTest), et pour les analyses incomplètes, l'IA comme dans l'application (texte
// envoyé à parse-recipe via ai-selftest). Note chaque recette avec les mêmes règles que le test de l'IA.
// Prérequis : node make-cases.js, puis ./gradlew :shared:testDebugUnitTest --tests "*LocalImportBenchTest*"
// node free-import.js [--no-ai]
const fs = require("fs");
const path = require("path");
const { score } = require("./run.js");

const URL = "https://gddlqvgzoyixfzxctmyq.supabase.co/functions/v1/ai-selftest";
const root = path.join(__dirname, "..", "..");
const cases = JSON.parse(fs.readFileSync(path.join(__dirname, "cases", "local-import.json"), "utf8"));
const local = JSON.parse(fs.readFileSync(path.join(root, "shared", "build", "local-import-bench.json"), "utf8"));
const noAi = process.argv.includes("--no-ai");

const toRe = (v) => (v && typeof v === "object" && "re" in v ? new RegExp(v.re, v.flags) : v);
const expectOf = (c) => ({
  ...c.expect,
  title: toRe(c.expect.title),
  titleNot: toRe(c.expect.titleNot),
  ing: (c.expect.ing ?? []).map(([q, u, n]) => [q, toRe(u), toRe(n)]),
});

/** Quantité écrite (« 1/2 », « ½ », « 0,5 », « 1 1/2 ») → nombre. */
function qty(text) {
  if (text == null) return null;
  const t = String(text).replace(",", ".").replace("½", "1/2").replace("¼", "1/4").replace("¾", "3/4").trim();
  const mixed = t.match(/^(\d+)\s+(\d+)\/(\d+)$/);
  if (mixed) return Number(mixed[1]) + Number(mixed[2]) / Number(mixed[3]);
  const frac = t.match(/^(\d+)\/(\d+)$/);
  if (frac) return Number(frac[1]) / Number(frac[2]);
  const n = Number(t.split(/[-–à ]/)[0]);
  return Number.isFinite(n) ? n : null;
}
const asRecipe = (r) => ({ ...r, ingredients: (r.ingredients ?? []).map((i) => ({ ...i, quantity: qty(i.quantity) })), tags: r.tags ?? [], diet_flags: [] });

async function ai(c) {
  const token = fs.readFileSync(path.join(__dirname, "..", ".selftest-token"), "utf8").trim();
  const res = await fetch(URL, { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ token, fn: "parse-recipe", payload: { kind: "TEXT", text: c.text, locale: c.locale } }) })
    .then((r) => r.json()).catch(() => ({ ok: false, code: "http" }));
  const cost = (res.usages ?? []).reduce((a, u) => a + Number(u.cost_usd), 0);
  return { res, cost };
}

(async () => {
  const rows = [];
  await Promise.all(cases.map(async (c) => {
    const l = local.find((x) => x.id === c.id);
    const expect = expectOf(c);
    if (l?.complete) {
      // Recette acceptée sans IA : c'est ce que l'utilisateur gratuit reçoit (avec « Améliorer avec l'IA »).
      const s = c.notRecipe ? { score: 0, notes: ["accepté alors que ce n'est pas une recette"] } : score({ ...c, expect }, { recipe: asRecipe(l) });
      rows.push({ id: c.id, source: c.source, path: "local", score: s.score, notes: s.notes, cost: 0, title: l.title });
      return;
    }
    if (noAi) {
      rows.push({ id: c.id, source: c.source, path: "IA (non lancée)", score: null, notes: [], cost: 0 });
      return;
    }
    const { res, cost } = await ai(c);
    const s = c.notRecipe
      ? { score: !res.ok && res.code === "NO_RECIPE_FOUND" ? 1 : 0, notes: res.ok ? ["l'IA a accepté un texte sans recette"] : [] }
      : score({ ...c, expect }, { recipe: res.ok ? res.result.recipe : null, error: res.code });
    rows.push({ id: c.id, source: c.source, path: "IA", score: s.score, notes: s.notes, cost, title: res.result?.recipe?.title ?? res.code });
  }));
  rows.sort((a, b) => cases.findIndex((c) => c.id === a.id) - cases.findIndex((c) => c.id === b.id));
  fs.writeFileSync(path.join(__dirname, `free-import-${Date.now()}.json`), JSON.stringify(rows, null, 1));

  for (const r of rows) {
    const sc = r.score == null ? "  -" : `${Math.round(r.score * 100)}%`.padStart(4);
    console.log(`${r.path.padEnd(6)} ${sc}  ${r.id.padEnd(36)} « ${String(r.title ?? "").slice(0, 40)} »  ${r.notes.slice(0, 4).join("; ")}`);
  }
  const loc = rows.filter((r) => r.path === "local");
  const viaAi = rows.filter((r) => r.path === "IA");
  const avg = (rs) => (rs.length ? Math.round(rs.reduce((a, r) => a + r.score, 0) / rs.length * 100) : 0);
  const cost = viaAi.reduce((a, r) => a + r.cost, 0) / rows.length;
  console.log(`\nAnalysées sur le téléphone : ${loc.length}/${rows.length}, justesse ${avg(loc)} %`);
  if (!noAi) console.log(`Passées à l'IA : ${viaAi.length}/${rows.length}, justesse ${avg(viaAi)} %`);
  console.log(`Justesse globale : ${avg(rows.filter((r) => r.score != null))} %   coût IA moyen par import gratuit : $${cost.toFixed(5)}`);
})();
