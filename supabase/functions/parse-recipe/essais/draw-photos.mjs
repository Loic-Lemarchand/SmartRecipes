// Dessine les photos d'essai : node draw-photos.mjs (Playwright). À relancer si une recette change.
import { createRequire } from "node:module";
const { chromium } = createRequire(import.meta.url)("playwright");

const out = new URL("./images/", import.meta.url).pathname;
const BOOK = `<body style="margin:0;background:#8a7a66;padding:40px"><div style="background:#faf4e4;transform:rotate(-1.2deg);padding:50px;font:20px/1.5 Georgia,serif;color:#2b2520">
<p style="text-align:right;font-size:14px">LES DESSERTS DU VERGER · 47</p><h1 style="font-size:40px;margin:0">Clafoutis aux cerises</h1>
<p><i>Pour 6 personnes – Préparation : 15 min – Cuisson : 40 min</i></p><div style="display:flex;gap:40px"><div style="width:38%"><h3>Ingrédients</h3>
600 g de cerises<br>4 œufs<br>120 g de farine<br>100 g de sucre<br>30 cl de lait<br>1 pincée de sel</div><div><h3>Préparation</h3>
<p>Préchauffer le four à 180 °C et beurrer un moule.</p><p>Laver les cerises et les répartir dans le moule sans les dénoyauter.</p>
<p>Fouetter les œufs avec le sucre et le sel, ajouter la farine puis le lait.</p><p>Verser sur les fruits et enfourner 40 minutes. Servir tiède.</p></div></div></div></body>`;
const LINES = ["250 g de lentilles corail", "40 cl de lait de coco", "1 oignon", "2 gousses d'ail", "2 c. à c. de curry", "3 tomates"];
const STEPS = ["Faire revenir l'oignon et l'ail 5 minutes.", "Ajouter le curry et les tomates en dés.", "Verser les lentilles et le lait de coco.",
  "Laisser mijoter 20 minutes en remuant.", "Servir avec du riz."];
const shot = (time, body) => `<body style="margin:0;background:#fff;font:19px/1.6 Arial,sans-serif;color:#111"><div style="padding:8px 18px;font-size:14px">${time} &nbsp; 5G &nbsp; 82 %</div>
<div style="padding:10px 18px;border-bottom:1px solid #ddd">← <b>la_cuisine_de_zoe</b> · Suivre</div><div style="padding:18px">${body}</div>
<div style="padding:10px 18px;border-top:1px solid #ddd;color:#666">♥ 1 284 &nbsp; 💬 96 &nbsp; Partager</div></body>`;
const steps = (from, to) => STEPS.slice(from, to).map((s, i) => `<p>${from + i + 1}. ${s}</p>`).join("");
const PAGES = {
  "livre.jpg": [BOOK, 1000, 720],
  "capture-1.jpg": [shot("18:04", `<h2>Dahl de lentilles corail</h2><p>4 personnes</p><h3>Ingrédients</h3>${LINES.map((l) => `• ${l}<br>`).join("")}<h3>Préparation</h3>${steps(0, 2)}`), 480, 780],
  "capture-2.jpg": [shot("18:05", `<h3>Préparation</h3>${steps(1, 5)}<p style="color:#888">Voir les 96 commentaires</p>`), 480, 560],
};
const browser = await chromium.launch();
for (const [file, [html, width, height]] of Object.entries(PAGES)) {
  const page = await browser.newPage({ viewport: { width, height }, deviceScaleFactor: 1.5 });
  await page.setContent(`<meta charset="utf-8">${html}`);
  await page.screenshot({ path: out + file, type: "jpeg", quality: 70 });
}
await browser.close();
