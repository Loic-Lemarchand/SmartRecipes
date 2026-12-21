// Plusieurs recettes dans une même source (IM1), comme l'application : choix proposés dans un menu
// (RecipeChoice), découpage sans IA d'un texte bien présenté ou d'un message fait de liens
// (portage de RecipeTextSplitter.kt), et photos lues par lots puis rassemblées (ImageBatches.kt).
import { lowerNoAccents } from "./ingredients.ts";
import {
  analyzeLocally, isDetail, isIngredientLine, isIngredientsHeading, isNumbered, isStepsHeading, trimChars, trimEndChars,
} from "./localParse.ts";
import { jaroWinkler } from "./planning.ts";

/**
 * Une des recettes trouvées dans une source. Une fois cochée, elle devient un import à part : page
 * `url`, passage `start`..`end` du texte, `images` concernées (à partir de 0), ou, sans ces
 * précisions, la même source dont on ne garde que la recette `title`.
 */
export interface RecipeChoice {
  title: string;
  url?: string | null;
  start?: number | null;
  end?: number | null;
  images?: number[] | null;
}

const TITLE_WINDOW = 300;

/** Passage de cette recette dans `text`, titre compris ; null s'il n'est pas connu. */
export function passageOf(choice: RecipeChoice, text: string): string | null {
  const { title, start, end } = choice;
  if (typeof start !== "number" || typeof end !== "number") return null;
  if (start < 0 || end < start || end > text.length) return null;
  const passage = text.slice(start, end).trim();
  if (!passage) return null;
  return passage.slice(0, TITLE_WINDOW).toLowerCase().includes(title.toLowerCase()) ? passage : `${title}\n${passage}`;
}

/** Textes de plusieurs recettes réunis en un seul, avec le passage de chacune. */
export function joinTexts(recipes: { title: string; text: string }[]): { text: string; choices: RecipeChoice[] } {
  const separator = "\n\n";
  let start = 0;
  const choices = recipes.map(({ title, text }) => {
    const choice = { title, start, end: start + text.length };
    start += text.length + separator.length;
    return choice;
  });
  return { text: recipes.map((r) => r.text).join(separator), choices };
}

// --- Texte découpé sans IA (RecipeTextSplitter) ---

/** `single` : une seule recette ; `several` : `choices` ; `unsure` : c'est à l'IA de trancher. */
export type Split = { kind: "single" } | { kind: "several"; choices: RecipeChoice[] } | { kind: "unsure" };

interface Line {
  start: number;
  text: string;
}

const MAX_TITLE = 80;
const MAX_LINK_TEXT = 80;
const MIN_LINK_LABEL = 3;
const URLS = /https?:\/\/[^\s<>"]+/g;
const LIST_ITEM = /^(?:[-–—•*·▪●]|\d)/u;
const PART_NAMES = "(?:pates?|garniture|sauce|creme|glacage|appareil|topping|finitions?|montage|assemblage|" +
  "decoration|marinade|base|nappage|sirop|fond|accompagnement|dough|crust|filling|frosting|icing|glaze|dressing)";
/** Partie d'un plat à coup sûr : « Garniture », « La pâte », « Pour la meringue ». */
const PART = new RegExp(String.raw`^(?:(?:pour|for)\s+(?:la|le|les|l'|the)\b.*|(?:(?:la|le|les|the)\s+)?${PART_NAMES})$`);
/** Partie ou plat, le titre ne suffit pas : « Crème pâtissière », mais « Crème brûlée ». */
const MAYBE_PART = new RegExp(String.raw`^(?:(?:la|le|les|the)\s+)?${PART_NAMES}\b`);

/**
 * Prudent : au moindre doute, `unsure`. Un plat en plusieurs parties (« Pâte », « Garniture »…,
 * chacune avec ses ingrédients) reste une seule recette.
 */
export function splitText(text: string): Split {
  const linked = linksIn(text);
  if (linked) return { kind: "several", choices: linked };
  const lines = linesOf(text);
  const blocks = blocksOf(lines);
  if (blocks.length < 2) return { kind: restarts(lines) ? "unsure" : "single" };
  const titles = blocks.map((b) => titleOf(lines, b));
  // Toutes les parties après la première sont des sous-préparations : un seul plat.
  if (titles.slice(1).every((t) => t !== null && isPart(t.text))) return { kind: "single" };

  const choices: RecipeChoice[] = [];
  for (const [i, title] of titles.entries()) {
    if (title === null) return { kind: "unsure" };
    const end = titles[i + 1]?.start ?? text.length;
    const analysis = analyzeLocally(text.slice(title.start, end));
    const name = analysis?.complete ? analysis.recipe.title : null;
    if (!name) return { kind: "unsure" };
    // « Crème brûlée, pour 4 personnes » est un plat ; sans nombre de personnes, l'IA tranche.
    if (isPart(name) || (MAYBE_PART.test(plain(name)) && analysis!.recipe.servings === null)) return { kind: "unsure" };
    choices.push({ title: name, start: title.start, end });
  }
  const distinct = new Set(choices.map((c) => c.title.toLowerCase())).size === choices.length;
  return distinct ? { kind: "several", choices } : { kind: "unsure" };
}

/** Message fait surtout de liens (au moins deux) : une recette par lien ; sinon null. */
export function linksIn(text: string): RecipeChoice[] | null {
  if ((text.match(URLS) ?? []).length < 2) return null;
  const choices = new Map<string, RecipeChoice>();
  let label = "";
  let otherText = 0;
  for (const line of text.split("\n").map((l) => l.trim()).filter(Boolean)) {
    const urls = (line.match(URLS) ?? []).map((u) => trimEndChars(u, ".,;)"));
    const words = trimChars(line.replace(URLS, " "), " -–—:•*\t");
    otherText += words.length;
    if (urls.length === 0) {
      label = words;
      continue;
    }
    for (const url of urls) {
      const key = linkKey(url);
      if (!key) continue;
      const name = (urls.length === 1 && words.length >= MIN_LINK_LABEL ? words : label).slice(0, MAX_TITLE);
      if (!choices.has(key)) choices.set(key, { title: name.trim() ? name : nameOf(url), url });
      label = "";
    }
  }
  return choices.size >= 2 && otherText <= choices.size * MAX_LINK_TEXT ? [...choices.values()] : null;
}

function linesOf(text: string): Line[] {
  let start = 0;
  return text.split("\n").map((raw) => {
    const line = { start, text: raw.trim() };
    start += raw.length + 1;
    return line;
  });
}

/**
 * Des ingrédients reprennent après les étapes, sans rubrique : une autre recette commence sans
 * doute, que l'analyse locale prendrait pour la suite de la première (signalé le 2026-12-21).
 */
function restarts(lines: Line[]): boolean {
  const heading = lines.findIndex((l) => isIngredientsHeading(l.text));
  const steps = heading < 0 ? -1 : lines.findIndex((l, i) => i > heading && opensSteps(l.text));
  if (steps < 0) return false;
  const rest = lines.slice(steps + 1).filter((l) => l.text).map((l) => isIngredientLine(l.text));
  return rest.some((is, i) => is && rest[i + 1]);
}

function opensSteps(line: string): boolean {
  return isStepsHeading(line) || isNumbered(line);
}

/**
 * Une nouvelle recette commence à une rubrique d'ingrédients qui suit des étapes, qu'elles soient
 * sous leur rubrique ou seulement numérotées.
 */
function blocksOf(lines: Line[]): { from: number; heading: number }[] {
  const blocks: { from: number; heading: number }[] = [];
  let from = 0;
  let stepsSeen = true;
  lines.forEach((line, i) => {
    if (opensSteps(line.text)) {
      if (blocks.length === 0) return;
      stepsSeen = true;
      from = i + 1;
    } else if (stepsSeen && isIngredientsHeading(line.text)) {
      blocks.push({ from, heading: i });
      stepsSeen = false;
    }
  });
  return blocks;
}

/** Seule ligne qui ressemble à un titre avant les ingrédients ; null si aucune, ou plusieurs. */
function titleOf(lines: Line[], block: { from: number; heading: number }): Line | null {
  const found = lines.slice(block.from, block.heading).filter((line, k) => {
    const previous = lines[block.from + k - 1]?.text ?? "";
    const opens = k === 0 || !previous || ".!?".includes(previous.at(-1)!);
    return opens && looksLikeTitle(line.text);
  });
  return found.length === 1 ? found[0] : null;
}

function looksLikeTitle(line: string): boolean {
  return line.length >= 1 && line.length <= MAX_TITLE && !".!?;,:".includes(line.at(-1)!) && /\p{L}/u.test(line) &&
    !LIST_ITEM.test(line) && !isDetail(line);
}

function isPart(title: string): boolean {
  return PART.test(plain(title));
}

function plain(title: string): string {
  return lowerNoAccents(title).replace(/’/g, "'").trim();
}

const TRACKING = new Set(["fbclid", "gclid", "igsh", "igshid", "si", "ref"]);

/** Adresse sans `www.`, fragment ni paramètres de suivi, pour ne pas proposer deux fois la même page. */
function linkKey(raw: string): string | null {
  let url: URL;
  try {
    url = new URL(raw);
  } catch {
    return null;
  }
  const query = url.search.slice(1).split("&").filter((p) => {
    const key = p.split("=")[0].toLowerCase();
    return p && !key.startsWith("utm_") && !TRACKING.has(key);
  }).sort().join("&");
  return `${url.protocol}//${url.host.replace(/^www\./, "").replace(/^m\./, "")}${url.pathname.replace(/\/+$/, "")}${query && `?${query}`}`;
}

/** « exemple.fr · tarte aux pommes », faute de titre à côté du lien. */
function nameOf(raw: string): string {
  const url = new URL(raw);
  let page = url.pathname.replace(/\/+$/, "").split("/").pop() ?? "";
  try {
    page = decodeURIComponent(page);
  } catch { /* gardé tel quel */ }
  page = page.replace(/\.[^.]*$/, "").replace(/[-_+]+/g, " ").trim();
  return [url.hostname.replace(/^www\./, ""), page].filter(Boolean).join(" · ");
}

// --- Photos lues par lots (ImageBatches) ---

/** Images par requête (limite de `parse-recipe`). */
export const BATCH_SIZE = 6;
const SAME_TITLE = 0.92;

/** Forme commune aux recettes lues par `parse-recipe` : seuls ces champs sont rassemblés. */
interface Joinable {
  title?: string | null;
  tags?: string[];
  ingredients?: unknown[];
  steps?: { order: number; text: string }[];
}

/** Lecture d'un lot : ses `images` (numéros dans l'import), et une recette ou plusieurs choix. */
export interface BatchPart<R> {
  images: number[];
  recipe: R | null;
  choices: RecipeChoice[];
}

/**
 * Une recette commencée dans un lot et finie dans le suivant (même titre, ou suite sans titre) reste
 * une seule recette. `single` : une recette précise était demandée, toutes les lectures en font partie.
 */
export function mergeBatches<R extends Joinable>(
  parts: BatchPart<R>[],
  single: boolean,
): { recipe: R | null; choices: RecipeChoice[] } {
  // Un seul lot : ses numéros d'images sont déjà les bons.
  if (parts.length === 1 && parts[0].images[0] === 0) return { recipe: parts[0].recipe, choices: parts[0].choices };
  const found: { title: string | null; images: number[] }[] = [];
  for (const next of parts.flatMap(foundIn)) {
    const last = found.at(-1);
    if (last && continues(last.title, next.title)) {
      last.title ??= next.title;
      last.images = [...new Set([...last.images, ...next.images])];
    } else found.push({ ...next });
  }
  const recipes = parts.flatMap((p) => (p.recipe ? [p.recipe] : []));
  if ((single || found.length === 1) && recipes.length > 0 && recipes.length === parts.length) {
    return { recipe: recipes.reduce(join), choices: [] };
  }
  return {
    recipe: null,
    choices: found.map(({ title, images }) => ({
      title: title ?? `Images ${Math.min(...images) + 1}–${Math.max(...images) + 1}`, images,
    })),
  };
}

function foundIn<R extends Joinable>(part: BatchPart<R>): { title: string | null; images: number[] }[] {
  if (part.recipe) return [{ title: part.recipe.title?.trim() || null, images: part.images }];
  return part.choices.map((c) => {
    const images = (c.images ?? []).flatMap((i) => (part.images[i] === undefined ? [] : [part.images[i]]));
    return { title: c.title, images: images.length ? images : part.images };
  });
}

function continues(previous: string | null, next: string | null): boolean {
  return next === null || (previous !== null && jaroWinkler(titleKey(previous), titleKey(next)) >= SAME_TITLE);
}

const STOP_WORDS = new Set([
  "de", "des", "du", "la", "le", "les", "au", "aux", "a", "et", "ou", "un", "une",
  "the", "of", "and", "or", "with", "to", "for", "in", "on",
]);

/** TitleSimilarity.normalizeTitle. */
function titleKey(title: string): string {
  return lowerNoAccents(title).replace(/[.,;:()[\]{}'"/\\!?-]/g, " ").split(/\s+/)
    .filter((w) => w && !STOP_WORDS.has(w)).join(" ");
}

function join<R extends Joinable>(a: R, b: R): R {
  const filled = { ...b } as Record<string, unknown>;
  for (const [key, value] of Object.entries(a)) if (value !== null && value !== undefined) filled[key] = value;
  const inOrder = (r: R) => [...(r.steps ?? [])].sort((x, y) => x.order - y.order);
  return {
    ...filled,
    tags: [...new Set([...(a.tags ?? []), ...(b.tags ?? [])])],
    ingredients: distinct([...(a.ingredients ?? []), ...(b.ingredients ?? [])], (i) => JSON.stringify(i)),
    steps: distinct([...inOrder(a), ...inOrder(b)], (s) => s.text).map((s, i) => ({ ...s, order: i + 1 })),
  } as R;
}

function distinct<T>(items: T[], key: (item: T) => string): T[] {
  return [...new Map(items.map((i) => [key(i), i] as const).reverse()).values()].reverse();
}
