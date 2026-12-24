// Quantités citées dans les étapes (StepQuantities de l'application) : « ajouter 100 g de sucre »
// n'est pas un texte figé, mais un renvoi à l'ingrédient de la liste. À l'affichage, la quantité est
// recalculée pour le nombre de personnes choisi et suit celle de la liste ; à l'enregistrement, elle
// suit une quantité modifiée. Mêmes règles et mêmes cas que Kotlin (step_quantities.json).
import {
  formatQuantity, isCustomUnit, type Lang, lowerNoAccents, type QuantityOptions, readIngredient, resolveUnit,
  type StoredIngredient, type UnitCode, UNITS, withLiaison,
} from "./ingredients.ts";
import { DESCRIPTORS, ingredientKeys, matchAt, STOP_WORDS, stepWords } from "./kitchen.ts";
import { leadingNumber } from "./quantity.ts";

/** Ingrédient de la liste, unité déjà lue (readIngredient). */
export interface ListedQuantity {
  name: string;
  quantity: number | null;
  unit: UnitCode | null;
  customUnit: string | null;
}

interface Amount {
  value: number;
  unit: UnitCode | null;
  customUnit: string | null;
}

/** Quantité trouvée dans une étape, avec les ingrédients de la liste qu'elle peut désigner. */
interface Mention {
  /** Début du nombre, fin de l'unité, fin du nom accordable (sans unité seulement). */
  start: number;
  amountEnd: number;
  nameEnd: number;
  low: number;
  high: number | null;
  separator: string;
  unit: UnitCode | null;
  customUnit: string | null;
  unitText: string;
  /** Indices dans la liste ; plusieurs quand le nom est ambigu (« chocolat »). */
  candidates: number[];
  /** Le nom de la liste est cité en entier : la mention peut être corrigée par la liste. */
  exact: boolean;
  perPortion: boolean;
}

const FRACTIONS = "½⅓⅔¼¾⅛⅕⅖⅗⅘⅙⅚";
const DIGITS = `\\d{1,3}(?: \\d{3})+(?!\\d)|\\d+ ?[${FRACTIONS}]|[${FRACTIONS}]|\\d+ \\d+ ?/ ?\\d+|\\d+ ?/ ?\\d+|\\d+(?:[.,]\\d+)?`;
const NUMBER_WORDS = "une?|deux|trois|quatre|cinq|six|sept|huit|neuf|dix|onze|douze|an?|one|two|three|four|five|" +
  "seven|eight|nine|ten|eleven|twelve";
const NUMBER = `(?:${DIGITS}|(?:${NUMBER_WORDS})(?!\\p{L}))`;
const QUANTITY = new RegExp(`(?<![\\p{L}\\d.,/${FRACTIONS}])(${NUMBER})(?:( ?(?:à|to|ou|or|-|–) ?)(${NUMBER}))?`, "giu");
const ARTICLE = /^(?:une?|an?)$/i;
const THOUSANDS = /^\d{1,3}(?: \d{3})+$/;
const WORD = /^\p{L}+\.?/u;
const LIAISON = /^ *(?:de la |de l'|du |des |de |d'|of the |of )/i;
/** « en 2 », « étape 3 », « thermostat 6 » : pas une quantité d'ingrédient. */
const NOT_A_QUANTITY = /(?:^|[^\p{L}])(?:en|into|étape|etape|step|thermostat|th\.?|n°|numéro)\s*$/iu;
/** « 1 orange et demie » : le nombre continue après le nom. */
const AND_HALF = /^ (?:et demie?|and a half)(?!\p{L})/iu;
/** « dans chaque verre », « un œuf à la fois » : ne dépend pas du nombre de personnes. */
const PER_PORTION = new RegExp(
  "\\b(?:a la fois|at a time|chaque|chacune?|each|apiece|(?:par|per) (?:personne|portion|part|assiette|verre|verrine|ramequin|bol|moule|" +
    "crepe|person|serving|glass|plate|bowl))\\b",
);
const SENTENCE_END = /[.!?;](?= +\p{Lu})|\n/gu;
const CLAUSE_END = /[,;:()!?\n]|\.(?: |$)/;
/** Partie d'un ingrédient : « 3 jaunes d'œufs », « 2 yolks ». */
const EGG_PARTS = new Set(["jaune", "blanc", "yolk", "white"]);
/** « les 2 autres œufs » : mots sautés avant le nom. */
const OTHERS = new Set(["autre", "other"]);
/** Adjectif qui s'accorde avec le nom sans être dans la liste : « 2 œufs entiers ». */
const TRAILING = /^ (?:entiers?|entières?|moyens?|moyennes?)(?!\p{L})/iu;
const PARTS = new Set([...EGG_PARTS, "zeste", "jus", "zest", "juice"]);
/** Unités écrites en toutes lettres, gardées telles quelles et accordées ; les autres sont des symboles. */
const SPELLED = /^(?:cuill?[eè]res?|tablespoons?|teaspoons?|tasses?|cups?)(?!\p{L})/iu;
const INVARIABLE = /(?:noix|anchois|jus|pois|ananas|maïs|mais|radis|riz)$|^(?:non|bio)$/i;
const NAME_WINDOW = 80;
const SAME = 0.02;

/** Mêmes longueurs que le texte d'origine : espaces insécables et apostrophes unifiés. */
const plain = (text: string) => text.replace(/[\u00a0\u202f\u2009\t]/g, " ").replace(/’/g, "'");

function numberOf(text: string): number | null {
  if (THOUSANDS.test(text)) return Number(text.replaceAll(" ", ""));
  return leadingNumber(text)?.[0] ?? null;
}

interface ReadUnit {
  unit: UnitCode | null;
  customUnit: string | null;
  text: string;
  /** Position juste après l'unité. */
  end: number;
}

/** Unité à [from] (un à quatre mots, « c. à s. ») ; une unité libre demande un mot de liaison. */
function readUnitAt(text: string, from: number): ReadUnit | null {
  let position = from;
  while (text[position] === " ") position++;
  const start = position;
  const ends: number[] = [];
  while (ends.length < 4) {
    const word = WORD.exec(text.slice(position));
    if (!word || text[position + word[0].length] === "'") break;
    ends.push(position + word[0].length);
    position += word[0].length;
    if (text[position] !== " ") break;
    position++;
  }
  for (const end of ends.reverse()) {
    const written = text.slice(start, end);
    const unit = resolveUnit(written);
    // Le point final d'une phrase n'appartient pas à l'unité (« 100 g. »).
    const kept = written.endsWith(".") && !written.slice(0, -1).includes(".") && written.length > 5 ? end - 1 : end;
    if (unit) return { unit, customUnit: null, text: text.slice(start, kept), end: kept };
    if (isCustomUnit(written) && LIAISON.test(text.slice(end))) return { unit: null, customUnit: written, text: written, end };
  }
  return null;
}

interface Named {
  candidates: number[];
  exact: boolean;
  /** Nombre de mots du nom trouvé, mots sautés compris. */
  wordCount: number;
}

/** Ingrédients dont le nom commence à [text] : le plus de mots, puis la clé la plus précise. */
function namedAt(text: string, keys: string[][][]): Named | null {
  const words = stepWords(text);
  let skipped = 0;
  while (skipped < words.length && (DESCRIPTORS.has(words[skipped]) || OTHERS.has(words[skipped]))) skipped++;
  const at = bestMatch(words, skipped, keys);
  if (at) return at;
  if (skipped >= words.length || !PARTS.has(words[skipped])) return null;
  let position = skipped + 1;
  while (position < words.length && STOP_WORDS.has(words[position])) position++;
  const whole = bestMatch(words, position, keys);
  if (whole) return { ...whole, exact: false, wordCount: skipped + 1 };
  if (!EGG_PARTS.has(words[skipped])) return null;
  const eggs = keys.flatMap((k, i) => (k[0]?.some((w) => w === "oeuf" || w === "egg") ? [i] : []));
  return eggs.length ? { candidates: eggs, exact: false, wordCount: skipped + 1 } : null;
}

function bestMatch(words: string[], start: number, keys: string[][][]): Named | null {
  if (start >= words.length) return null;
  let best: { length: number; rank: number; candidates: number[] } | null = null;
  keys.forEach((all, index) => {
    const rank = all.findIndex((key) => matchAt(words, start, key) !== null);
    if (rank < 0) return;
    const span = matchAt(words, start, all[rank])!;
    const length = span[1] + 1;
    if (best === null || length > best.length || (length === best.length && rank < best.rank)) {
      best = { length, rank, candidates: [index] };
    } else if (length === best.length && rank === best.rank) best.candidates.push(index);
  });
  const found = best as { length: number; rank: number; candidates: number[] } | null;
  return found && { candidates: found.candidates, exact: found.rank === 0, wordCount: found.length };
}

/** « le sucre (150 g) » : ingrédient dont le nom finit juste avant la parenthèse. */
function namedBefore(text: string, keys: string[][][]): Named | null {
  const words = stepWords(text);
  let best: Named | null = null;
  keys.forEach((all, index) => {
    const rank = all.findIndex((key) => words.some((_, i) => matchAt(words, i, key)?.[1] === words.length - 1));
    if (rank < 0) return;
    const length = all[rank].length;
    if (best === null || length > best.wordCount || (length === best.wordCount && rank === 0 && !best.exact)) {
      best = { candidates: [index], exact: rank === 0, wordCount: length };
    } else if (length === best.wordCount && best.exact === (rank === 0)) best.candidates.push(index);
  });
  return best;
}

/** Clés du nom, plus son dernier mot (« dark chocolate » → « chocolate »), la moins précise. */
function keysOf(name: string): string[][] {
  const keys = ingredientKeys(name);
  const tail = keys[0]?.at(-1);
  return tail !== undefined && tail.length >= 3 && !keys.some((k) => k.length === 1 && k[0] === tail) ? [...keys, [tail]] : keys;
}

/** Fin des [count] premiers mots de [text], arrêtée avant un mot de liaison (« pommes | de terre »). */
function agreeableEnd(text: string, count: number): number {
  let end = 0;
  let position = 0;
  for (let i = 0; i < count; i++) {
    const word = /^ *(\p{L}+)(')?/u.exec(text.slice(position));
    if (!word || word[2] || (i > 0 && STOP_WORDS.has(lowerNoAccents(word[1])))) break;
    position += word[0].length;
    end = position;
  }
  return end === 0 ? 0 : end + (TRAILING.exec(text.slice(end))?.[0].length ?? 0);
}

function sentenceAround(text: string, at: number): string {
  let start = 0;
  for (const m of text.matchAll(SENTENCE_END)) {
    if (m.index >= at) return text.slice(start, m.index);
    start = m.index + 1;
  }
  return text.slice(start);
}

function mentions(source: string, listed: { name: string; unit: UnitCode | null; customUnit: string | null }[]): Mention[] {
  const text = plain(source);
  const keys = listed.map((i) => keysOf(i.name));
  const out: Mention[] = [];
  for (const m of text.matchAll(QUANTITY)) {
    const start = m.index;
    const end = start + m[0].length;
    const low = numberOf(m[1]);
    const high = m[3] === undefined ? null : numberOf(m[3]);
    if (low === null || low <= 0) continue;
    const before = text.slice(0, start);
    const unit = readUnitAt(text, end);
    const weighed = unit?.unit != null && UNITS[unit.unit][0] !== "COUNT";
    if (!weighed && NOT_A_QUANTITY.test(before)) continue;
    const amountEnd = unit?.end ?? end;
    const after = text.slice(amountEnd);
    const clause = after.slice(0, NAME_WINDOW).split(CLAUSE_END)[0];
    const liaison = LIAISON.exec(clause)?.[0] ?? "";
    let named: Named | null = null;
    let nameEnd = amountEnd;
    if (unit) named = namedAt(clause.slice(liaison.length), keys);
    else if (liaison === "") {
      named = namedAt(clause, keys);
      if (named) nameEnd = amountEnd + agreeableEnd(clause, named.wordCount);
    }
    // « les 3 gousses » : l'unité seule suffit si un seul ingrédient la porte.
    if (!named && unit && !weighed && liaison === "") {
      const same = listed.flatMap((i, index) => (sameUnit(i, unit) ? [index] : []));
      if (same.length === 1) named = { candidates: same, exact: false, wordCount: 0 };
    }
    const open = before.lastIndexOf("(");
    if (!named && open >= 0 && before.slice(open + 1).trim() === "" && after.startsWith(")")) {
      named = namedBefore(before.slice(0, open).split(CLAUSE_END).pop()!, keys);
    }
    if (!named || AND_HALF.test(text.slice(nameEnd))) continue;
    // « obtenir une crème lisse » n'est pas « 1 crème » : l'article seul demande le nom entier, compté.
    if (!unit && ARTICLE.test(m[1])) {
      const counted = named.candidates.some((i) => listed[i].customUnit === null && kind(listed[i].unit) === "COUNT");
      if (!named.exact || !counted) continue;
    }
    out.push({
      start, amountEnd, nameEnd, low, high, separator: m[2] ?? "", unit: unit?.unit ?? null,
      customUnit: unit?.customUnit ?? null, unitText: unit?.text ?? "", candidates: named.candidates, exact: named.exact,
      perPortion: PER_PORTION.test(lowerNoAccents(sentenceAround(text, start))),
    });
  }
  return out;
}

const kind = (unit: UnitCode | null) => (unit === null ? "COUNT" : UNITS[unit][0]);
const base = (a: Amount) => a.value * (a.unit ? UNITS[a.unit][1] : 1);
const singularUnit = (unit: string) => stepWords(unit).join(" ");

function sameUnit(a: Omit<Amount, "value">, b: Omit<Amount, "value">): boolean {
  if (a.customUnit !== null || b.customUnit !== null) {
    return a.customUnit !== null && b.customUnit !== null && singularUnit(a.customUnit) === singularUnit(b.customUnit);
  }
  return a.unit === b.unit;
}

/** Deux quantités qui se comparent : deux masses, deux volumes, ou le même compte. */
function comparable(a: Amount, b: Amount): boolean {
  if (kind(a.unit) !== kind(b.unit)) return false;
  if (kind(a.unit) !== "COUNT") return true;
  const bare = (x: Amount) => x.customUnit === null && (x.unit === null || x.unit === "PIECE");
  return bare(a) || bare(b) || sameUnit(a, b);
}

const close = (a: number, b: number) => Math.abs(a - b) <= SAME * Math.max(a, b);

function amountOf(i: ListedQuantity): Amount | null {
  return i.quantity === null || i.quantity <= 0 ? null : { value: i.quantity, unit: i.unit, customUnit: i.customUnit };
}

/** Ingrédient désigné par la mention : le seul candidat, ou le seul de même quantité. */
function resolve(m: Mention, listed: ListedQuantity[]): { index: number; equal: boolean } | null {
  const said: Amount = { value: m.low, unit: m.unit, customUnit: m.customUnit };
  const equal = m.candidates.filter((i) => {
    const amount = amountOf(listed[i]);
    return amount !== null && comparable(amount, said) && close(base(amount), base(said));
  });
  if (equal.length > 0) return { index: equal[0], equal: true };
  return m.candidates.length === 1 ? { index: m.candidates[0], equal: false } : null;
}

// ---------------------------------------------------------------------------------------------
// Écriture

function pluralOf(word: string): string {
  if (/[sxz]$/i.test(word) || INVARIABLE.test(word)) return word;
  if (/eau$/i.test(word)) return word + "x";
  if (/(?:boc|anim)al$/i.test(word)) return word.slice(0, -2) + "aux";
  return /(?:sh|[^aeiou]ch)$/i.test(word) ? word + "es" : word + "s";
}

function singularOf(word: string): string {
  if (word.length <= 3 || INVARIABLE.test(word)) return word;
  if (/(?:bunch|dash|glass)es$/i.test(word)) return word.slice(0, -2);
  if (/bocaux$/i.test(word)) return word.slice(0, -3) + "al";
  return /[sx]$/i.test(word) && !/ss$/i.test(word) ? word.slice(0, -1) : word;
}

/** Accorde les mots de [text] si le nombre passe de singulier à pluriel, ou l'inverse. */
function agree(text: string, from: number, to: number): string {
  if (from >= 2 === to >= 2) return text;
  return text.replace(/\p{L}+/gu, (word) => (to >= 2 ? pluralOf(word) : singularOf(word)));
}

function numberText(value: number, unit: UnitCode | null, o: QuantityOptions): string {
  const text = formatQuantity(value, unit, { system: o.system, lang: o.lang });
  return new RegExp(`^(?:\\d[\\d.,]*)?(?: ?[${FRACTIONS}⅜⅝⅞])?`).exec(text)![0].trim();
}

/** Quantité écrite avec l'unité du texte : « 4 cuillères à soupe », « 1,5 kg ». */
function written(m: Mention, low: number, high: number | null, o: QuantityOptions): string {
  const last = high ?? low;
  const spelled = m.customUnit !== null || kind(m.unit) === "COUNT" || SPELLED.test(m.unitText);
  const symbol = m.unit !== null && !spelled && !["TSP", "TBSP"].includes(m.unit);
  if (symbol) {
    const end = formatQuantity(last, m.unit, { system: o.system, lang: o.lang });
    if (high === null) return end;
    const start = formatQuantity(low, m.unit, { system: o.system, lang: o.lang });
    const unitOf = (s: string) => s.replace(/^[\d.,\s½⅛¼⅜⅝¾⅞]+/, "");
    return (unitOf(start) === unitOf(end) ? numberText(low, m.unit, o) : start) + m.separator + end;
  }
  const number = (high === null ? "" : numberText(low, m.unit, o) + m.separator) + numberText(last, m.unit, o);
  if (m.unitText === "") return number;
  const first = SPELLED.test(m.unitText) || m.customUnit !== null || kind(m.unit) === "COUNT"
    ? m.unitText.replace(/^\p{L}+/u, (word) => agree(word, m.high ?? m.low, last))
    : m.unitText;
  return `${number} ${first}`;
}

interface Edit {
  start: number;
  end: number;
  text: string;
}

function apply(text: string, edits: Edit[]): string {
  let out = text;
  for (const e of [...edits].sort((a, b) => b.start - a.start)) out = out.slice(0, e.start) + e.text + out.slice(e.end);
  return out;
}

/** Remplace la mention, en accordant le nom et l'article qui l'entourent. */
function edit(source: string, m: Mention, low: number, high: number | null, o: QuantityOptions): Edit {
  let text = written(m, low, high, o);
  let end = m.amountEnd;
  if (m.nameEnd > m.amountEnd) {
    end = m.nameEnd;
    text += agree(source.slice(m.amountEnd, m.nameEnd), m.high ?? m.low, high ?? low);
  }
  return { end, ...withArticle(source, m.start, text, (high ?? low) < 2 && (m.high ?? m.low) >= 2) };
}

/** « d'une orange » → « de 2 oranges » ; « les 3 oranges » → « 1 orange ». */
function withArticle(source: string, start: number, text: string, becomesSingular: boolean): { start: number; text: string } {
  const before = plain(source.slice(0, start));
  if (/(?:^|[^\p{L}])d'$/iu.test(before)) return { start: start - 1, text: `e ${text}` };
  const article = becomesSingular ? /(?:^|[^\p{L}])(les |des |the )$/iu.exec(before)?.[1] : undefined;
  if (!article) return { start, text };
  const kept = article.toLowerCase() === "des " ? article.slice(0, 2) + " " : "";
  return { start: start - article.length, text: kept + text };
}

/**
 * Texte de l'étape avec les quantités réelles : celles de la liste, pour le nombre de personnes
 * choisi. Une quantité partielle (« 100 g de sucre » sur 150) suit la même proportion ; une quantité
 * plus grande que celle de la liste est une ancienne valeur, remplacée. Durées, températures et
 * quantités « par personne » ne changent pas.
 */
export function stepText(text: string, listed: ListedQuantity[], o: QuantityOptions = {}): string {
  const factor = o.recipeServings && o.requestedServings && o.recipeServings > 0
    ? o.requestedServings / o.recipeServings
    : 1;
  const edits: Edit[] = [];
  for (const m of mentions(text, listed)) {
    const target = resolve(m, listed);
    if (m.perPortion && !(target?.equal && m.low > 1)) continue;
    let { low, high } = m;
    if (target && !target.equal && m.exact && high === null) {
      const amount = amountOf(listed[target.index])!;
      const said: Amount = { value: low, unit: m.unit, customUnit: m.customUnit };
      if (listed[target.index].quantity !== null && comparable(amount, said) && base(said) > base(amount)) {
        low = low * base(amount) / base(said);
      }
    }
    if (factor === 1 && low === m.low) continue;
    low *= factor;
    high = high === null ? null : high * factor;
    edits.push(edit(text, m, low, high, o));
  }
  return apply(text, edits);
}

/** Même chose à partir des lignes de la base (unité pas encore lue). */
export const stepWithQuantities = (text: string, ingredients: StoredIngredient[], o: QuantityOptions = {}): string =>
  stepText(text, ingredients.map(readIngredient), o);

/**
 * Étapes à enregistrer après une modification de la liste : celles dont le texte n'a pas été touché
 * suivent les quantités ; une étape réécrite à la main ou par l'assistant reste telle quelle.
 */
export function followSteps<T extends { id: string | null; text: string }>(
  steps: T[],
  original: { ingredients: (StoredIngredient & { id: string })[]; steps: { id: string; text: string }[] },
  ingredients: (StoredIngredient & { id: string | null })[],
  lang: Lang,
): T[] {
  const before = original.ingredients.map(readIngredient);
  const after = original.ingredients.map((old) => {
    const next = ingredients.find((i) => i.id === old.id);
    return next && stepWords(next.name).join(" ") === stepWords(old.name).join(" ") ? readIngredient(next) : null;
  });
  const texts = new Map(original.steps.map((s) => [s.id, s.text]));
  return steps.map((s) =>
    s.id !== null && texts.get(s.id) === s.text ? { ...s, text: followQuantities(s.text, before, after, lang) } : s
  );
}

/**
 * Texte de l'étape après une modification de la liste : une mention de la quantité entière prend la
 * nouvelle ([before] et [after] : même longueur, null si l'ingrédient a disparu ou changé de nom),
 * une quantité partielle garde sa proportion.
 */
export function followQuantities(text: string, before: ListedQuantity[], after: (ListedQuantity | null)[], lang: Lang): string {
  const edits: Edit[] = [];
  for (const m of mentions(text, before)) {
    const target = resolve(m, before);
    if (!target) continue;
    const old = amountOf(before[target.index]);
    const next = after[target.index] ? amountOf(after[target.index]!) : null;
    if (!old || !next || (sameUnit(old, next) && old.value === next.value)) continue;
    const said: Amount = { value: m.low, unit: m.unit, customUnit: m.customUnit };
    if (!comparable(old, said) || (!target.equal && m.perPortion)) continue;
    if (comparable(old, next) && comparable(said, next)) {
      const ratio = base(next) / base(old);
      edits.push(edit(text, m, m.low * ratio, m.high === null ? null : m.high * ratio, { lang }));
    } else if (target.equal) {
      edits.push(newUnit(text, m, next, lang));
    }
  }
  return apply(text, edits);
}

/** L'unité change de nature : « 200 g de carottes » → « 3 carottes », et l'inverse. */
function newUnit(source: string, m: Mention, next: Amount, lang: Lang): Edit {
  const amount = formatQuantity(next.value, next.unit, { lang, customUnit: next.customUnit });
  const bare = next.customUnit === null && (next.unit === null || next.unit === "PIECE");
  const hadUnit = m.unitText !== "";
  const named = /^ *\p{L}/u.test(source.slice(m.amountEnd));
  if (hadUnit && bare) {
    const liaison = LIAISON.exec(plain(source.slice(m.amountEnd)))?.[0].length ?? 0;
    return { end: m.amountEnd + liaison, ...withArticle(source, m.start, liaison ? `${amount} ` : amount, false) };
  }
  if (!hadUnit && !bare && named) {
    const name = source.slice(m.amountEnd, m.nameEnd).trim();
    return { end: m.nameEnd, ...withArticle(source, m.start, `${amount} ${withLiaison(name, lang)}`, false) };
  }
  return { end: m.amountEnd, ...withArticle(source, m.start, amount, false) };
}
