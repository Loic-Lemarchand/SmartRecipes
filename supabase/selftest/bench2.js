// Comparaison des modèles bon marché sur le vrai chemin de production (ai-selftest), texte seulement.
const fs = require("fs");
const path = require("path");
const { score } = require("./run.js");
const fixtures = require("./fixtures.js");
const URL = "https://gddlqvgzoyixfzxctmyq.supabase.co/functions/v1/ai-selftest";
const token = fs.readFileSync(path.join(__dirname, "..", ".selftest-token"), "utf8").trim();
const src = fs.readFileSync(path.join(__dirname, "selftest.js"), "utf8");
const BUTTER = eval(src.match(/const BUTTER_OCR = (`[\s\S]*?`);/)[1]);
const cases = [...fixtures, { id: "butterchicken-ocr", text: BUTTER, expect: { steps: [0, 0], servings: 4, ing: [
  [500, /^g$/, /poulet/], [650, /^g$/, /tomate/], [30, /^g$/, /beurre/], [80, /ml/i, /crème/], [2, null, /girofle/], [20, null, /cajou/] ] } }];
const models = (process.argv[2] || "gpt-4.1-nano,gemini-2.5-flash-lite,mistral-small-3.2-24b-instruct,gpt-6-luna").split(",");
const rounds = Number(process.argv[3] || 2);
// node bench2.js @cf/... 1 cloudflare  → modèles Cloudflare Workers AI (dernier secours).
const CF = process.argv[4] === "cloudflare";
const CONC = Number(process.argv[5] || 6);

(async () => {
  const rows = [];
  for (const model of models) {
    const jobs = [];
    for (let r = 0; r < rounds; r++) for (const fx of cases) jobs.push(fx);
    for (let i = 0; i < jobs.length; i += CONC) {
      rows.push(...await Promise.all(jobs.slice(i, i + CONC).map(async (fx) => {
        const res = await fetch(URL, { method: "POST", headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ token, fn: "parse-recipe", provider: CF ? "cloudflare" : "mammouth", ...(CF ? { cfModel: model, cfTimeoutMs: 90000 } : { model }), mammouthTimeoutMs: 30000,
            payload: { kind: "TEXT", text: fx.text, locale: fx.locale ?? "fr" } }) }).then((r) => r.json()).catch(() => ({ ok: false, code: "http" }));
        const served = (res.usages ?? []).map((u) => u.model).join("+");
        const viaMm = served === model || (fx.notRecipe && String(res.hint ?? "").startsWith(CF ? "cf-" : "mm-"));
        const recipe = res.ok ? res.result.recipe : null;
        const s = fx.notRecipe ? { score: !res.ok && res.code === "NO_RECIPE_FOUND" ? 1 : 0, notes: [] } : score(fx, { recipe, error: res.code });
        if (fx.id === "butterchicken-ocr" && recipe && recipe.steps.length > 0) s.notes.push(`${recipe.steps.length} étapes inventées`);
        const cost = (res.usages ?? []).reduce((a, u) => a + Number(u.cost_usd), 0);
        return { model, fx: fx.id, ms: res.ms, viaMm, served, diag: res.result?.diagnostics ?? res.hint, score: viaMm ? s.score : 0, notes: s.notes, cost };
      })));
    }
  }
  fs.writeFileSync(path.join(__dirname, `bench2-${Date.now()}.json`), JSON.stringify(rows, null, 1));
  for (const model of models) {
    const rs = rows.filter((r) => r.model === model);
    const ms = rs.map((r) => r.ms ?? 99999).sort((a, b) => a - b);
    const p = (q) => ms[Math.min(ms.length - 1, Math.floor(q * ms.length))];
    const ok = rs.filter((r) => r.viaMm);
    console.log(`${model.padEnd(32)} réussis ${ok.length}/${rs.length}  justesse ${(ok.reduce((a, r) => a + r.score, 0) / Math.max(1, ok.length) * 100).toFixed(0)}%` +
      `  coût $${(ok.reduce((a, r) => a + r.cost, 0) / Math.max(1, ok.length)).toFixed(5)}  médiane ${p(0.5)} ms  p90 ${p(0.9)} ms  max ${ms[ms.length - 1]} ms  >10s ${ms.filter((x) => x > 10000).length}`);
    for (const r of rs.filter((r) => !r.viaMm || r.score < 0.95 || r.ms > 10000)) {
      console.log(`   ${r.fx}: ${r.ms} ms ${(r.score * 100).toFixed(0)}% ${r.viaMm ? "" : "ÉCHEC " + String(r.diag).slice(0, 90)} ${r.notes.slice(0, 4).join("; ")}`);
    }
  }
})();
