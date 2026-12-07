#!/usr/bin/env node
// tools/prices/build-prices.mjs
// Prix estimés (.kiro/specs/smart-recipes/prix-estimes.md §4) : construit
// shared/src/main/resources/ingredient_prices_fr.json à partir de tools/prices/mapping.json.
// Source principale : Insee, prix moyens de vente de détail (séries mensuelles, sans clé) ; repli :
// Open Prices (Open Food Facts, ODbL), au moins 8 prix de 3 contributeurs, médiane.
// À lancer sur le PC avant chaque version publiée :
//   node tools/prices/build-prices.mjs              (écrit le fichier si les garde-fous passent)
//   node tools/prices/build-prices.mjs --dry-run    (affiche le résultat sans écrire)
//   node tools/prices/build-prices.mjs --allow tomate,beurre   (accepte un écart de prix ×2)
// Aucune donnée d'utilisateur n'est envoyée : seulement des catégories de produits.

import { readFile, writeFile } from "node:fs/promises";
import { fileURLToPath } from "node:url";
import path from "node:path";

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const MAPPING = path.join(ROOT, "tools/prices/mapping.json");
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
  const res = await fetch(url, { headers: { Accept: "application/json", "User-Agent": "Mijote-prix/1.0" } });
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

// --- Construction ---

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
    confidence: found.source === "INSEE" ? "HIGH" : "MEDIUM",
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
    if (found) items.push(outputEntry(entry, found));
    report.push(`${found ? "✓" : "·"} ${entry.key}${found ? ` ${found.price.toFixed(2)} €/${entry.basis ?? "KG"} (${found.source})` : " non estimé"}`);
  }

  const next = {
    version: today.toISOString().slice(0, 7),
    generatedAt: today.toISOString().slice(0, 10),
    attribution: ["Insee, prix moyens de vente de détail", "Open Prices, Open Food Facts (ODbL)"],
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
