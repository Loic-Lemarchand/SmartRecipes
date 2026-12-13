// Banc « IA locale » (2026-12-13) : frigo SANS IA. Lit les étiquettes des emballages dans le texte
// que ML Kit a trouvé sur le téléphone (rapport de l'appli « Mijote (banc) ») et les compare à un
// dictionnaire d'aliments. Prototype à régler ici avant de l'écrire en Kotlin.
//
//   node banc-etiquettes.js <rapport-telephone.json> [taille_min=0.012]
//   → images/proprio/resultats/etiquettes-<date>.json, noté comme les autres candidats.
const fs = require("fs");
const path = require("path");

const RES = path.join(__dirname, "..", "..", "shared", "src", "main", "resources");
const plain = (s) => String(s ?? "").toLowerCase().replace(/œ/g, "oe").replace(/æ/g, "ae")
  .normalize("NFD").replace(/\p{M}+/gu, "").replace(/[’']/g, "'").replace(/[^a-z0-9' ]+/g, " ")
  .replace(/\s+/g, " ").trim();

/** Dictionnaire : mot-clé normalisé → nom affiché. Rayons + prix de l'application + produits d'épicerie. */
function dictionary() {
  const words = new Map();
  const add = (key, name = key) => { const k = plain(key); if (k.length >= 3 && !words.has(k)) words.set(k, name); };
  const prices = JSON.parse(fs.readFileSync(path.join(RES, "ingredient_prices_fr.json"), "utf8"));
  for (const item of prices.items) for (const kw of [item.key, ...(item.keywords ?? [])]) add(kw, item.key);
  const aisles = JSON.parse(fs.readFileSync(path.join(RES, "aisles_fr_en.json"), "utf8"));
  for (const [aisle, list] of Object.entries(aisles)) {
    if (aisle === "HOUSEHOLD" || aisle === "FROZEN") continue;
    for (const w of list) if (!/^[a-z ]+$/.test(w) || !ENGLISH.has(w)) add(w);
  }
  for (const [kw, name] of Object.entries(EXTRA)) add(kw, name);
  return words;
}
// Mots anglais des rayons (le dictionnaire est français).
const ENGLISH = new Set(["bread", "frozen", "ice cream", "frozen peas", "milk", "butter", "cheese", "chicken", "beef", "rice", "pasta", "flour", "sugar", "salt", "oil", "pepper", "water", "juice", "wine", "beer", "coffee", "tea"]);
// Produits d'épicerie courants absents des deux fichiers (liste générique, pas calquée sur les photos).
const EXTRA = {
  "oeufs": "œufs", "oeufs frais": "œufs", "beurre doux": "beurre", "beurre demi sel": "beurre",
  "creme fraiche": "crème fraîche", "creme fraiche epaisse": "crème fraîche", "creme liquide": "crème liquide",
  "yaourt": "yaourt", "yaourt a la grecque": "yaourt grec", "fromage blanc": "fromage blanc", "comte": "comté",
  "emmental": "emmental", "mozzarella": "mozzarella", "parmesan": "parmesan", "mayonnaise": "mayonnaise",
  "moutarde": "moutarde", "ketchup": "ketchup", "sauce soja": "sauce soja", "soy sauce": "sauce soja",
  "nuoc mam": "nuoc mam", "sauce tomate": "sauce tomate", "coulis de tomate": "coulis de tomate",
  "pesto": "pesto", "confiture": "confiture", "miel": "miel", "beurre de cacahuete": "beurre de cacahuète",
  "peanut butter": "beurre de cacahuète", "pate a tartiner": "pâte à tartiner", "huile de tournesol": "huile de tournesol",
  "tournesol": "huile de tournesol", "huile d'arachide": "huile d'arachide", "arachide": "huile d'arachide",
  "huile d'olive": "huile d'olive", "vinaigre": "vinaigre", "farine": "farine", "sucre": "sucre",
  "sel": "sel", "fleur de sel": "fleur de sel", "poivre": "poivre", "piment de cayenne": "piment de Cayenne",
  "cayenne": "piment de Cayenne", "paprika": "paprika", "cumin": "cumin", "curcuma": "curcuma", "curry": "curry",
  "cannelle": "cannelle", "vanille": "vanille", "cardamome": "cardamome", "levure": "levure",
  "bicarbonate": "bicarbonate", "chocolat": "chocolat", "cacao": "cacao", "cafe": "café", "the": "thé",
  "raisins secs": "raisins secs", "amandes": "amandes", "noisettes": "noisettes", "noix": "noix",
  "pates": "pâtes", "spaghetti": "spaghetti", "macaroni": "macaronis", "coquillettes": "pâtes", "penne": "pâtes",
  "crozets": "crozets", "riz": "riz", "risotto": "riz pour risotto", "semoule": "semoule", "couscous": "semoule",
  "lentilles": "lentilles", "pois chiches": "pois chiches", "haricots": "haricots", "mais": "maïs",
  "thon": "thon", "sardines": "sardines", "champignons de paris": "champignons de Paris", "champignons": "champignons",
  "petits pois": "petits pois", "olives": "olives", "cornichons": "cornichons", "chapelure": "chapelure",
  "panko": "chapelure panko", "algues": "algues", "nori": "algues nori", "tortillas": "tortillas", "fajitas": "tortillas",
  "lait": "lait", "jus de citron": "jus de citron", "citron": "citron", "bouillon": "bouillon", "jambon": "jambon",
  "lardons": "lardons", "poulet": "poulet", "saumon": "saumon", "crevettes": "crevettes", "tofu": "tofu",
};

// Blocs à ignorer : listes d'ingrédients et tableaux nutritionnels imprimés sur les emballages.
const NOISE = /\b(ingredients?|ingredienten|valeurs? nutritionnelles?|nutrition|energie|pour 100 ?g|conserver|a consommer|peut contenir|traces|allergenes?)\b/;

function read(photo, words, minHeight) {
  const found = new Map();
  const keys = [...words.keys()].sort((a, b) => b.length - a.length);
  for (const block of photo.blocs ?? []) {
    const blockText = plain(block.lignes.map((l) => l.texte).join(" "));
    if (NOISE.test(blockText)) continue;
    for (const line of block.lignes) {
      const h = line.boite ? (line.boite[3] - line.boite[1]) / photo.hauteur : 0;
      if (h < minHeight) continue;
      let text = ` ${plain(line.texte)} `;
      for (const k of keys) {
        if (!text.includes(` ${k} `)) continue;
        const name = words.get(k);
        found.set(name, Math.max(found.get(name) ?? 0, h));
        text = text.replace(` ${k} `, " ");
      }
    }
  }
  return [...found].map(([name, h]) => ({ name, sure: h >= minHeight * 2, taille: Number(h.toFixed(4)) }));
}

const [file, min = "0.012"] = process.argv.slice(2);
const phone = JSON.parse(fs.readFileSync(file, "utf8"));
const words = dictionary();
const frigo = phone.photos.filter((p) => /proprio\/(frigo|placard)-/.test(p.image)).map((p) => ({
  image: p.image.replace(/^proprio\//, ""), items: read(p, words, Number(min)), ms: p.ocr_ms,
}));
for (const r of frigo) console.log(r.image.padEnd(30), r.items.map((i) => i.name + (i.sure ? "" : "?")).join(", "));
const out = path.join(__dirname, "images", "proprio", "resultats", `etiquettes-${min}-${Date.now()}.json`);
fs.writeFileSync(out, JSON.stringify({ candidat: `etiquettes-${min}`, appareil: phone.appareil, frigo }, null, 1));
console.log(`→ ${out}\n(noter : node banc-local.js note ${path.relative(__dirname, out)})`);
