#!/usr/bin/env node
// tools/prices/build-prices.mjs
// Prix estimés (.kiro/specs/smart-recipes/prix-estimes.md §4) : construit
// shared/src/main/resources/ingredient_prices_fr.json à partir de tools/prices/mapping.json.
// Source principale : Insee, prix moyens de vente de détail (séries mensuelles, sans clé) ; repli :
// Open Prices (Open Food Facts, ODbL), au moins 8 prix de 3 contributeurs, médiane ; dernier repli
// (2026-12-07) : estimation par recherche web, gardée dans tools/prices/web-prices.json (confiance faible).
// À lancer sur le PC avant chaque version publiée :
//   node tools/prices/build-prices.mjs              (écrit le fichier si les garde-fous passent)
//   node tools/prices/build-prices.mjs --dry-run    (affiche le résultat sans écrire)
//   node tools/prices/build-prices.mjs --allow tomate,beurre   (accepte un écart de prix ×2)
//   node tools/prices/build-prices.mjs --web        (cherche sur le web les ingrédients encore sans prix ;
//                                                    clé dans la variable GEMINI_API_KEY, saisie par le propriétaire)
//   node tools/prices/build-prices.mjs --prompt     (question à coller dans un chat avec recherche web)
//   node tools/prices/build-prices.mjs --import reponse.json   (range la réponse du chat dans web-prices.json)
// Aucune donnée d'utilisateur n'est envoyée : seulement des catégories et des noms d'ingrédients du catalogue.

import { readFile, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import path from "node:path";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const MAPPING = path.join(ROOT, "tools/prices/mapping.json");
const WEB_CACHE = path.join(ROOT, "tools/prices/web-prices.json");
const OUTPUT = path.join(ROOT, "shared/src/main/resources/ingredient_prices_fr.json");

export const RULES = {
  inseeMonths: 3, // moyenne des 3 dernières observations mensuelles
  inseeMaxAgeMonths: 6, // dernière observation de moins de 6 mois
  minPrices: 8,
  minOwners: 3,
  maxPerOwner: 5,
  outlierLow: 0.5,
  outlierHigh: 2,
  minKept: 0.8, // garde-fou : 80 % des prix de la version précédente
  maxJump: 2, // garde-fou : un prix ne varie pas de plus de ×2 sans --allow
};

// --- Insee (SDMX XML) ---

/** Séries d'une réponse SDMX : { idbank: [{ period, value }] } (périodes mensuelles « AAAA-MM » seulement). */
export function parseSdmx(xml) {
  const series = {};
  for (const block of xml.matchAll(/<Series\b([^>]*)>([\s\S]*?)<\/Series>/g)) {
    const idbank = /IDBANK="([^"]+)"/.exec(block[1])?.[1];
    if (!idbank) continue;
    const obs = [];
    for (const o of block[2].matchAll(/<Obs\b([^>]*)\/?>/g)) {
      const period = /TIME_PERIOD="([^"]+)"/.exec(o[1])?.[1];
      const value = Number(/OBS_VALUE="([^"]+)"/.exec(o[1])?.[1]);
      if (period && /^\d{4}-\d{2}$/.test(period) && Number.isFinite(value)) obs.push({ period, value });
    }
    series[idbank] = obs.sort((a, b) => a.period.localeCompare(b.period));
  }
  return series;
}

/** Prix Insee d'une série : moyenne des 3 derniers mois, ou null si trop ancienne (série arrêtée). */
export function inseePrice(observations, today = new Date()) {
  if (!observations?.length) return null;
  const last = observations[observations.length - 1];
  const [y, m] = last.period.split("-").map(Number);
  const ageMonths = (today.getUTCFullYear() - y) * 12 + (today.getUTCMonth() + 1 - m);
  if (ageMonths > RULES.inseeMaxAgeMonths) return null;
  const recent = observations.slice(-RULES.inseeMonths);
  return { price: recent.reduce((s, o) => s + o.value, 0) / recent.length, asOf: last.period };
}

// --- Open Prices ---

export function median(values) {
  const v = [...values].sort((a, b) => a - b);
  if (v.length === 0) return null;
  const mid = Math.floor(v.length / 2);
  return v.length % 2 ? v[mid] : (v[mid - 1] + v[mid]) / 2;
}

const isOrganic = (tags) => (tags ?? []).some((t) => t === "en:organic" || t === "fr:bio");

/**
 * Prix par unité de base (kilo, litre ou pièce) d'un prix Open Prices, ou null : remisé, bio,
 * unité inconvertible, quantité de paquet absente.
 */
export function unitPrice(item, entry) {
  if (item.price_is_discounted) return null;
  if (isOrganic(item.labels_tags) || isOrganic(item.product?.labels_tags)) return null;
  const price = Number(item.price);
  if (!Number.isFinite(price) || price <= 0) return null;
  if (item.product) {
    // Produit emballé : prix ÷ quantité du paquet (g ou ml).
    const qty = Number(item.product.product_quantity);
    if (!Number.isFinite(qty) || qty <= 0) return null;
    const perThousand = (price / qty) * 1000; // €/kg ou €/l
    if (entry.basis === "PIECE") return entry.pieceGrams ? (perThousand * entry.pieceGrams) / 1000 : null;
    return perThousand;
  }
  const per = item.price_per;
  if (per === "KILOGRAM") {
    if (entry.basis === "PIECE") return entry.pieceGrams ? (price * entry.pieceGrams) / 1000 : null;
    return price;
  }
  if (per === "UNIT") {
    if (entry.basis === "PIECE") return price;
    return entry.pieceGrams ? (price / entry.pieceGrams) * 1000 : null;
  }
  return null;
}

/** Prix Open Prices d'un ingrédient : seuils, plafond par contributeur, valeurs aberrantes, médiane. */
export function openPricesPrice(items, entry) {
  const perOwner = new Map();
  const kept = [];
  for (const item of items) {
    const value = unitPrice(item, entry);
    if (value == null) continue;
    const owner = item.owner ?? "?";
    const n = perOwner.get(owner) ?? 0;
    if (n >= RULES.maxPerOwner) continue;
    perOwner.set(owner, n + 1);
    kept.push({ value, owner, date: item.date });
  }
  const owners = new Set(kept.map((k) => k.owner));
  if (kept.length < RULES.minPrices || owners.size < RULES.minOwners) return null;
  const mid = median(kept.map((k) => k.value));
  const sane = kept.filter((k) => k.value >= mid * RULES.outlierLow && k.value <= mid * RULES.outlierHigh);
  if (sane.length < RULES.minPrices) return null;
  const dates = sane.map((k) => k.date).filter(Boolean).sort();
  return {
    price: median(sane.map((k) => k.value)),
    samples: sane.length,
    asOf: dates.length ? dates[dates.length - 1].slice(0, 7) : null,
  };
}

// --- Garde-fous ---

/** Problèmes empêchant d'écrire le fichier (liste vide : on peut écrire). */
export function guard(previous, next, allowed = new Set()) {
  const problems = [];
  const before = new Map((previous?.items ?? []).filter((i) => i.price != null).map((i) => [i.key, i.price]));
  const after = new Map(next.items.filter((i) => i.price != null).map((i) => [i.key, i.price]));
  if (before.size > 0) {
    const still = [...before.keys()].filter((k) => after.has(k)).length;
    if (still / before.size < RULES.minKept) {
      problems.push(`${still}/${before.size} ingrédients gardent un prix (minimum ${RULES.minKept * 100} %)`);
    }
  }
  for (const [key, price] of after) {
    const old = before.get(key);
    if (old == null || allowed.has(key)) continue;
    const ratio = price / old;
    if (ratio > RULES.maxJump || ratio < 1 / RULES.maxJump) {
      problems.push(`${key} : ${old.toFixed(2)} € → ${price.toFixed(2)} € (relancer avec --allow ${key} si c'est voulu)`);
    }
  }
  return problems;
}

// --- Réseau ---

async function getJson(url) {
  const res = await fetch(url, { headers: { Accept: "application/json", "User-Agent": "Faitout-prix/1.0" } });
  if (!res.ok) throw new Error(`${res.status} ${url}`);
  return res.json();
}

async function inseeSeries(idbanks) {
  const result = {};
  for (let i = 0; i < idbanks.length; i += 400) {
    const chunk = idbanks.slice(i, i + 400);
    const url = `https://api.insee.fr/series/BDM/V1/data/SERIES_BDM/${chunk.join("+")}`;
    const res = await fetch(url, { headers: { Accept: "application/xml" } });
    if (!res.ok) throw new Error(`Insee ${res.status}`);
    Object.assign(result, parseSdmx(await res.text()));
  }
  return result;
}

async function openPricesItems(source, since) {
  const params = new URLSearchParams({
    location__osm_address_country_code: "FR",
    currency: "EUR",
    date__gte: since,
    size: "100",
  });
  if (source.category) params.set("category_tag", source.category);
  else params.set("product__categories_tags__contains", source.productCategory);
  const items = [];
  for (let page = 1; page <= 10; page++) {
    params.set("page", String(page));
    const data = await getJson(`https://prices.openfoodfacts.org/api/v1/prices?${params}`);
    items.push(...(data.items ?? []));
    if (page >= (data.pages ?? 1)) break;
  }
  return items;
}

// --- Recherche web (dernier repli, --web) ---

export const WEB = {
  model: "gemini-2.5-flash",
  refreshMonths: 6, // --web recherche à nouveau un prix plus ancien
  maxAgeMonths: 12, // au-delà, un prix du cache n'est plus utilisé
  minSources: 2, // pages différentes citées par la recherche
  maxSpread: 3, // fourchette basse–haute au plus ×3
  minPrice: 0.05,
  maxPrice: 500,
};

const BASIS_WORDS = { KG: "kilo", L: "litre", PIECE: "pièce" };

/** Question posée pour un ingrédient du catalogue (aucune donnée d'utilisateur). */
export function webPrompt(entry, today = new Date()) {
  const basis = entry.basis ?? "KG";
  const month = today.toLocaleDateString("fr-FR", { month: "long", year: "numeric", timeZone: "UTC" });
  const piece = basis === "PIECE" && entry.pieceGrams ? ` (une pièce ≈ ${entry.pieceGrams} g)` : "";
  const names = (entry.keywords ?? [entry.key]).slice(0, 4).join(", ");
  return [
    `Prix moyen de vente au détail en France métropolitaine, ${month}, en grande surface (hors bio, hors promotion),`,
    `de l'ingrédient de cuisine « ${entry.key} » (aussi appelé : ${names}).`,
    `Donne le prix en euros par ${BASIS_WORDS[basis]}${piece}, pour le format le plus courant, en t'appuyant sur des prix`,
    `récents trouvés par la recherche. Réponds uniquement par un objet JSON :`,
    `{"price": nombre, "low": nombre, "high": nombre, "unit": "${basis}", "product": "produit retenu"}.`,
    `Sans prix fiable : {"price": null}.`,
  ].join("\n");
}

/** Premier objet JSON d'une réponse en texte libre (bloc ```json``` ou accolades), ou null. */
export function parseWebAnswer(text) {
  if (!text) return null;
  const fenced = /```(?:json)?\s*([\s\S]*?)```/.exec(text)?.[1];
  const raw = fenced ?? text.slice(text.indexOf("{"), text.lastIndexOf("}") + 1);
  try {
    const value = JSON.parse(raw);
    return value && typeof value === "object" ? value : null;
  } catch {
    return null;
  }
}

/** Prix retenu d'une réponse de recherche web, ou { rejected } avec la raison. */
export function webPrice(answer, entry, sources, today = new Date()) {
  const basis = entry.basis ?? "KG";
  if (!answer || answer.price == null) return { rejected: "aucun prix trouvé" };
  const price = Number(answer.price);
  const low = Number(answer.low ?? price);
  const high = Number(answer.high ?? price);
  if (answer.unit && answer.unit !== basis) return { rejected: `unité ${answer.unit} au lieu de ${basis}` };
  if (![price, low, high].every(Number.isFinite)) return { rejected: "prix illisible" };
  if (price < WEB.minPrice || price > WEB.maxPrice) return { rejected: `prix hors bornes (${price})` };
  if (low > price || high < price || low <= 0) return { rejected: "fourchette incohérente" };
  if (high / low > WEB.maxSpread) return { rejected: `fourchette trop large (${low}–${high})` };
  const distinct = [...new Set(sources)];
  if (distinct.length < WEB.minSources) return { rejected: `${distinct.length} source(s), minimum ${WEB.minSources}` };
  return {
    price,
    low,
    high,
    basis,
    product: typeof answer.product === "string" ? answer.product.slice(0, 80) : undefined,
    sources: distinct.slice(0, 5),
    asOf: today.toISOString().slice(0, 7),
  };
}

/** Âge en mois d'un mois « AAAA-MM ». */
export function monthsSince(asOf, today = new Date()) {
  const [y, m] = String(asOf).split("-").map(Number);
  if (!y || !m) return Infinity;
  return (today.getUTCFullYear() - y) * 12 + (today.getUTCMonth() + 1 - m);
}

/** Prix du cache encore utilisable pour [entry] (même unité, moins de 12 mois), ou null. */
export function cachedWebPrice(cached, entry, today = new Date()) {
  if (!cached || cached.price == null) return null;
  if (cached.basis !== (entry.basis ?? "KG")) return null;
  if (monthsSince(cached.asOf, today) > WEB.maxAgeMonths) return null;
  return { source: "WEB", price: cached.price, asOf: cached.asOf };
}

/** Question à coller dans un chat avec recherche web, pour [entries] (ingrédients encore sans prix). */
export function chatPrompt(entries, today = new Date()) {
  const month = today.toLocaleDateString("fr-FR", { month: "long", year: "numeric", timeZone: "UTC" });
  const lines = entries.map((e) => {
    const basis = e.basis ?? "KG";
    const piece = basis === "PIECE" && e.pieceGrams ? ` (une pièce ≈ ${e.pieceGrams} g)` : "";
    return `- ${e.key} : euros par ${BASIS_WORDS[basis]}${piece}, unit "${basis}"`;
  });
  return [
    `Fais une recherche web. Pour chaque ingrédient de cuisine ci-dessous, donne le prix moyen de vente au détail`,
    `en France métropolitaine (${month}), en grande surface ou sur les drives des enseignes nationales, hors bio et`,
    `hors promotion, pour le format le plus courant, ramené à l'unité demandée. Appuie-toi sur au moins deux pages`,
    `différentes (sites d'enseignes, comparateurs) et cite leurs adresses. Si tu ne trouves pas de prix fiable,`,
    `mets "price": null plutôt que de deviner.`,
    ``,
    ...lines,
    ``,
    `Réponds uniquement par un tableau JSON, un objet par ingrédient, sans commentaire :`,
    `[{"key": "cepe", "price": 39.9, "low": 29.9, "high": 49.9, "unit": "KG", "product": "cèpes frais",`,
    `  "sources": ["https://…", "https://…"]}]`,
    `"key" et "unit" exactement comme dans la liste ; "low" et "high" : prix le plus bas et le plus haut trouvés.`,
  ].join("\n");
}

/** Réponse du chat (tableau JSON, éventuellement dans un bloc ```json```) → tableau, ou erreur. */
export function parseChatAnswer(text) {
  const fenced = /```(?:json)?\s*([\s\S]*?)```/.exec(text)?.[1];
  const raw = fenced ?? text.slice(text.indexOf("["), text.lastIndexOf("]") + 1);
  const value = JSON.parse(raw);
  if (!Array.isArray(value)) throw new Error("la réponse n'est pas un tableau JSON");
  return value;
}

/** Garde-fous de la recherche web appliqués à chaque ligne de la réponse ; domaines des sources gardés. */
export function importChatAnswers(answers, mapping, today = new Date()) {
  const byKey = new Map(mapping.map((e) => [e.key, e]));
  const accepted = {};
  const lines = [];
  for (const a of answers) {
    const entry = byKey.get(a?.key);
    if (!entry || entry.skip) {
      lines.push(`! ${a?.key} : ingrédient inconnu du catalogue, ignoré`);
      continue;
    }
    const sources = (Array.isArray(a.sources) ? a.sources : []).map(domainOf).filter(Boolean);
    const result = webPrice(a, entry, sources, today);
    if (result.rejected) {
      lines.push(`! ${entry.key} : écarté (${result.rejected})`);
      continue;
    }
    accepted[entry.key] = { ...result, searchedAt: today.toISOString().slice(0, 10), via: "chat" };
    lines.push(`✓ ${entry.key} ${result.price.toFixed(2)} €/${result.basis} ← ${result.sources.join(", ")}`);
  }
  return { accepted, lines };
}

/** Domaine d'une adresse (« carrefour.fr »), ou le texte tel quel s'il n'en est pas une. */
export function domainOf(source) {
  if (typeof source !== "string" || !source.trim()) return null;
  try {
    return new URL(source).hostname.replace(/^www\./, "");
  } catch {
    return source.trim().slice(0, 60);
  }
}

/** Recherche Gemini avec Google Search ; texte de la réponse et sites cités (domaines). */
async function geminiSearch(prompt, apiKey, model) {
  const url = `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`;
  const res = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey },
    body: JSON.stringify({
      contents: [{ role: "user", parts: [{ text: prompt }] }],
      tools: [{ google_search: {} }],
      generationConfig: { temperature: 0 },
    }),
  });
  if (!res.ok) throw new Error(`Gemini ${res.status}`);
  const data = await res.json();
  const candidate = data.candidates?.[0];
  const text = (candidate?.content?.parts ?? []).map((p) => p.text ?? "").join("");
  const sources = (candidate?.groundingMetadata?.groundingChunks ?? [])
    .map((c) => c.web?.title || c.web?.domain)
    .filter(Boolean);
  return { text, sources };
}

// --- Construction ---

const CONFIDENCE = { INSEE: "HIGH", OPEN_PRICES: "MEDIUM", WEB: "LOW" };

export function outputEntry(entry, found) {
  const base = { key: entry.key, keywords: entry.keywords ?? [entry.key], exclude: entry.exclude ?? [] };
  if (entry.skip) return { ...base, skip: true };
  return {
    ...base,
    basis: entry.basis ?? "KG",
    price: Math.round(found.price * 100) / 100,
    ...(entry.pieceGrams ? { pieceGrams: entry.pieceGrams } : {}),
    ...(entry.densityGPerMl ? { densityGPerMl: entry.densityGPerMl } : {}),
    source: found.source,
    confidence: CONFIDENCE[found.source] ?? "LOW",
    ...(found.samples ? { samples: found.samples } : {}),
    ...(found.asOf ? { asOf: found.asOf } : {}),
  };
}

/** Convertit un prix Insee (unité de la série) vers l'unité de l'entrée. */
export function convertInsee(price, inseeUnit, entry) {
  const basis = entry.basis ?? "KG";
  if ((inseeUnit ?? basis) === basis) return price;
  if (inseeUnit === "PIECE" && basis === "KG") return entry.pieceGrams ? (price / entry.pieceGrams) * 1000 : null;
  if (inseeUnit === "KG" && basis === "PIECE") return entry.pieceGrams ? (price * entry.pieceGrams) / 1000 : null;
  return null;
}

async function main() {
  const args = process.argv.slice(2);
  const dryRun = args.includes("--dry-run");
  const allowIndex = args.indexOf("--allow");
  const allowed = new Set(allowIndex >= 0 ? (args[allowIndex + 1] ?? "").split(",") : []);
  const mapping = JSON.parse(await readFile(MAPPING, "utf8")).items;
  const previous = await readFile(OUTPUT, "utf8").then(JSON.parse).catch(() => null);
  const today = new Date();
  const since = new Date(today.getTime() - 365 * 24 * 3600 * 1000).toISOString().slice(0, 10);
  const web = args.includes("--web");
  const apiKey = process.env.GEMINI_API_KEY;
  const model = process.env.GEMINI_MODEL || WEB.model;
  if (web && !apiKey) {
    console.error("--web : définir d'abord la variable GEMINI_API_KEY dans ce terminal.");
    process.exit(1);
  }
  const webCache = await readFile(WEB_CACHE, "utf8").then(JSON.parse).catch(() => ({ items: {} }));
  webCache.items ??= {};
  let webSearches = 0;

  // Recherche faite par le propriétaire dans un chat (sans clé d'API) : --prompt affiche la question,
  // --import <fichier> range la réponse dans le cache avec les mêmes garde-fous.
  if (args.includes("--prompt")) {
    const priced = new Set((previous?.items ?? []).filter((i) => i.price != null).map((i) => i.key));
    const missing = mapping.filter((e) => !e.skip && !priced.has(e.key) && !cachedWebPrice(webCache.items[e.key], e, today));
    console.log(chatPrompt(missing, today));
    return;
  }
  const importIndex = args.indexOf("--import");
  if (importIndex >= 0) {
    const answer = parseChatAnswer(await readFile(args[importIndex + 1], "utf8"));
    const { accepted, lines } = importChatAnswers(answer, mapping, today);
    Object.assign(webCache.items, accepted);
    await writeFile(WEB_CACHE, JSON.stringify(webCache, null, 1) + "\n");
    console.log(`${lines.join("\n")}\n\n${Object.keys(accepted).length} prix ajoutés à ${path.relative(ROOT, WEB_CACHE)}.`);
    console.log("Relancer ensuite le script sans option pour les mettre dans le fichier des prix.");
    return;
  }

  const idbanks = mapping.map((e) => e.insee?.idbank).filter(Boolean);
  const insee = idbanks.length ? await inseeSeries(idbanks) : {};

  const items = [];
  const report = [];
  for (const entry of mapping) {
    if (entry.skip) {
      items.push(outputEntry(entry));
      continue;
    }
    let found = null;
    const fromInsee = entry.insee?.idbank ? inseePrice(insee[entry.insee.idbank], today) : null;
    const converted = fromInsee ? convertInsee(fromInsee.price, entry.insee.unit, entry) : null;
    if (converted != null) found = { source: "INSEE", price: converted, asOf: fromInsee.asOf };
    if (!found && entry.openPrices) {
      try {
        const op = openPricesPrice(await openPricesItems(entry.openPrices, since), entry);
        if (op) found = { source: "OPEN_PRICES", ...op };
      } catch (e) {
        report.push(`! ${entry.key} : Open Prices indisponible (${e.message})`);
      }
    }
    if (!found) {
      // Dernier repli : recherche web (relancée avec --web si absente ou de plus de 6 mois).
      const cached = webCache.items[entry.key];
      const stale = !cached || cached.price == null || monthsSince(cached.asOf ?? cached.searchedAt?.slice(0, 7), today) > WEB.refreshMonths;
      if (web && stale) {
        try {
          const { text, sources } = await geminiSearch(webPrompt(entry, today), apiKey, model);
          const result = webPrice(parseWebAnswer(text), entry, sources, today);
          webCache.items[entry.key] = { ...result, searchedAt: today.toISOString().slice(0, 10) };
          webSearches++;
          if (result.rejected) report.push(`! ${entry.key} : recherche web écartée (${result.rejected})`);
        } catch (e) {
          report.push(`! ${entry.key} : recherche web indisponible (${e.message})`);
        }
      }
      found = cachedWebPrice(webCache.items[entry.key], entry, today);
    }
    if (found) items.push(outputEntry(entry, found));
    const sources = found?.source === "WEB" ? ` ← ${webCache.items[entry.key].sources.join(", ")}` : "";
    report.push(`${found ? "✓" : "·"} ${entry.key}${found ? ` ${found.price.toFixed(2)} €/${entry.basis ?? "KG"} (${found.source})${sources}` : " non estimé"}`);
  }
  if (webSearches > 0) {
    // Toujours gardé, même avec --dry-run : les résultats se relisent (git diff) et ne se repaient pas.
    await writeFile(WEB_CACHE, JSON.stringify(webCache, null, 1) + "\n");
    console.log(`${webSearches} recherche(s) web, résultats dans ${path.relative(ROOT, WEB_CACHE)}`);
  }

  const usesWeb = items.some((i) => i.source === "WEB");
  const next = {
    version: today.toISOString().slice(0, 7),
    generatedAt: today.toISOString().slice(0, 10),
    attribution: [
      "Insee, prix moyens de vente de détail",
      "Open Prices, Open Food Facts (ODbL)",
      ...(usesWeb ? ["Estimations par recherche web (confiance faible)"] : []),
    ],
    items,
  };
  console.log(report.join("\n"));
  const priced = items.filter((i) => i.price != null).length;
  console.log(`\n${priced} ingrédients chiffrés sur ${mapping.filter((e) => !e.skip).length}.`);
  const problems = guard(previous, next, allowed);
  if (problems.length) {
    console.error(`\nRien n'est écrit :\n- ${problems.join("\n- ")}`);
    process.exit(1);
  }
  if (dryRun) return;
  await writeFile(OUTPUT, JSON.stringify(next, null, 1) + "\n");
  console.log(`Écrit : ${path.relative(ROOT, OUTPUT)}`);
}

if (process.argv[1] && fileURLToPath(import.meta.url) === path.resolve(process.argv[1])) {
  main().catch((e) => {
    console.error(e.message);
    process.exit(1);
  });
}
