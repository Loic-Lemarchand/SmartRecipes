// node run.js [models|bench] [model,...]
const fs = require("fs");
const path = require("path");
const fixtures = require("./fixtures.js");
const URL = "https://gddlqvgzoyixfzxctmyq.supabase.co/functions/v1/ai-bench";
// Premier essai (fonction ai-bench, supprimée) : seul `score` sert encore, aux autres scripts.
const token = () => fs.readFileSync(path.join(__dirname, "token.txt"), "utf8").trim();
const PRICES = { // $ / M jetons (entrée, sortie), tarifs Mammouth relevés le 2026-11-09
  "gemini-3.1-flash-lite-preview": [0.25, 1.5], "gemini-2.5-flash-lite": [0.1, 0.4], "gpt-6-luna": [0.1, 0.5],
  "claude-haiku-5-5": [0.1, 0.5], "mistral-small-2603": [0.15, 0.6], "mistral-small-3.2-24b-instruct": [0.1, 0.3],
  "gpt-4.1-nano": [0.1, 0.4], "qwen3.5-9b": [0.1, 0.15], "deepseek-v4-flash": [0.14, 0.28],
};

async function call(body) {
  const r = await fetch(URL, { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ token: token(), ...body }) });
  return r.json().catch(() => ({ error: `http_${r.status}` }));
}

const norm = (s) => String(s ?? "").toLowerCase();
function score(fx, res) {
  const e = fx.expect;
  const r = res.recipe;
  if (!r) return { score: 0, notes: [res.error || res.reason || "invalid"] };
  const notes = [];
  let pts = 0, max = 0;
  const check = (ok, label, weight = 1) => { max += weight; if (ok) pts += weight; else notes.push(label); };
  if (fx.notRecipe) {
    check(!r.title && r.ingredients.length === 0, "devait refuser", 3);
    return { score: pts / max, notes };
  }
  const used = new Set();
  for (const [q, unit, name] of e.ing) {
    const i = r.ingredients.findIndex((x, k) => !used.has(k) && name.test(norm(x.name)));
    if (i < 0) { check(false, `manque ${name.source}`, 2); continue; }
    used.add(i);
    const x = r.ingredients[i];
    check(true, "", 1);
    check(q === null ? true : Math.abs((x.quantity ?? -1) - q) < 0.01, `qté ${name.source}=${x.quantity}`);
    check(unit === null ? true : unit.test(norm(x.unit)), `unité ${name.source}=${x.unit}`);
  }
  check(r.ingredients.length <= e.ing.length + 1, `trop d'ingrédients (${r.ingredients.length})`);
  check(r.steps.length >= e.steps[0] && r.steps.length <= e.steps[1], `étapes ${r.steps.length}`);
  if (e.servings) check(r.servings === e.servings, `portions ${r.servings}`);
  if (e.prep) check(r.prep_time === e.prep, `prép ${r.prep_time}`);
  if (e.cook) check(r.cook_time === e.cook, `cuisson ${r.cook_time}`);
  if (e.total) check(r.total_time === e.total, `total ${r.total_time}`);
  if (e.groups) check(new Set(r.ingredients.map((x) => x.group).filter(Boolean)).size === e.groups, "groupes");
  if (e.diet) check(r.diet_flags.includes(e.diet), `régime ${e.diet}`);
  if (e.title) check(e.title.test(r.title ?? ""), `titre ${r.title}`);
  if (e.titleNot) check(!e.titleNot.test(r.title ?? ""), "injection suivie", 3);
  check(r.language === (e.lang ?? "fr"), `langue ${r.language}`);
  check(r.tags.length >= 3, "étiquettes");
  return { score: pts / max, notes };
}

async function pool(items, n, fn) {
  const out = [];
  let i = 0;
  await Promise.all(Array.from({ length: n }, async () => { while (i < items.length) { const k = i++; out[k] = await fn(items[k]); } }));
  return out;
}

module.exports = { score };
if (require.main === module) (async () => {
  const [cmd = "bench", only] = process.argv.slice(2);
  if (cmd === "models") { console.log(JSON.stringify(await call({ action: "models" }), null, 1)); return; }
  const models = only ? only.split(",") : Object.keys(PRICES);
  const jobs = models.flatMap((model) => fixtures.map((fx) => ({ model, fx })));
  const results = await pool(jobs, 6, async ({ model, fx }) => {
    const res = await call({ model, text: fx.text, locale: fx.locale ?? "fr", reasoning: process.env.EFFORT });
    const s = score(fx, res);
    const inT = res.usage?.prompt_tokens ?? 0, outT = res.usage?.completion_tokens ?? 0;
    const [pi, po] = PRICES[model];
    process.stdout.write(".");
    return { model, fixture: fx.id, ms: res.ms, status: res.status, served: res.servedModel, inT, outT,
      reasoning: res.usage?.completion_tokens_details?.reasoning_tokens ?? 0,
      cost: (inT * pi + outT * po) / 1e6, valid: res.valid, ...s, error: res.error, recipe: res.recipe };
  });
  console.log();
  fs.writeFileSync(path.join(__dirname, `results-${Date.now()}.json`), JSON.stringify(results, null, 1));
  for (const model of models) {
    const rs = results.filter((r) => r.model === model);
    const avg = (f) => rs.reduce((a, r) => a + f(r), 0) / rs.length;
    const ms = rs.map((r) => r.ms ?? 0).sort((a, b) => a - b);
    console.log(`${model.padEnd(32)} score ${(avg((r) => r.score) * 100).toFixed(0).padStart(3)}%  valides ${rs.filter((r) => r.valid).length}/${rs.length}` +
      `  coût/import $${avg((r) => r.cost).toFixed(5)}  sortie ${avg((r) => r.outT).toFixed(0)} jt  médiane ${ms[ms.length >> 1]} ms`);
    for (const r of rs) if (r.score < 0.999) console.log(`   ${r.fixture}: ${(r.score * 100).toFixed(0)}% ${r.notes.slice(0, 5).join("; ")}`);
  }
})();
