// Essai de charge : N imports texte en même temps sur le chemin réel (ai-selftest), fournisseur par défaut.
// node load.js [n=20]  → qui a répondu (Mammouth, Google, Cloudflare), en combien de temps.
const fs = require("fs");
const path = require("path");
const fixtures = require("./fixtures.js");
const ENDPOINT = "https://gddlqvgzoyixfzxctmyq.supabase.co/functions/v1/ai-selftest";
const token = fs.readFileSync(path.join(__dirname, "..", ".selftest-token"), "utf8").trim();
const n = Number(process.argv[2] || 20);
const recipes = fixtures.filter((f) => !f.notRecipe);

(async () => {
  const started = Date.now();
  const rows = await Promise.all(Array.from({ length: n }, async (_, i) => {
    const fx = recipes[i % recipes.length];
    const t = Date.now();
    const res = await fetch(ENDPOINT, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ token, fn: "parse-recipe", payload: { kind: "TEXT", text: fx.text, locale: fx.locale ?? "fr" } }),
    }).then((r) => r.json()).catch(() => ({ ok: false, code: "http" }));
    const served = (res.usages ?? []).filter((u) => u.action !== "tags").map((u) => u.model).join("+") || "-";
    const diag = String(res.result?.diagnostics ?? res.hint ?? "");
    return { i, fx: fx.id, ok: !!res.ok, code: res.code, ms: Date.now() - t, served, diag };
  }));
  fs.writeFileSync(path.join(__dirname, `load-${Date.now()}.json`), JSON.stringify(rows, null, 1));
  for (const r of rows.sort((a, b) => a.ms - b.ms)) {
    console.log(`${String(r.i).padStart(2)} ${r.fx.padEnd(18)} ${String(r.ms).padStart(6)} ms ${r.ok ? "ok  " : "ÉCHEC " + r.code} ${r.served.padEnd(40)} ${r.diag.slice(0, 110)}`);
  }
  const by = {};
  for (const r of rows) by[r.ok ? r.served : "échec"] = (by[r.ok ? r.served : "échec"] ?? 0) + 1;
  console.log(`\n${rows.filter((r) => r.ok).length}/${n} réussis en ${Date.now() - started} ms au total`, by);
})();
