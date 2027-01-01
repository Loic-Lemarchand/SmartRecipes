// Pages web d'essai de l'import (2026-12-22) : une par façon courante d'écrire une recette en ligne.
// Elles imitent la structure des vrais sites (menus, publicités, commentaires, extensions WordPress)
// avec des recettes inventées ; aucune page de tiers n'est recopiée. Un nouveau défaut signalé par un
// utilisateur = une nouvelle page ici, avant la correction. Lues par imports.test.ts à chaque
// changement (sans IA) et par imports-ia.test.ts (vraie IA).

/** [quantité, unité affichée, nom, texte de la quantité dans la page]. */
export type Expected = readonly [quantity: number | null | "any", unit: RegExp | null, name: RegExp, written?: string];

export interface RecipeCheck {
  title: RegExp;
  servings?: number;
  prep?: number;
  cook?: number;
  total?: number;
  /** Nombre d'étapes, [min, max]. */
  steps: readonly [number, number];
  ing: readonly Expected[];
  /** Nombre d'ingrédients, si [ing] n'en vérifie qu'une partie. */
  count?: number;
  /** Conseils attendus dans les notes, et dans aucune étape. */
  notes?: readonly RegExp[];
}

export interface PageCase {
  id: string;
  /** Ce que la page a de particulier. */
  what: string;
  url: string;
  html: string | Uint8Array<ArrayBuffer>;
  contentType?: string;
  /** Autres adresses demandées par la fonction (sous-titres d'une vidéo). */
  extra?: Record<string, string>;
  locale?: "fr" | "en";
  /** Lue par le programme seul (JSON-LD, microdata, fiche) ou par l'IA. */
  reader: "JSON_LD" | "MICRODATA" | "IA";
  /** Une recette ; sinon plusieurs ([choices]) ou aucune ([refused]). */
  recipe?: RecipeCheck;
  /** Recettes proposées dans le menu, puis attendues une fois cochées. */
  choices?: readonly (RecipeCheck & { url?: string })[];
  /** Page sans recette : code d'erreur attendu. */
  refused?: string;
}

const G = /^(g|grammes?)$/i;
const CL = /^cl$/i;
const TBSP = /^(tbsp|c(uill?[eè]?r?e?s?)?\.? ?à ?s.*|cs|tablespoons?)$/i;
const TSP = /^(tsp|c(uill?[eè]?r?e?s?)?\.? ?à ?c.*|cc|teaspoons?)$/i;
const CUP = /^cups?$/i;
const CLOVE = /^gousses?$/i;
const PINCH = /^pinc[ée]es?$/i;
const PACKET = /^sachets?$/i;

/** Habillage d'un vrai site : menu, bandeau, publicité, recettes à lire aussi, commentaires chiffrés. */
function site(body: string, head = "", lang = "fr"): string {
  return `<!DOCTYPE html>
<html lang="${lang}"><head><meta charset="utf-8"><title>Une page du site</title>
<style>.pub{display:none} li:before{content:"3 "}</style><script>window.dataLayer=[{"prix":12}];</script>${head}</head>
<body><header><a href="/">Accueil</a><nav><ul><li><a href="/entrees">Entrées</a></li><li><a href="/plats">Plats</a></li>
<li><a href="/desserts">Desserts</a></li></ul></nav></header>
<main>${body}</main>
<aside><h4>À lire aussi</h4><ul><li><a href="/recettes/soupe-au-pistou">Soupe au pistou de Provence</a></li>
<li><a href="/recettes/gratin-de-blettes">Gratin de blettes au comté</a></li></ul></aside>
<section id="comments"><h4>2 commentaires</h4><p>Lucie, le 12 mars : délicieux, j'ai mis 5 pincées de cannelle en plus !</p></section>
<footer><p>© 2026 – Contact – 75 012 Paris</p><script>var suivi = 1;</script></footer></body></html>`;
}

const ld = (data: unknown) => `<script type="application/ld+json">${JSON.stringify(data)}</script>`;
const step = (text: string) => ({ "@type": "HowToStep", text });

// --- 1. Fiches décrites pour les moteurs de recherche ---

const GRATIN: RecipeCheck = {
  title: /^Gratin dauphinois$/, servings: 6, prep: 20, cook: 75, total: 95, steps: [3, 3], ing: [
    [1.2, /^kg$/i, /pommes? de terre/], [50, CL, /crème/], [25, CL, /lait/], [2, CLOVE, /ail/], [20, G, /beurre/],
    [1, PINCH, /muscade/], [null, null, /sel et poivre/i],
  ],
};
const GRATIN_LD = {
  "@context": "https://schema.org", "@type": "Recipe", name: "Gratin dauphinois", recipeYield: "6 personnes",
  prepTime: "PT20M", cookTime: "PT1H15M", totalTime: "PT1H35M", author: { "@type": "Person", name: "Camille" },
  image: ["https://exemple.fr/gratin.jpg"], keywords: "gratin, pomme de terre",
  recipeIngredient: [
    "1,2 kg de pommes de terre", "50 cl de crème liquide", "25 cl de lait", "2 gousses d'ail", "20 g de beurre",
    "1 pincée de muscade", "Sel et poivre",
  ],
  recipeInstructions: [
    step("Éplucher et trancher finement les pommes de terre."), step("Frotter le plat avec l'ail, beurrer, ranger les pommes de terre."),
    step("Verser la crème et le lait, enfourner 1 h 15 à 160 °C."),
  ],
};

const NAVARIN: RecipeCheck = {
  title: /^Navarin d['’]agneau à l['’]ancienne$/, servings: 4, steps: [4, 4], ing: [
    [800, G, /épaule d['’]agneau/], [0.5, null, /botte|navets/], [1.5, TBSP, /huile d'olive/], [20, G, /beurre & farine/],
  ],
};

const FINANCIERS: RecipeCheck = {
  title: /^Financiers/, servings: 12, steps: [3, 3], ing: [
    [100, G, /beurre/], [4, null, /blancs? d'œufs?/], [120, G, /sucre glace/], [50, G, /poudre d'amandes/],
  ],
};

const RISOTTO: RecipeCheck = {
  title: /^Risotto aux cèpes$/, servings: 4, prep: 10, cook: 25, steps: [3, 3], ing: [
    [320, G, /riz/], [250, G, /cèpes/], [1, /^l$/i, /bouillon/], [10, CL, /vin blanc/], [60, G, /parmesan/],
  ],
};

// --- 2. Fiches d'extensions WordPress, page à plusieurs recettes ---

const wprm = (title: string, servings: number, ing: [string, string, string][], steps: string[]) => `
<div class="wprm-recipe-container"><h2 class="wprm-recipe-name">${title}</h2>
<div>Pour <span class="wprm-recipe-servings">${servings}</span> personnes</div>
<h3 class="wprm-recipe-header">Ingrédients</h3><ul>${
  ing.map(([q, u, n]) =>
    `<li class="wprm-recipe-ingredient"><span class="wprm-checkbox">▢</span>
     <span class="wprm-recipe-ingredient-amount">${q}</span>&#32;<span class="wprm-recipe-ingredient-unit">${u}</span>
     <span class="wprm-recipe-ingredient-name">${n}</span></li>`
  ).join("")
}</ul><h3>Préparation</h3><ul>${
  steps.map((s) => `<li class="wprm-recipe-instruction"><div class="wprm-recipe-instruction-text">${s}</div></li>`).join("")
}</ul></div>`;

const create = (kind: "tasty" | "mv", title: string, servings: string, ing: string[], steps: string[]) => {
  const c = kind === "tasty"
    ? { card: "tasty-recipes", title: "tasty-recipes-title", ing: "tasty-recipes-ingredients", step: "tasty-recipes-instructions", y: "tasty-recipes-yield" }
    : { card: "mv-create-card", title: "mv-create-title", ing: "mv-create-ingredients", step: "mv-create-instructions", y: "mv-create-yield" };
  const li = (lines: string[]) => lines.map((l) => `<li>${l}</li>`).join("");
  return `<div class="${c.card}"><h2 class="${c.title}">${title}</h2><span class="${c.y}">${servings}</span>
<div class="${c.ing}"><ul>${li(ing)}</ul></div><div class="${c.step}"><ol>${li(steps)}</ol></div></div>`;
};

const TZATZIKI: RecipeCheck = {
  title: /^Tzatziki$/, servings: 4, steps: [2, 2], ing: [[1, null, /concombre/], [250, G, /yaourt grec/], [1, CLOVE, /ail/]],
};
const PITA: RecipeCheck = {
  title: /^Pains pita$/, servings: 8, steps: [2, 2], ing: [[500, G, /farine/], [30, CL, /eau tiède/], [1, PACKET, /levure/]],
};

// --- 3. Pages sans fiche, lues par l'IA : [écrit] = texte de la quantité, sur la ligne du nom ---

const CANARD: RecipeCheck = {
  title: /cuisses de canard/i, servings: 4, steps: [3, 8], ing: [
    [4, null, /cuisses? de canard/, "4"], [3, null, /oranges?/, "3"], [2, TBSP, /porto/, "2 cuil. à soupe"], [40, G, /sucre/, "40 g"],
    [5, CL, /vinaigre/, "5 cl"], [null, null, /sel et poivre/],
  ],
};
const TARTE: RecipeCheck = {
  title: /tarte aux poireaux/i, servings: 6, steps: [3, 7], ing: [
    [1, null, /pâte brisée/, "1"], [4, null, /poireaux/, "4"], [3, null, /œufs/, "3"], [20, CL, /crème/, "20 cl"],
    [80, G, /comté/, "80 g"],
  ],
};
const COOKIES: RecipeCheck = {
  title: /cookies/i, servings: 15, cook: 12, steps: [3, 7], ing: [
    [125, G, /beurre/, "125 g"], [100, G, /sucre roux/, "100 g"], [1, null, /œuf/, "1"], [200, G, /farine/, "200 g"],
    [1, PACKET, /levure/, "1 sachet"], [150, G, /chocolat/, "150 g"],
  ],
};
const CHILI: RecipeCheck = {
  title: /chili/i, servings: 6, steps: [3, 7], ing: [
    [1, /^(lb|pound)s?$/i, /beef/, "1 pound"], [2, CUP, /kidney beans/, "2 cups"], [1.5, CUP, /tomato/, "1 1/2 cups"],
    [2, TBSP, /chili powder/, "2 tablespoons"], [0.5, TSP, /salt/, "½ teaspoon"],
  ],
};
const PAD_THAI: RecipeCheck = {
  title: /pad tha[iï]/i, servings: 2, steps: [3, 7], ing: [
    [200, G, /nouilles de riz/, "200 g"], [2, null, /œufs/, "2"], [12, null, /crevettes/, "12"], [3, TBSP, /nuoc-mâm/, "3 cuillères à soupe"],
    [50, G, /cacahuètes/, "50 g"],
  ],
};

const STEPS_CANARD = `<h3>Explications:</h3><p>Préchauffer le four à 180°C.</p><p>Saler et poivrer les cuisses, les cuire 1 heure.</p>
<p>Presser les fruits, faire un caramel, déglacer.</p><p>Napper et servir.</p>`;
const STEPS_TARTE = `<h2>Préparation</h2><ol><li>Faire fondre les légumes émincés 15 minutes.</li><li>Battre l'appareil.</li>
<li>Garnir le fond, enfourner 35 minutes à 180 °C.</li></ol>`;

const latin1 = (text: string) => Uint8Array.from(text, (c) => {
  const code = c.codePointAt(0)!;
  return code < 256 ? code : c === "œ" ? 0x9c : c === "–" ? 0x96 : c === "’" ? 0x92 : 0x3f;
});

const youtube = (title: string, description: string, captions: string | null) =>
  `<html><head><title>${title} - YouTube</title><meta property="og:title" content="${title}"><meta property="og:description" content="${description.slice(0, 60)}…">
</head><body><script>var ytInitialPlayerResponse = ${
    JSON.stringify({
      videoDetails: { title, shortDescription: description },
      captions: captions
        ? { playerCaptionsTracklistRenderer: { captionTracks: [{ baseUrl: captions, languageCode: "fr", kind: "asr" }] } }
        : undefined,
    })
  };</script></body></html>`;

const CAPTIONS = "https://www.youtube.com/api/timedtext?v=abc&lang=fr";

export const PAGES: readonly PageCase[] = [
  // --- Lues par le programme seul ---
  {
    id: "jsonld", what: "fiche JSON-LD classique", url: "https://exemple.fr/gratin", reader: "JSON_LD",
    html: site("<h1>Gratin dauphinois</h1>", ld(GRATIN_LD)), recipe: GRATIN,
  },
  {
    id: "jsonld-graph-entites", what: "JSON-LD de WordPress : @graph, sections, entités HTML et balises dans les textes",
    url: "https://exemple.fr/navarin", reader: "JSON_LD",
    html: site("<h1>Navarin</h1>", ld({
      "@context": "https://schema.org", "@graph": [{ "@type": "WebPage", name: "Blog" }, {
        "@type": ["Recipe", "NewsArticle"], name: "Navarin d&rsquo;agneau &agrave; l&#039;ancienne", recipeYield: ["4", "4 personnes"],
        recipeIngredient: [
          "800&nbsp;g d&#8217;&eacute;paule d&#8217;agneau", "&frac12; botte de navets", "1 &frac12; c. &agrave; soupe d&#x27;huile d'olive",
          "20 g de beurre &amp; farine",
        ],
        recipeInstructions: [
          { "@type": "HowToSection", name: "Viande", itemListElement: [step("<p>Couper l&#039;agneau.</p>"), step("Le dorer 10&nbsp;minutes.")] },
          { "@type": "HowToSection", name: "L&eacute;gumes", itemListElement: [step("Ajouter les navets."), step("Mijoter 1 h.")] },
        ],
      }],
    })), recipe: NAVARIN,
  },
  {
    id: "jsonld-casse", what: "JSON-LD invalide (retours à la ligne et tabulations dans les textes), étapes en un seul bloc",
    url: "https://exemple.fr/financiers", reader: "JSON_LD",
    html: site("<h1>Financiers</h1>", `<script type="application/ld+json">
{ "@context": "https://schema.org", "@type": "Recipe", "name": "Financiers", "recipeYield": 12,
  "description": "Des petits gâteaux
	moelleux.",
  "recipeIngredient": ["100 g de beurre", "4 blancs d'œufs", "120 g de sucre glace", "50 g de poudre d'amandes"],
  "recipeInstructions": "Faire un beurre noisette.
Mélanger les poudres et les blancs.
Ajouter le beurre, cuire 12 minutes." }</script>`), recipe: FINANCIERS,
  },
  {
    id: "jsonld-quantite-apres", what: "JSON-LD où la quantité suit le nom (« oranges – 3 »)", url: "https://exemple.fr/canard-fiche",
    reader: "JSON_LD",
    html: site("<h1>Cuisses de canard</h1>", ld({
      "@type": "Recipe", name: "Cuisses de canard à l'orange", recipeYield: "4",
      recipeIngredient: ["cuisses de canard – 4", "oranges – 3", "porto – 2 cuil. à soupe", "sucre : 40 g", "vinaigre - 5 cl", "sel et poivre –"],
      recipeInstructions: ["Préchauffer.", "Rôtir 1 heure.", "Napper."],
    })), recipe: CANARD,
  },
  {
    id: "microdata", what: "fiche en microdata, étapes en liste", url: "https://exemple.fr/risotto", reader: "MICRODATA",
    html: site(`<div itemscope itemtype="https://schema.org/Recipe"><span itemprop="author" itemscope itemtype="https://schema.org/Person">
<span itemprop="name">Chef Paul</span></span><h1 itemprop="name">Risotto aux cèpes</h1>
<span itemprop="recipeYield">4 personnes</span><meta itemprop="prepTime" content="PT10M"><time itemprop="cookTime" datetime="PT25M">25 min</time>
<ul><li itemprop="recipeIngredient">320 g de riz arborio</li><li itemprop="recipeIngredient"><b>250 g</b>
 de cèpes</li><li itemprop="recipeIngredient">1 l de bouillon</li><li itemprop="recipeIngredient">10 cl de vin blanc</li>
<li itemprop="recipeIngredient">60 g de parmesan</li></ul>
<div itemprop="recipeInstructions"><ol><li>Nacrer le riz.</li><li>Mouiller louche par louche pendant 18 minutes.</li><li>Lier au parmesan.</li></ol></div></div>`),
    recipe: RISOTTO,
  },
  {
    id: "fiches-plusieurs", what: "trois fiches WordPress, une seule décrite en JSON-LD", url: "https://exemple.fr/repas-grec", reader: "JSON_LD",
    html: site(
      wprm("Tzatziki", 4, [["1", "", "concombre"], ["250", "g", "yaourt grec"], ["1", "gousse", "ail"]], ["Râper.", "Mélanger."]) +
        create("tasty", "Pains pita", "8 pains", ["500 g de farine", "30 cl d&rsquo;eau tiède", "1 sachet de levure"], ["Pétrir.", "Cuire 5 minutes."]) +
        create("mv", "Houmous", "6", ["400 g de pois chiches", "2 c. à soupe de tahini"], ["Mixer.", "Servir."]),
      ld({ "@type": "Recipe", name: "Tzatziki", recipeYield: "4", recipeIngredient: ["1 concombre", "250 g de yaourt grec", "1 gousse d'ail"], recipeInstructions: [step("Râper."), step("Mélanger.")] }),
    ),
    choices: [TZATZIKI, PITA, {
      title: /^Houmous$/, servings: 6, steps: [2, 2], ing: [[400, G, /pois chiches/], [2, TBSP, /tahini/]],
    }],
  },
  // --- Lues par l'IA ---
  {
    id: "nom-puis-quantite", what: "liste « nom – quantité » (cuisses de canard à l'orange, signalé le 2026-12-22)",
    url: "https://exemple.fr/canard", reader: "IA",
    html: site(`<h1>Cuisses de canard à l'orange</h1><p>Personnes : 4</p><h3>Ingrédients:</h3><ul>
<li><span>cuisses de canard</span> – <span>4</span></li><li><span>oranges</span> –
 <span>3</span></li><li><span>porto</span> – <span>2 cuil. à soupe</span></li><li><span>sucre</span> – <span>40 g</span></li>
<li><span>vinaigre</span> – <span>5 cl</span></li><li><span>sel et poivre du moulin</span> – <span></span></li></ul>${STEPS_CANARD}`),
    recipe: CANARD,
  },
  {
    id: "quantite-puis-nom", what: "liste ordinaire, sans fiche", url: "https://exemple.fr/tarte", reader: "IA",
    html: site(`<h1>Tarte aux poireaux</h1><p>Pour 6 personnes</p><h2>Ingrédients</h2><ul><li>1 pâte brisée</li><li>4 poireaux</li>
<li>3 œufs</li><li>20 cl de crème</li><li>80 g de comté râpé</li></ul>${STEPS_TARTE}`), recipe: TARTE,
  },
  {
    id: "blocs-sans-puces", what: "grille en <div> : la quantité et le nom dans deux blocs, sans liste",
    url: "https://exemple.fr/tarte-grille", reader: "IA",
    html: site(`<h1>Tarte aux poireaux</h1><p>6 personnes</p><h2>Ingrédients</h2><div class="grid">${
      [["1", "pâte brisée"], ["4", "poireaux"], ["3", "œufs"], ["20 cl", "crème"], ["80 g", "comté râpé"]]
        .map(([q, n]) => `<div class="card"><img src="/i.png" alt=""><div class="qty">${q}</div><div class="name">${n}</div></div>`).join("\n")
    }</div>${STEPS_TARTE}`), recipe: TARTE,
  },
  {
    id: "blocs-nom-dabord", what: "grille en <div>, nom puis quantité", url: "https://exemple.fr/canard-grille", reader: "IA",
    html: site(`<h1>Cuisses de canard à l'orange</h1><p>4 personnes</p><h3>Ingrédients</h3><div>${
      [["cuisses de canard", "4"], ["oranges", "3"], ["porto", "2 cuil. à soupe"], ["sucre", "40 g"], ["vinaigre", "5 cl"], ["sel et poivre", ""]]
        .map(([n, q]) => `<div class="row"><p class="name">${n}</p><p class="qty">${q}</p></div>`).join("")
    }</div>${STEPS_CANARD}`), recipe: CANARD,
  },
  {
    id: "tableau", what: "ingrédients dans un tableau avec en-tête", url: "https://exemple.fr/canard-tableau", reader: "IA",
    html: site(`<h1>Cuisses de canard à l'orange</h1><p>4 personnes</p><table><thead><tr><th>Ingrédient</th><th>Quantité</th></tr></thead><tbody>
<tr><td>cuisses de canard</td><td>4</td></tr><tr><td><p>oranges</p></td><td><p>3</p></td></tr><tr><td>porto</td><td>2 cuil. à soupe</td></tr>
<tr><td>sucre</td><td>40 g</td></tr><tr><td>vinaigre</td><td>5 cl</td></tr><tr><td>sel et poivre</td><td></td></tr></tbody></table>${STEPS_CANARD}`),
    recipe: CANARD,
  },
  {
    id: "definitions", what: "liste de définitions <dl>", url: "https://exemple.fr/tarte-dl", reader: "IA",
    html: site(`<h1>Tarte aux poireaux</h1><p>6 personnes</p><h2>Ingrédients</h2><dl><dt>pâte brisée</dt><dd>1</dd><dt>poireaux</dt><dd>4</dd>
<dt>œufs</dt><dd>3</dd><dt>crème</dt><dd>20 cl</dd><dt>comté râpé</dt><dd>80 g</dd></dl>${STEPS_TARTE}`), recipe: TARTE,
  },
  {
    id: "paragraphe-br", what: "ingrédients séparés par des <br>, entités HTML, vieux blog en windows-1252",
    url: "https://exemple.fr/cookies", reader: "IA", contentType: "text/html; charset=iso-8859-1",
    html: latin1(site(`<h1>Cookies de mémé</h1><p>Pour 15 cookies – cuisson : 12 minutes</p><p><b>Ingrédients :</b><br>
125&nbsp;g de beurre mou<br/>100 g de sucre roux<br>1 œuf<br>200 g de farine<br>1 sachet de levure<br>150 g de chocolat noir</p>
<p>Mélanger le beurre et le sucre.<br>Ajouter le reste.<br>Former des boules.<br>Cuire à 180&deg;C.</p>`).replace(' charset="utf-8"', "")),
    recipe: COOKIES,
  },
  {
    id: "charset-meta", what: "encodage annoncé seulement dans la page (<meta charset>)", url: "https://exemple.fr/tarte-latin", reader: "IA",
    contentType: "text/html",
    html: latin1(site(`<h1>Tarte aux poireaux</h1><p>Pour 6 personnes</p><h2>Ingrédients</h2><ul><li>1 pâte brisée</li><li>4 poireaux</li>
<li>3 œufs</li><li>20 cl de crème</li><li>80 g de comté râpé</li></ul>${STEPS_TARTE}`).replace('charset="utf-8"', 'charset="windows-1252"')),
    recipe: TARTE,
  },
  {
    id: "notes-json-ld", what: "fiche JSON-LD avec conseils parmi les étapes, rubrique « Astuces du chef » dans la page", reader: "JSON_LD",
    url: "https://exemple.fr/clafoutis",
    html: site(
      `<h1>Clafoutis aux abricots</h1><p>Un dessert de grand-mère.</p><h3>Astuces du chef</h3>
<ul><li>Gardez la peau des abricots, elle tient les fruits.</li><li>Se conserve 2 jours au frais.</li></ul>
<h3>Nos autres desserts</h3><p><a href="/flan">Flan à la vanille</a></p>`,
      ld({
        "@context": "https://schema.org", "@type": "Recipe", name: "Clafoutis aux abricots", recipeYield: "6",
        recipeIngredient: ["600 g d'abricots", "4 œufs", "100 g de sucre", "30 cl de lait"],
        recipeInstructions: [
          step("Ranger les abricots dans un plat beurré."), step("Fouetter les œufs, le sucre et le lait, puis verser."),
          step("Astuce : un peu de fleur d'oranger parfume la pâte."), { "@type": "HowToTip", text: "Servir tiède." },
          step("Cuire 40 minutes à 180 °C."),
        ],
      }),
    ),
    recipe: {
      title: /^Clafoutis aux abricots$/, servings: 6, steps: [3, 3],
      ing: [[600, G, /abricots/], [4, null, /œufs/], [100, G, /sucre/], [30, CL, /lait/]],
      notes: [/fleur d'oranger/, /Servir tiède/, /peau des abricots/, /2 jours au frais/],
    },
  },
  {
    id: "notes-wprm", what: "fiche WP Recipe Maker avec son cadre « Notes »", reader: "JSON_LD", url: "https://exemple.fr/houmous",
    html: site(
      wprm("Houmous", 4, [["400", "g", "pois chiches"], ["2", "c. à soupe", "tahini"], ["1", "gousse", "ail"]], [
        "Égoutter les pois chiches.", "Mixer le tout jusqu'à obtenir une crème.",
      ]).replace(/<\/div>$/, `<div class="wprm-recipe-notes-container"><h3>Notes</h3><div class="wprm-recipe-notes">
<span>Pour un houmous plus léger, ajoutez un glaçon en mixant.</span><br><span>Conservation : 4 jours au réfrigérateur.</span></div></div></div>`),
      ld({
        "@context": "https://schema.org", "@type": "Recipe", name: "Houmous", recipeYield: "4",
        recipeIngredient: ["400 g de pois chiches", "2 c. à soupe de tahini", "1 gousse d'ail"],
        recipeInstructions: [step("Égoutter les pois chiches."), step("Mixer le tout jusqu'à obtenir une crème.")],
      }),
    ),
    recipe: {
      title: /^Houmous$/, servings: 4, steps: [2, 2], ing: [[400, G, /pois chiches/], [2, TBSP, /tahini/], [1, CLOVE, /ail/]],
      notes: [/glaçon en mixant/, /^Conservation : 4 jours/m],
    },
  },
  {
    id: "notes-ia", what: "article sans fiche : conseil au milieu des étapes, variante et conservation à la fin", reader: "IA",
    url: "https://exemple.fr/granola",
    html: site(`<h1>Granola aux noisettes</h1><p>Pour 8 bols</p><h2>Ingrédients</h2>
<p>300 g de flocons d'avoine<br>100 g de noisettes<br>80 g de miel<br>5 cl d'huile de coco</p><h2>Préparation</h2>
<p>Mélangez les flocons et les noisettes.</p><p>Faites fondre le miel avec l'huile et versez sur les flocons.</p>
<p>Mon conseil : ne tassez surtout pas le mélange, il serait compact.</p><p>Étalez et enfournez 25 minutes à 150 °C.</p>
<h2>Variantes et conservation</h2><p>Remplacez les noisettes par des amandes si vous préférez.</p>
<p>Le granola se garde trois semaines dans un bocal fermé.</p>`),
    recipe: {
      title: /granola/i, servings: 8, steps: [3, 5],
      ing: [[300, G, /flocons/, "300"], [100, G, /noisettes/, "100"], [80, G, /miel/, "80"], [5, CL, /huile de coco/, "5"]],
      notes: [/tass/i, /amandes/i, /trois semaines|3 semaines/i],
    },
  },
  {
    id: "cases-a-cocher", what: "cases à cocher, boutons de portions, groupes d'ingrédients", url: "https://exemple.fr/pad-thai", reader: "IA",
    html: site(`<h1>Pad thaï aux crevettes</h1><div><button>1x</button><button>2x</button><button>3x</button> 2 personnes</div>
<h3>Ingrédients</h3><h4>Pour le wok</h4><ul>
<li><label><input type="checkbox"><span>200 g</span> <span>nouilles de riz</span></label></li>
<li><label><input type="checkbox"><span>2</span> <span>œufs</span></label></li>
<li><label><input type="checkbox"><span>12</span> <span>crevettes</span></label></li></ul><h4>Pour la sauce</h4><ul>
<li><label><input type="checkbox"><span>3 cuillères à soupe</span> <span>nuoc-mâm</span></label></li>
<li><label><input type="checkbox"><span>50 g</span> <span>cacahuètes</span></label></li></ul>
<h3>Préparation</h3><ol><li>Tremper les nouilles 20 minutes.</li><li>Saisir les crevettes.</li><li>Mélanger avec la sauce.</li></ol>`),
    recipe: PAD_THAI,
  },
  {
    id: "anglais", what: "page en anglais, mesures américaines, fractions", url: "https://example.com/chili", reader: "IA", locale: "en",
    html: site(`<h1>Weeknight Chili</h1><p>Serves 6</p><h2>Ingredients</h2><ul><li>1 pound ground beef</li><li>2 cups kidney beans</li>
<li>1 1/2 cups tomato sauce</li><li>2 tablespoons chili powder</li><li>&frac12; teaspoon salt</li></ul><h2>Directions</h2>
<ol><li>Brown the meat.</li><li>Stir in everything else.</li><li>Simmer for 40 minutes.</li></ol>`, "", "en"), recipe: CHILI,
  },
  {
    id: "legende-reseau", what: "légende d'un réseau social (og:description)", url: "https://www.instagram.com/p/abc/", reader: "IA",
    html: `<html><head><meta property="og:title" content="camille sur Instagram"><meta property="og:description" content="Cookies ultra moelleux 🍪 (15 pièces)
125 g de beurre
100 g de sucre roux
1 œuf
200 g de farine
1 sachet de levure
150 g de chocolat
On mélange le beurre et le sucre, on ajoute le reste, on forme des boules et on enfourne 12 min à 180°C ! #cookies"></head><body></body></html>`,
    recipe: COOKIES,
  },
  {
    id: "youtube", what: "vidéo YouTube : description puis transcription automatique", url: "https://www.youtube.com/watch?v=abc", reader: "IA",
    html: youtube("Tarte aux poireaux facile", "Ma tarte aux poireaux pour 6 personnes !\n\nINGRÉDIENTS\n1 pâte brisée\n4 poireaux\n3 œufs\n20 cl de crème\n80 g de comté\n\nMusique : Artlist", CAPTIONS),
    extra: {
      [CAPTIONS]: `<transcript><text start="0">alors on fait fondre les légumes</text><text start="4">pendant 15 minutes &amp;amp; on bat l&amp;#39;appareil</text>
<text start="9">on garnit et on enfourne 35 minutes à 180</text></transcript>`,
    },
    recipe: TARTE,
  },
  {
    id: "liste-de-liens", what: "page « nos recettes » décrite en ItemList", url: "https://exemple.fr/recettes/noel", reader: "JSON_LD",
    html: site("<h1>Nos recettes de Noël</h1>", ld({
      "@type": "ItemList", itemListElement: [
        { "@type": "ListItem", position: 1, url: "https://exemple.fr/recettes/buche-au-citron", name: "B&ucirc;che au citron" },
        { "@type": "ListItem", position: 2, url: "https://exemple.fr/recettes/chapon-farci_4512.html" },
      ],
    })),
    choices: [
      { title: /^Bûche au citron$/, url: "https://exemple.fr/recettes/buche-au-citron", steps: [0, 0], ing: [] },
      { title: /^Chapon farci$/, url: "https://exemple.fr/recettes/chapon-farci_4512.html", steps: [0, 0], ing: [] },
    ],
  },
  {
    id: "deux-recettes-texte", what: "article avec deux recettes, sans fiche", url: "https://exemple.fr/deux-soupes", reader: "IA",
    html: site(`<h1>Deux soupes pour l'hiver</h1><h2>Velouté de potiron</h2><h3>Ingrédients</h3><ul><li>1 kg de potiron</li><li>1 oignon</li>
<li>10 cl de crème</li></ul><p>Cuire 25 minutes puis mixer.</p><h2>Soupe à l'oignon</h2><h3>Ingrédients</h3><ul><li>6 oignons jaunes</li>
<li>50 g de beurre</li><li>1 l de bouillon</li></ul><p>Colorer 30 minutes, mouiller, gratiner.</p>`),
    choices: [
      { title: /velouté de potiron/i, steps: [1, 4], ing: [[1, /^kg$/i, /potiron/, "1 kg"], [1, null, /oignon(?!s)/, "1"], [10, CL, /crème/, "10 cl"]] },
      { title: /soupe à l'oignon/i, steps: [1, 4], ing: [[6, null, /oignons jaunes/, "6"], [50, G, /beurre/, "50 g"], [1, /^l$/i, /bouillon/, "1 l"]] },
    ],
  },
  {
    id: "sans-recette", what: "article de voyage, aucune recette", url: "https://exemple.fr/voyage", reader: "IA", refused: "NO_RECIPE_FOUND",
    html: site("<h1>Trois jours à Lisbonne</h1><p>Nous avons visité 4 quartiers et mangé 12 pastéis de nata. Le tram 28 coûte 3 euros.</p>"),
  },
  {
    id: "avis-restaurant", what: "avis qui cite des plats, aucune recette", url: "https://exemple.fr/avis", reader: "IA", refused: "NO_RECIPE_FOUND",
    html: site("<h1>Chez Lucette, notre avis</h1><p>Nous avons partagé 2 entrées, un risotto aux cèpes à 18 euros et une tarte au citron meringuée. Comptez 45 minutes d'attente le samedi.</p>"),
  },
  {
    id: "fiche-produit", what: "ustensile en vente, aucune recette", url: "https://exemple.fr/cocotte", reader: "IA", refused: "NO_RECIPE_FOUND",
    html: site("<h1>Cocotte en fonte 24 cm</h1><ul><li>Contenance : 4 litres</li><li>Poids : 3 kg</li><li>Four : 250 °C au plus</li></ul><p>Idéale pour un bœuf bourguignon ou un pain maison. Avant le premier usage, lavez-la, séchez-la puis huilez-la.</p>"),
  },
];
