// Cas du test des imports gratuits (analyse locale d'abord) : les recettes de fixtures.js, plus le
// texte que l'OCR du téléphone lirait sur les photos de test. Écrit cases/local-import.json, lu par
// le test Kotlin LocalImportBenchTest et par free-import.js.
// node make-cases.js
const fs = require("fs");
const path = require("path");
const fixtures = require("./fixtures.js");

const G = /c\.? ?à ?s|càs|cs|cuill|tbsp/;
const T = /c\.? ?à ?c|càc|cc|cuill|tsp/;

const ocr = [
  {
    id: "ocr-quiche", text: `Quiche lorraine (test Claude)
Pour 4 personnes - Préparation 15 min - Cuisson 35 min
Ingrédients
1 pâte brisée
200 g de lardons fumés
3 oeufs
20 cl de crème fraîche
20 cl de lait
100 g de gruyère râpé
Sel, poivre, noix de muscade
Préparation
1. Préchauffer le four à 180 °C.
2. Foncer un moule avec la pâte et la
piquer à la fourchette.
3. Faire revenir les lardons 5
minutes à la poêle, puis les répartir
sur la pâte.
4. Battre les oeufs avec la crème, le
lait, le sel, le poivre et la muscade.
5. Verser sur les lardons, parsemer
de gruyère.
6. Enfourner 35 minutes jusqu'à ce
que la quiche soit dorée.
Bon appétit !`,
    expect: { servings: 4, prep: 15, cook: 35, steps: [6, 6], count: 9, ing: [
      [1, null, /pâte/], [200, /^g$/, /lardon/], [3, null, /œuf|oeuf/], [20, /^cl$/, /crème/], [20, /^cl$/, /lait/],
      [100, /^g$/, /gruy/], [null, null, /sel/],
    ] },
  },
  {
    id: "ocr-tiramisu-2-captures", text: `17:42 5G 82%
← cuisine_de_camille
♥ 12,4 k 💬 342 ↗ Partager
Le vrai tiramisu italien 🇮🇹
6 parts · 25 min · repos 6 h
INGRÉDIENTS
• 500 g de mascarpone
• 4 œufs extra-frais
• 100 g de sucre en poudre
• 300 g de biscuits à la cuillère
• 30 cl de café fort refroidi
• 3 c. à s. d'amaretto (facultatif)
• 30 g de cacao amer en poudre
PRÉPARATION
1. Séparer les blancs des jaunes. Fouetter les jaunes avec le sucre jusqu'à ce que le mélange blanchisse.
2. Ajouter le mascarpone et fouetter jusqu'à obtenir une crème lisse.
17:43 5G 82%
2. Ajouter le mascarpone et fouetter jusqu'à obtenir une crème lisse.
3. Monter les blancs en neige ferme et les incorporer délicatement à la crème.
4. Mélanger le café et l'amaretto. Tremper rapidement les biscuits et en tapisser le fond d'un plat.
5. Couvrir de la moitié de la crème, refaire une couche de biscuits puis le reste de crème.
6. Réserver au moins 6 heures au réfrigérateur. Saupoudrer de cacao juste avant de servir.
Commentaires
julie.b Trop bon, je l'ai fait hier !! 😍
marco_75 Il faut mettre du marsala, pas d'amaretto 😉
Ajouter un commentaire…`,
    expect: { servings: 6, steps: [6, 6], ing: [
      [500, /^g$/, /mascarpone/], [4, null, /œuf|oeuf/], [100, /^g$/, /sucre/], [300, /^g$/, /biscuit/],
      [30, /^cl$/, /café/], [3, G, /amaretto/], [30, /^g$/, /cacao/],
    ] },
  },
  {
    id: "ocr-manuscrit", text: `Crumble aux pommes de Mamie
pour 6
- 6 pommes (golden ou reinettes)
- 150 g farine
- 100 g beurre bien froid
- 100 g cassonade
- 1 c à café cannelle
Couper les pommes en dés, les mettre dans le
plat avec la cannelle.
Sabler farine + beurre + cassonade du bout des
doigts, recouvrir les pommes.
Four 180° pendant 35-40 min. Servir tiède
avec de la crème fraîche !`,
    expect: { servings: 6, steps: [3, 4], ing: [
      [6, null, /pomme/], [150, /^g$/, /farine/], [100, /^g$/, /beurre/], [100, /^g$/, /cassonade/], [1, T, /cannelle/],
    ] },
  },
  {
    // Les deux captures se chevauchent : la section « Purée de tomate » est lue deux fois.
    id: "ocr-butterchicken-ingredients-seuls", text: (() => {
      const t = fs.readFileSync(path.join(__dirname, "selftest.js"), "utf8").match(/const BUTTER_OCR = `([\s\S]*?)`;/)[1];
      const puree = t.slice(t.indexOf("Purée de tomate :"), t.indexOf("7:59 5G 48\nSauce"));
      return t.replace("7:59 5G 48\nSauce", `7:59 5G 48\n${puree}Sauce`);
    })(),
    expect: { servings: 4, steps: [0, 0], count: 30, ing: [
      [500, /^g$/, /poulet/], [650, /^g$/, /tomate/], [30, /^g$/, /beurre/], [80, /ml/i, /crème/], [2, null, /girofle/],
      [20, null, /cajou/],
    ] },
  },
  {
    id: "ocr-pas-recette", notRecipe: true, text: `17:31 5G 51%
Mes meilleurs flans de Paris 🍮 (thread)
1/ La Panifacture 11e (j'y vais TOUS LES JOURS), le flan est une folie
2/ Boulangerie Utopie 11e : flan vanille noire, 10/10
3/ Maison Thévenin 6e, plus cher mais incroyable
4/ Des Gâteaux et du Pain 15e, la pâte feuilletée 🤤
♥ 2 104 🔁 318 💬 97`,
    expect: {},
  },
  {
    id: "ocr-anglais", locale: "en", text: `Easy Banana Pancakes
Makes 8 pancakes · 20 minutes
2 ripe bananas
2 eggs
1 cup all-purpose flour
3/4 cup milk
1 tsp baking powder
pinch of salt
1. Mash the bananas, then whisk in the eggs and milk.
2. Stir in the flour, baking powder and salt until just combined.
3. Cook ladlefuls in a buttered pan, 2 minutes per side.`,
    expect: { lang: "en", total: 20, steps: [3, 3], ing: [
      [2, null, /banana/], [2, null, /egg/], [1, /cup/, /flour/], [0.75, /cup/, /milk/], [1, /tsp|teaspoon/, /baking/],
      [null, /pinch/, /salt/],
    ] },
  },
];

const re = (v) => (v instanceof RegExp ? { re: v.source, flags: v.flags } : v);
const cases = [...fixtures.map((f) => ({ ...f, source: "texte" })), ...ocr.map((o) => ({ ...o, source: "ocr" }))].map((c) => ({
  id: c.id,
  source: c.source,
  locale: c.locale ?? "fr",
  notRecipe: !!c.notRecipe,
  text: c.text,
  expect: {
    ...c.expect,
    title: c.expect.title && re(c.expect.title),
    titleNot: c.expect.titleNot && re(c.expect.titleNot),
    ing: (c.expect.ing ?? []).map(([q, u, n]) => [q, u && re(u), re(n)]),
  },
}));
fs.mkdirSync(path.join(__dirname, "cases"), { recursive: true });
fs.writeFileSync(path.join(__dirname, "cases", "local-import.json"), JSON.stringify(cases, null, 1));
console.log(`${cases.length} cas écrits`);
