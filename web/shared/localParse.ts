// Analyse locale d'un texte de recette, sans IA ni réseau : portage de LocalRecipeTextParser
// (shared/.../normalization/LocalRecipeTextParser.kt) et d'AutoTags, mêmes règles et mêmes cas de test.
// Sert au site (W10) quand `parse-recipe` est injoignable (IA indisponible, quota, réseau) : la recette
// est proposée « analysée sans IA », à vérifier, avec « Améliorer avec l'IA » pour relancer l'IA.
import { lowerNoAccents } from "./ingredients.ts";
import { parseQuantity } from "./quantity.ts";

export const LOCAL_CONFIDENCE = 0.4;

export interface LocalIngredient {
  name: string;
  quantity: null;
  unit: null;
  note: null;
  group: string | null;
}

/** Même forme que la réponse de `parse-recipe` (ParsedRecipe du site). */
export interface LocalRecipe {
  title: string | null;
  description: string | null;
  /** Conseils, astuces, variantes, conservation : une ligne par note, jamais une étape. */
  notes: string | null;
  servings: number | null;
  prep_time: number | null;
  cook_time: number | null;
  total_time: number | null;
  cuisine: string | null;
  source_url: string | null;
  source_name: null;
  language: string | null;
  tags: string[];
  ingredients: LocalIngredient[];
  steps: { order: number; text: string; timer_seconds: null }[];
}

export interface LocalAnalysis {
  recipe: LocalRecipe;
  /** Assez structuré pour se passer de l'IA. */
  complete: boolean;
}

const MAX_TITLE = 200;
const MAX_INGREDIENT_LINE = 120;
const MAX_HEADING = 40;
const MAX_META_LINE = 80;
const MAX_STEP_HEADER = 60;
const MAX_MINUTES = 10_080;
const MAX_SERVINGS = 100;
const MAX_WORD_QUANTITY_LINE = 40;
const MIN_ACTION_STEP = 25;
const SPLIT_BLOCK_MIN = 250;
const SPLIT_MIN_SENTENCES = 3;
const SHORT_SENTENCE = 25;
const QUICK_MINUTES = 30;
const MIN_LANGUAGE_HITS = 3;
const LANGUAGE_MARGIN = 1.5;
const MIN_SHOUTED_TITLE = 4;
const MAX_UI_LINE = 60;

const GOOD_TITLE = 100;
const GOOD_MIN_INGREDIENTS = 2;
const GOOD_MAX_INGREDIENTS = 60;
const GOOD_MAX_STEPS = 40;
const GOOD_MAX_STEP = 1_200;

type Section = "INTRO" | "DESCRIPTION" | "INGREDIENTS" | "STEPS" | "NOTES" | "IGNORED";

const HEADINGS = new Map<string, Section>();
for (
  const k of [
    "ingredients", "ingredient", "liste des ingredients", "il vous faut", "what you need", "you will need",
    "les ingredients", "ingredients necessaires", "pour la recette", "ce qu'il vous faut", "ingredient list",
  ]
) HEADINGS.set(k, "INGREDIENTS");
for (
  const k of [
    "preparation", "instructions", "instruction", "etapes", "etape", "methode", "method", "directions",
    "deroulement", "steps", "procedure", "realisation", "la recette", "la preparation", "les etapes",
    "marche a suivre", "comment faire", "progression", "how to make", "how to make it", "how to",
    "method of preparation", "cooking instructions",
  ]
) HEADINGS.set(k, "STEPS");
for (const k of ["description", "a propos", "about", "introduction", "intro"]) HEADINGS.set(k, "DESCRIPTION");
/** Rubriques de notes dont l'intitulé n'apprend rien ; les autres (« Conservation ») le gardent. */
const PLAIN_NOTES = new Set([
  "notes", "note", "conseils", "conseil", "astuces", "astuce", "tips", "tip", "remarques", "remarque", "nota bene", "nb",
  "notes de la recette", "notes de recette", "recipe notes", "recipe tips", "cook's notes", "chef's tips", "chef's notes",
  "conseil du chef", "conseils du chef", "le conseil du chef", "astuce du chef", "astuces du chef", "l'astuce du chef",
  "l'astuce", "trucs et astuces", "conseils et astuces", "astuces et conseils", "notes et conseils", "notes et astuces",
  "petits conseils", "petites astuces", "mes conseils", "mes astuces", "nos conseils", "nos astuces", "bon a savoir",
  "le petit plus", "tips and tricks", "expert tips",
]);
for (const k of PLAIN_NOTES) HEADINGS.set(k, "NOTES");
for (const k of ["conservation", "variante", "variantes", "variations", "storage", "how to store"]) HEADINGS.set(k, "NOTES");
for (
  const k of [
    "nutrition", "valeurs nutritionnelles", "informations nutritionnelles", "nutrition facts", "equipement", "equipment",
    "materiel", "ustensiles", "commentaires", "commentaire", "comments", "avis", "reviews", "produits sur amazon", "liens",
  ]
) HEADINGS.set(k, "IGNORED");

// Expressions de LocalRecipeTextParser. `find` = exec (première occurrence), `matches` = toute la chaîne.
const BULLET = /^(?:[-–—•*·▪●]+|\d{1,2}\s*[.)]|(?:etape|étape|step)\s*\d{1,2}\s*[:.)-]?)\s*/iu;
const NUMBERED = /^(?:\d{1,2}\s*[.)]|(?:etape|étape|step)\s*\d{1,2})/iu;
const MARKDOWN = /^[#>*_\s]+|[*_]+$/gu;
const KEY_VALUE = /^([^:]{2,30}):\s*(.+)$/u;
const NUMBER = /\d{1,3}/u;
const DURATION_SRC = String.raw`(\d{1,3})\s*(?:h|heures?|hours?|hrs?)\s*(\d{1,2})?|(\d{1,4})\s*(?:min|minutes?|mn)`;
const DURATION = new RegExp(DURATION_SRC, "iu");
const INLINE_DESCRIPTION = /^(?:description|résumé|resume|summary|à propos|a propos)\s*:\s*(.+)$/iu;
/** « Astuce : … », « Conseil du chef : … », « NB : … » sur une ligne, où qu'elle soit dans la recette. */
const INLINE_NOTE = new RegExp(
  String.raw`^(?:notes?|n\.?b\.?|nota(?: bene)?|remarques?|` +
    String.raw`(?:petite?s?\s|mes\s|mon\s|notre\s|nos\s|les?\s|la\s|l['’])*(?:conseils?|astuces?)` +
    String.raw`(?:\s(?:du|de|des)\s[\p{L}\s'’]{1,25})?|` +
    String.raw`(?:chef['’]?s?\s|cook['’]?s?\s|recipe\s|pro\s)?(?:tips?|notes?)|bon à savoir|` +
    String.raw`variantes?|variations?|conservation|storage)\s*:[\s*_]*(.+)$`,
  "iu",
);
/** L'intitulé fait partie de la note : « Conservation : 3 jours au frais ». */
const KEPT_LABEL = /^(?:variant|variation|conservation|storage)/iu;
/** « Note : 4,5/5 » : la note des internautes, pas un conseil. */
const RATING = /^\d(?:[.,]\d+)?\s*(?:\/|sur\b|étoile|star|★|\(|$)/iu;
const NOTE_BULLET = /^(?:[-–—•*·▪●]+|\d{1,2}\s*[.)](?=\s))\s*/u;
/** Dans les notes, seules ces métadonnées sont lues : « Pour 8 personnes, doubler » est un conseil. */
const META_IN_NOTES = /^(?:source|url|lien|tags|cat[ée]gor(?:ies?|y)|mots-cl[ée]s)\s*:/iu;
const LEADING_NUMBER = /^(\d{1,2})\s*[.)]/u;
const SERVINGS_PHRASE = /^(?:pour|serves|recette pour|makes|yields?)\s+(\d{1,3})\b/iu;
const SERVINGS_ALONE = /^\(?(\d{1,3})\s*(?:personnes?|pers\.?|portions?|parts?|people|servings?)\s*\)?[.!]?$/iu;
const TIME_PHRASE = new RegExp(
  "^(temps de preparation|preparation|prep time|prep|temps de cuisson|cuisson|cook time|cooking time|" +
    String.raw`temps total|total time|total)\.?\s*[-–:]?\s*(\d.*)$`,
  "u",
);
const STATUS_BAR = /^\d{1,2}:\d{2}(?:\s+(?:[2-5]G\+?|LTE|E|H\+?|wi-?fi|\d{1,3}\s*%?))*$/iu;
const VIDEO_TIME = /^\d{1,2}:\d{2}\s*\/\s*\d{1,2}:\d{2}/u;
const SOCIAL_UI = /[♥❤💬🔁↗👍]|(?<![\p{L}\p{N}_])(?:partager|share|likes?|j'aime|vues|views|abonnés|followers|ajouter un commentaire)(?![\p{L}\p{N}_])/iu;
const HANDLE = /^@?[\p{L}\d]+(?:[._][\p{L}\d]+)+$/u;
const META_SPLIT = /\s+[-–—|·•]\s+|\s*[|·•]\s*|(?<=[\p{L}\d])\.\s+(?=\p{Lu})/u;
const TITLE_SPLIT = /\s+[-–—|·]\s+/u;
const READY_IN = /^(?:ready in|pret en|prete en|en tout|duree)\s*:?\s*(\d.*)$/u;
const REST_TIME = /^(?:repos|rest|resting|marinade|refrigeration|attente)\b.*$/u;

// Symboles (sauf °), sélecteurs de variante, liaisons, flèches : décoration.
const DECORATION = String.raw`(?:(?!°)[\p{So}\p{Sk}]|[️‍⃣→⇒➜←↑↓])`;
const LEADING_DECORATION = new RegExp(String.raw`^(?:${DECORATION}|\s)+`, "u");
const TRAILING_DECORATION = new RegExp(String.raw`(?:${DECORATION}|\s)+$`, "u");
const DECORATION_ANY = new RegExp(DECORATION, "gu");
const KEYCAP = /^(\d{1,2})️?⃣\s*/u;
const SOCIAL_TOKEN = /[#@][\p{L}\p{N}_]+|https?:\/\/\S+/gu;
const LETTER_OR_DIGIT = /[\p{L}\p{N}]/u;
const DOT_LEADER = /\s*(?:\.{3,}|…{2,}|_{3,})\s*/gu;

const TRAILING_QUANTITY = new RegExp(
  String.raw`^(\p{L}[^\d:]*?)\s*[:\-–]?\s+(\d+(?:[.,]\d+)?(?:\s*(?:à|-)\s*\d+)?\s*` +
    String.raw`(?:g|kg|mg|cl|ml|l|dl|cs|cc|c\.?\s*à\s*[sc]\.?|tbsp|tsp|cups?|oz|lb|` +
    String.raw`sachets?|pincées?|gousses?|tranches?|pots?|boîtes?|verres?)?\.?)$`,
  "iu",
);
const CONNECTOR = /(?:\s(?:de|du|des|à|au|aux|en|et|ou|avec|of|and|or|with)|\sd['’]|[,(-])$/iu;
const SENTENCE_BREAK = /(?<=[.!?])\s+(?=[A-ZÀÂÄÇÉÈÊËÎÏÔÖÙÛÜ])/u;
const TITLE_PREFIX = /^(?:la\s+)?(?:recette|recipe)\s*(?:[:\-–]\s*|de\s+(?:la\s+|l['’]|du\s+|des\s+)?|d['’])/iu;
const ACTION_VERBS = new Set([
  "add", "bake", "beat", "blend", "boil", "bring", "chop", "combine", "cook", "cut", "drain", "fold", "fry",
  "grate", "heat", "let", "melt", "mix", "peel", "place", "pour", "preheat", "put", "remove", "roast",
  "season", "serve", "simmer", "slice", "spread", "stir", "transfer", "whisk",
]);
const FRENCH_ACTION = /^[a-z]{3,}(?:ez|er|ir)$/u;
const LEADING_DIGIT = /^[0-9½⅓⅔¼¾⅛]/u;
const FRENCH_WORDS = new Set([
  "de", "la", "le", "les", "et", "des", "du", "une", "un", "pour", "dans", "avec", "au", "aux", "sel", "four",
  "cuillere", "cuilleres", "puis", "sur",
]);
const ENGLISH_WORDS = new Set([
  "the", "and", "of", "to", "with", "for", "cup", "cups", "tbsp", "tsp", "oven", "until", "into", "salt", "then",
]);

// --- Petites aides (équivalents Kotlin) ---

/** Toute la chaîne correspond (Regex.matches / matchEntire). */
function matchEntire(re: RegExp, s: string): RegExpExecArray | null {
  const whole = new RegExp(`^(?:${re.source})$`, re.flags.replace("g", ""));
  return whole.exec(s);
}

function has(re: RegExp, s: string): boolean {
  return s.search(re) !== -1;
}

export function trimEndChars(s: string, chars: string): string {
  let end = s.length;
  while (end > 0 && chars.includes(s[end - 1])) end--;
  return s.slice(0, end);
}

export function trimChars(s: string, chars: string): string {
  let start = 0;
  while (start < s.length && chars.includes(s[start])) start++;
  return trimEndChars(s.slice(start), chars);
}

function isLower(c: string | undefined): boolean {
  return !!c && c !== c.toUpperCase() && c === c.toLowerCase();
}

function isUpper(c: string): boolean {
  return c !== c.toLowerCase() && c === c.toUpperCase();
}

function isLetter(c: string | undefined): boolean {
  return !!c && /\p{L}/u.test(c);
}

function capitalize(s: string): string {
  return s ? s[0].toUpperCase() + s.slice(1) : s;
}

function decapitalize(s: string): string {
  return s ? s[0].toLowerCase() + s.slice(1) : s;
}

function removeSuffix(s: string, suffix: string): string {
  return s.endsWith(suffix) ? s.slice(0, -suffix.length) : s;
}

function int(s: string | undefined): number | null {
  if (!s) return null;
  const n = Number.parseInt(s, 10);
  return Number.isFinite(n) ? n : null;
}

// --- Étiquettes déduites sans IA (AutoTags.kt) ---

function family(tag: string, words: string, atStart = false) {
  const alternatives = words.split("|").map((w) => w.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join("|");
  const re = new RegExp(`${atStart ? String.raw`^\s*` : String.raw`(^|[^\p{L}])`}(${alternatives})[sx]?(?=[^\p{L}]|$)`, "u");
  return { tag, matches: (text: string) => re.test(text) };
}

const PROTEINS = [
  family("poulet", "poulet|volaille|chicken"),
  family("bœuf", "boeuf|bœuf|steak|beef|bavette|paleron|joue de boeuf"),
  family("porc", "porc|lardon|jambon|bacon|saucisse|chorizo|echine|filet mignon|pork|ham"),
  family("agneau", "agneau|mouton|lamb"),
  family("canard", "canard|magret|duck"),
  family("poisson", "poisson|saumon|thon|cabillaud|colin|merlu|truite|sardine|maquereau|dorade|fish|salmon|tuna|cod"),
  family("fruits de mer", "crevette|gambas|moule|calamar|seiche|poulpe|crabe|homard|langoustine|saint-jacques|huitre|shrimp|prawn"),
];
const STAPLES = [
  family("pâtes", "pates|spaghetti|tagliatelle|penne|lasagne|linguine|fusilli|gnocchi|ravioli|pasta|macaroni"),
  family("riz", "riz|risotto|paella|rice"),
  family("légumineuses", "lentille|pois chiche|haricot rouge|haricot blanc|flageolet|houmous|dahl|dal"),
  family("chocolat", "chocolat|chocolate|cacao"),
  family("fromage", "fromage|cheese|raclette|tartiflette|fondue"),
  family("œufs", "oeuf|œuf|omelette|egg"),
];
const TYPES = [
  family(
    "dessert",
    "gateau|cookie|brownie|muffin|crumble|clafoutis|tiramisu|fondant|panna cotta|sorbet|creme glacee|" +
      "madeleine|financier|macaron|compote|mousse au chocolat|creme brulee|creme caramel|tarte tatin|" +
      "cheesecake|far breton|riz au lait|ile flottante|meringue|profiterole|eclair|cake au citron|" +
      "banana bread|pain perdu|dessert",
  ),
  family("sauce", "sauce|vinaigrette|pesto|mayonnaise|aioli|bechamel|coulis", true),
  family("boisson", "smoothie|cocktail|limonade|milkshake|chocolat chaud|jus|infusion|sirop", true),
  family("pain", "brioche|focaccia|baguette|naan|bagel|fougasse|pain de mie|pain maison|pain complet"),
  family("apéritif", "tapenade|houmous|gougere|verrine|blinis|aperitif|tartinade|guacamole"),
  family("petit-déjeuner", "pancake|granola|porridge|petit-dejeuner|petit dejeuner"),
];

/** Étiquettes déduites du titre et des ingrédients (recette en français). */
export function autoTags(title: string | null, ingredients: string[]): string[] {
  const titleText = lowerNoAccents(title ?? "");
  const ingredientTexts = ingredients.map(lowerNoAccents);
  const tags: string[] = [];
  const type = TYPES.find((f) => f.matches(titleText));
  if (type) tags.push(type.tag);
  const inTitle = [...PROTEINS, ...STAPLES].filter((f) => f.matches(titleText));
  const inIngredients = PROTEINS.filter((f) => ingredientTexts.some(f.matches));
  tags.push(...[...new Set([...inTitle, ...inIngredients].map((f) => f.tag))].slice(0, 2));
  return tags;
}

// --- Analyse ---

interface Draft {
  title: string | null;
  servings: number | null;
  prep: number | null;
  cook: number | null;
  total: number | null;
  source: string | null;
  cuisine: string | null;
  tags: string[];
  intro: string[];
  notes: string[];
  /** Intitulé à écrire devant la prochaine note (« Conservation »). */
  noteLabel: string | null;
  /** La dernière ligne lue est une note isolée, que la suivante peut prolonger. */
  noteOpen: boolean;
  notesNumbered: boolean;
  ingredients: LocalIngredient[];
  steps: string[];
  sawHeading: boolean;
  section: Section;
  group: string | null;
  stepsNumbered: boolean;
  ingredientsFromHeading: boolean;
  stepsFromHeading: boolean;
}

function emptyDraft(): Draft {
  return {
    title: null, servings: null, prep: null, cook: null, total: null, source: null, cuisine: null, tags: [], intro: [],
    notes: [], noteLabel: null, noteOpen: false, notesNumbered: false, ingredients: [], steps: [], sawHeading: false, section: "INTRO", group: null, stepsNumbered: false,
    ingredientsFromHeading: false, stepsFromHeading: false,
  };
}

type Meta = { kind: "servings"; count: number } | { kind: "time"; key: string; minutes: number } | { kind: "ignored" };

/** Analyse le texte ; null si aucun ingrédient ni étape n'a pu être reconnu. */
export function parseLocally(text: string): LocalRecipe | null {
  return analyzeLocally(text)?.recipe ?? null;
}

/** Analyse le texte et dit si le résultat est assez complet pour se passer de l'IA. */
export function analyzeLocally(text: string): LocalAnalysis | null {
  const d = emptyDraft();
  for (const raw of text.split(/\r\n|\n|\r/)) {
    const line = clean(raw);
    if (line !== null) readLine(d, line);
  }
  classifyLooseLines(d);
  if (d.ingredients.length === 0 && d.steps.length === 0) return null;

  const steps = splitBlock(d.steps);
  const language = languageOf(text);
  const title = d.title !== null ? cleanTitle(d.title) : null;
  const recipe: LocalRecipe = {
    title: title && title.trim() ? title : null,
    description: d.intro.join("\n").trim() ? d.intro.join("\n") : null,
    notes: d.notes.join("\n") || null,
    servings: d.servings,
    prep_time: d.prep,
    cook_time: d.cook,
    total_time: d.total,
    cuisine: d.cuisine,
    source_url: d.source && (d.source.startsWith("http://") || d.source.startsWith("https://")) ? d.source : null,
    source_name: null,
    language,
    tags: [...new Set([...d.tags, ...quickTag(d, language), ...(language === "fr" ? autoTags(title, d.ingredients.map((i) => i.name)) : [])])],
    ingredients: d.ingredients,
    steps: steps.map((s, i) => ({ order: i + 1, text: s, timer_seconds: null })),
  };
  return { recipe, complete: isComplete(d, recipe) };
}

function isComplete(d: Draft, r: LocalRecipe): boolean {
  if (!r.title) return false;
  const quantified = r.ingredients.filter((i) => parseQuantity(i.name).quantity !== null).length;
  return r.title.length <= GOOD_TITLE &&
    r.ingredients.length >= GOOD_MIN_INGREDIENTS && r.ingredients.length <= GOOD_MAX_INGREDIENTS &&
    r.steps.length >= 1 && r.steps.length <= GOOD_MAX_STEPS &&
    d.ingredientsFromHeading &&
    (d.stepsFromHeading || d.stepsNumbered) &&
    quantified * 2 >= r.ingredients.length &&
    r.ingredients.every((i) => i.name.length <= MAX_INGREDIENT_LINE) &&
    r.steps.every((s) => s.text.length <= GOOD_MAX_STEP);
}

function clean(raw: string): string | null {
  const trimmed = raw.trim();
  if (!trimmed) return null;
  const onlySocial = has(SOCIAL_TOKEN, trimmed) && !has(LETTER_OR_DIGIT, trimmed.replace(SOCIAL_TOKEN, ""));
  if (onlySocial || isInterface(trimmed)) return null;
  const line = trimmed
    .replace(KEYCAP, "$1. ")
    .replace(LEADING_DECORATION, "")
    .replace(TRAILING_DECORATION, "")
    .replace(DOT_LEADER, " ")
    .replace(MARKDOWN, "")
    .trim();
  return line || null;
}

function isInterface(line: string): boolean {
  return matchEntire(STATUS_BAR, line) !== null || has(VIDEO_TIME, line) ||
    (line.length <= MAX_UI_LINE && has(SOCIAL_UI, line) && /\d/.test(line)) ||
    line.toLowerCase() === "ajouter un commentaire…" || line.toLowerCase() === "ajouter un commentaire...";
}

function readLine(d: Draft, line: string): void {
  const heading = headingOf(line);
  if (heading !== null) {
    d.section = heading;
    d.group = null;
    d.sawHeading = true;
    d.noteOpen = false;
    if (heading === "NOTES") openNotes(d, line);
    if (heading === "STEPS") d.stepsFromHeading = true;
    if (heading === "INGREDIENTS") d.ingredientsFromHeading = true;
    if (d.servings === null) d.servings = servingsIn(line);
    return;
  }
  const inline = INLINE_DESCRIPTION.exec(line);
  if (inline) {
    d.intro.push(inline[1].trim());
    return;
  }
  if (readNote(d, line)) return;
  if (d.section === "NOTES" && resumesSteps(d, line)) d.section = "STEPS";
  const metadata = d.section === "NOTES" ? META_IN_NOTES.test(line) : d.section !== "STEPS" && d.section !== "IGNORED";
  if (metadata && readMeta(line, d)) return;
  switch (d.section) {
    case "INTRO":
      if (d.title !== null) d.intro.push(line);
      else if (matchEntire(HANDLE, line)) { /* pseudo du compte capturé : jamais le titre */ }
      else d.title = titleWithoutMeta(removeSuffix(line, ":"), d).slice(0, MAX_TITLE);
      break;
    case "INGREDIENTS":
      addIngredientLine(d, line);
      break;
    case "STEPS":
      addStepLine(d, line);
      break;
    case "DESCRIPTION":
      d.intro.push(line);
      break;
    case "NOTES":
      addNoteLine(d, line);
      break;
    case "IGNORED":
      break;
  }
}

/** Rubrique de notes ; un intitulé parlant (« Conservation ») est gardé devant la première note. */
function openNotes(d: Draft, heading: string): void {
  const title = removeSuffix(heading, ":").trim();
  d.noteLabel = PLAIN_NOTES.has(headingKey(title)) ? null : title;
  d.notesNumbered = false;
}

/** « Astuce : … » au milieu de la recette, même entre deux étapes, et sa suite coupée par la mise en page. */
function readNote(d: Draft, line: string): boolean {
  if (d.section === "IGNORED" || d.title === null) return false;
  const item = line.replace(NOTE_BULLET, "");
  const inline = INLINE_NOTE.exec(item);
  if (inline) {
    const before = d.notes.length;
    addNoteLine(d, capitalize(KEPT_LABEL.test(item) ? item : inline[1]));
    d.noteOpen = d.section !== "NOTES" && d.notes.length > before;
    return true;
  }
  if (!d.noteOpen) return false;
  const last = d.notes[d.notes.length - 1];
  d.noteOpen = !has(BULLET, line) && isWrapped(last, line);
  if (d.noteOpen) d.notes[d.notes.length - 1] = join(last, line);
  return d.noteOpen;
}

function addNoteLine(d: Draft, line: string): void {
  const bulleted = has(NOTE_BULLET, line);
  const item = line.replace(NOTE_BULLET, "").trim();
  if (!item || RATING.test(item)) return;
  if (LEADING_NUMBER.test(line)) d.notesNumbered = true;
  const last = d.notes.at(-1);
  if (last !== undefined && !bulleted && d.noteLabel === null && isWrapped(last, item)) {
    d.notes[d.notes.length - 1] = join(last, item);
    return;
  }
  const note = d.noteLabel === null ? item : `${d.noteLabel} : ${item}`;
  d.noteLabel = null;
  if (!d.notes.includes(note)) d.notes.push(note);
}

/** Encadré « Astuce » entre les étapes 3 et 4 : « 4. … » reprend la préparation. */
function resumesSteps(d: Draft, line: string): boolean {
  const number = int(LEADING_NUMBER.exec(line)?.[1]);
  return d.stepsNumbered && !d.notesNumbered && d.steps.length > 0 && number === d.steps.length + 1;
}

function ingredient(text: string, group: string | null): LocalIngredient {
  return { name: text, quantity: null, unit: null, note: null, group };
}

function addIngredientLine(d: Draft, line: string): void {
  const bulleted = has(BULLET, line);
  const item = line.replace(BULLET, "").trim();
  const previous = d.ingredients.at(-1);
  if (!item) return;
  if (item.endsWith(":") && item.length > 1) {
    d.group = removeSuffix(item, ":").trim();
  } else if (looksLikeStep(line, item)) {
    d.section = "STEPS";
    d.stepsFromHeading = true;
    addStepLine(d, line);
  } else if (!bulleted && previous && continuesIngredient(previous.name, item)) {
    const joined = join(previous.name, item);
    d.ingredients[d.ingredients.length - 1] = { ...previous, name: joined };
  } else {
    const added = splitIngredientLine(item).map((it) => ingredient(reorder(it), d.group))
      .filter((n) => !d.ingredients.some((i) => i.name === n.name && i.group === n.group));
    d.ingredients.push(...added);
  }
}

function addStepLine(d: Draft, line: string): void {
  const numbered = has(NUMBERED, line);
  const bulleted = has(BULLET, line);
  const item = line.replace(BULLET, "").trim();
  const last = d.steps.at(-1);
  if (!item || (item.endsWith(":") && item.length < MAX_STEP_HEADER)) return;
  if (last !== undefined && !numbered && (d.stepsNumbered || (!bulleted && isWrapped(last, item)))) {
    d.steps[d.steps.length - 1] = join(last, item);
  } else if (d.steps.includes(item)) {
    if (numbered) d.stepsNumbered = true;
  } else {
    if (numbered) d.stepsNumbered = true;
    d.steps.push(item);
  }
}

function looksLikeStep(line: string, item: string): boolean {
  if (looksLikeIngredient(item)) return false;
  const sentence = item.length >= MIN_ACTION_STEP && item.endsWith(".") && startsWithAction(item);
  return has(NUMBERED, line) || sentence;
}

function startsWithAction(text: string): boolean {
  const first = trimChars(lowerNoAccents(text.split(" ")[0]), ",.;:");
  return ACTION_VERBS.has(first) || FRENCH_ACTION.test(first);
}

function isWrapped(previous: string, next: string): boolean {
  return !".!?…)".includes(previous.at(-1)!) && isLower(next[0]);
}

function continuesIngredient(previous: string, next: string): boolean {
  return isLower(next[0]) && has(CONNECTOR, previous);
}

function join(previous: string, next: string): string {
  const hyphenated = previous.length > 1 && previous.endsWith("-") && isLetter(previous[previous.length - 2]);
  return hyphenated && isLower(next[0]) ? previous.slice(0, -1) + next : `${previous} ${next}`;
}

function splitBlock(steps: string[]): string[] {
  if (steps.length !== 1 || steps[0].length < SPLIT_BLOCK_MIN) return steps;
  const sentences = steps[0].split(SENTENCE_BREAK).map((s) => s.trim()).filter(Boolean);
  if (sentences.length < SPLIT_MIN_SENTENCES) return steps;
  const merged: string[] = [];
  for (const s of sentences) {
    if (merged.length && s.length < SHORT_SENTENCE) merged[merged.length - 1] += ` ${s}`;
    else merged.push(s);
  }
  return merged;
}

function classifyLooseLines(d: Draft): void {
  if (d.ingredients.length === 0) {
    const ingredientLines: string[] = [];
    const rest: string[] = [];
    for (const line of d.intro) {
      (splitIngredientLine(line.replace(BULLET, "").trim()).every(looksLikeIngredient) ? ingredientLines : rest).push(line);
    }
    for (const line of ingredientLines) {
      d.ingredients.push(...splitIngredientLine(line.replace(BULLET, "").trim()).map((it) => ingredient(it, null)));
    }
    d.intro = rest;
  }
  if (d.steps.length === 0 && !d.sawHeading && d.ingredients.length > 0) {
    d.steps.push(...d.intro.map((l) => l.replace(BULLET, "").trim()).filter(Boolean));
    d.intro = [];
  }
}

function readMeta(line: string, d: Draft): boolean {
  if (line.length > MAX_META_LINE) return false;
  const segments = line.split(META_SPLIT).map((s) => s.trim()).filter(Boolean);
  if (segments.length >= 2) {
    const metas = segments.map(metaOf);
    if (metas.every((m) => m !== null)) {
      for (const m of metas) apply(m!, d);
      return true;
    }
  }
  const servings = SERVINGS_PHRASE.exec(line) ?? SERVINGS_ALONE.exec(line);
  if (servings) {
    if (d.servings === null) {
      const n = int(servings[1]);
      d.servings = n !== null && n >= 1 && n <= MAX_SERVINGS ? n : null;
    }
    return true;
  }
  const time = TIME_PHRASE.exec(lowerNoAccents(line).trim());
  if (time && readTime(time[1], time[2], d)) return true;
  const kv = KEY_VALUE.exec(line);
  if (!kv) return false;
  const key = lowerNoAccents(kv[1]).trim();
  const value = kv[2].trim();
  if (["servings", "serves", "portions", "personnes", "pour", "yield", "rendement", "parts"].includes(key)) {
    const n = servingsIn(value);
    if (n !== null) d.servings = n;
    return n !== null;
  }
  if (["source", "url", "lien"].includes(key)) {
    d.source = value;
    return true;
  }
  if (["cuisine", "origine"].includes(key)) {
    d.cuisine = value;
    return true;
  }
  if (["tags", "categorie", "categories", "category", "mots-cles"].includes(key)) {
    d.tags.push(...value.split(/[,;]/).map((t) => t.trim()).filter(Boolean));
    return true;
  }
  return readTime(key, value, d);
}

function metaOf(segment: string): Meta | null {
  const s = trimEndChars(segment.trim(), ".!,");
  const servings = SERVINGS_PHRASE.exec(s) ?? SERVINGS_ALONE.exec(s);
  if (servings) {
    const n = int(servings[1]);
    return n !== null && n >= 1 && n <= MAX_SERVINGS ? { kind: "servings", count: n } : null;
  }
  const low = lowerNoAccents(s).trim();
  if (matchEntire(REST_TIME, low)) return { kind: "ignored" };
  const time = TIME_PHRASE.exec(low);
  if (time) {
    const minutes = minutesIn(time[2]);
    return minutes === null ? null : { kind: "time", key: time[1], minutes };
  }
  const ready = READY_IN.exec(low);
  if (ready) {
    const minutes = minutesIn(ready[1]);
    return minutes === null ? null : { kind: "time", key: "total", minutes };
  }
  if (matchEntire(DURATION, low)) {
    const minutes = minutesIn(low);
    return minutes === null ? null : { kind: "time", key: "total", minutes };
  }
  return null;
}

function apply(meta: Meta, d: Draft): void {
  if (meta.kind === "servings") {
    if (d.servings === null) d.servings = meta.count;
  } else if (meta.kind === "time") {
    if (meta.key.startsWith("prep") || meta.key.endsWith("preparation")) d.prep ??= meta.minutes;
    else if (meta.key.includes("cuisson") || meta.key.startsWith("cook")) d.cook ??= meta.minutes;
    else d.total ??= meta.minutes;
  }
}

function titleWithoutMeta(line: string, d: Draft): string {
  const parts = line.split(TITLE_SPLIT);
  let end = parts.length;
  while (end > 1 && metaOf(parts[end - 1]) !== null) end--;
  for (const p of parts.slice(end)) {
    const m = metaOf(p);
    if (m) apply(m, d);
  }
  return parts.slice(0, end).join(" – ").trim();
}

function readTime(key: string, value: string, d: Draft): boolean {
  const minutes = minutesIn(value);
  if (minutes === null) return false;
  if (key.startsWith("prep") || key === "temps de preparation" || key === "preparation time") d.prep = minutes;
  else if (key.startsWith("cook") || key.startsWith("cuisson") || key === "temps de cuisson") d.cook = minutes;
  else if (key.startsWith("total") || key === "temps total" || key === "duree") d.total = minutes;
  else return false;
  return true;
}

function splitIngredientLine(line: string): string[] {
  const cleaned = trimEndChars(line, ".;").trim();
  const parts = cleaned.split(/\s*[,;]\s*/u).map((p) => p.trim()).filter(Boolean);
  return parts.length > 1 && parts.every(looksLikeIngredient) ? parts : [cleaned];
}

function reorder(text: string): string {
  if (LEADING_DIGIT.test(text)) return text;
  const match = matchEntire(TRAILING_QUANTITY, text);
  if (!match) return text;
  const name = match[1].trim();
  const quantity = trimEndChars(match[2].trim(), ".");
  return `${quantity} ${decapitalize(name)}`;
}

function looksLikeIngredient(text: string): boolean {
  return text.length <= MAX_INGREDIENT_LINE && !text.endsWith("?") &&
    parseQuantity(text).quantity !== null &&
    (LEADING_DIGIT.test(text) || text.length <= MAX_WORD_QUANTITY_LINE);
}

function headingKey(line: string): string {
  return removeSuffix(lowerNoAccents(line).replaceAll("’", "'").trim(), ":").trim();
}

function headingOf(line: string): Section | null {
  if (line.length > MAX_HEADING + 20) return null;
  let key = headingKey(line);
  key = key.replace(/\s*\(.*\)$/u, "").replace(/\s+(?:pour|for)\s+.*$/u, "").replace(/\s+[-–—]\s+.*$/u, "").trim();
  key = removeSuffix(key, ":").trim();
  if (key.length > MAX_HEADING) return null;
  return HEADINGS.get(key) ?? null;
}

function sectionOf(line: string): Section | null {
  const text = clean(line);
  return text === null ? null : headingOf(text);
}

/** Rubrique « Ingrédients » ou « Préparation » : découpage en plusieurs recettes (several.ts). */
export function isIngredientsHeading(line: string): boolean {
  return sectionOf(line) === "INGREDIENTS";
}

export function isStepsHeading(line: string): boolean {
  return sectionOf(line) === "STEPS";
}

/** Étape numérotée (« 1. », « Étape 2 »). */
export function isNumbered(line: string): boolean {
  const text = clean(line);
  return text !== null && has(NUMBERED, text);
}

/** Ligne « 200 g de farine », avec ou sans puce ; ni une étape numérotée, ni une phrase. */
export function isIngredientLine(line: string): boolean {
  const item = clean(line)?.replace(BULLET, "").trim() ?? "";
  return !isNumbered(line) && LEADING_DIGIT.test(item) && !".!".includes(item.at(-1)!) && looksLikeIngredient(item);
}

/** Ligne qui n'est pas un titre : rubrique, « Pour 4 personnes », durée, pseudo, décoration. */
export function isDetail(line: string): boolean {
  const text = clean(line);
  return text === null || headingOf(text) !== null || matchEntire(HANDLE, text) !== null ||
    INLINE_NOTE.test(text) || readMeta(text, emptyDraft());
}

function cleanTitle(title: string): string {
  const plain = title.replace(DECORATION_ANY, " ").replace(/\s+/gu, " ").trim();
  const stripped = plain.replace(TITLE_PREFIX, "").trim() || plain;
  const letters = [...stripped].filter((c) => isLetter(c));
  const shouted = letters.length >= MIN_SHOUTED_TITLE && letters.every(isUpper);
  return capitalize(shouted ? stripped.toLowerCase() : stripped);
}

function languageOf(text: string): string | null {
  const words = lowerNoAccents(text).split(/[^a-z]+/u);
  const french = words.filter((w) => FRENCH_WORDS.has(w)).length;
  const english = words.filter((w) => ENGLISH_WORDS.has(w)).length;
  if (french >= MIN_LANGUAGE_HITS && french > english * LANGUAGE_MARGIN) return "fr";
  if (english >= MIN_LANGUAGE_HITS && english > french * LANGUAGE_MARGIN) return "en";
  return null;
}

function quickTag(d: Draft, language: string | null): string[] {
  const total = d.total ?? (d.prep !== null || d.cook !== null ? (d.prep ?? 0) + (d.cook ?? 0) : null);
  return language === "fr" && total !== null && total >= 1 && total <= QUICK_MINUTES ? ["rapide"] : [];
}

function servingsIn(text: string): number | null {
  const n = int(NUMBER.exec(text)?.[0]);
  return n !== null && n >= 1 && n <= MAX_SERVINGS ? n : null;
}

function minutesIn(text: string): number | null {
  const match = DURATION.exec(text);
  if (!match) {
    const n = int(NUMBER.exec(text)?.[0]);
    return n !== null && n >= 0 && n <= MAX_MINUTES ? n : null;
  }
  const [, hours, extra, minutes] = match;
  const value = hours ? Number(hours) * 60 + (int(extra) ?? 0) : Number(minutes);
  return value >= 0 && value <= MAX_MINUTES ? value : null;
}
