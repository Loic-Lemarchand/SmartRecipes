// Photo libre de droits choisie depuis la fiche, comme dans l'application (FreeImageSearch.searchExact,
// WikimediaPhotos, WikiMatch) : le plat sur Wikipédia d'abord (Wikidata P18, Wikimedia Commons :
// domaine public, CC0, CC BY, CC BY-SA, auteur crédité), puis Openverse (CC0 et domaine public). Le
// texte cherché est exactement celui affiché, jamais reformulé. Seuls les mots cherchés partent vers
// ces services. Tests des règles : freephotos_test.ts (cas de WikiMatchTest).

export interface FreeImage {
  id: string;
  title: string | null;
  /** Image à télécharger (Openverse : copie servie par Openverse ; Commons : upload.wikimedia.org). */
  url: string;
  thumbnail: string;
  creator: string | null;
  /** `cc0`, `pdm` ou le nom court de la licence (« CC BY-SA 4.0 »). */
  license: string;
  provider: string | null;
  /** Page de la photo chez sa source (lien du crédit). */
  landingUrl: string | null;
}

export interface WikiQuery {
  text: string;
  language: string;
  generic: boolean;
}

export const OPENVERSE = "https://api.openverse.org/v1/images";
const WIKIDATA = "https://www.wikidata.org/w/api.php";
const COMMONS = "https://commons.wikimedia.org/w/api.php";
export const WIKIMEDIA_PREFIX = "wikimedia:";
const PROVIDER = "Wikimedia Commons";
const PAGE_SIZE = 20;
const MAX_QUERIES = 5;
const MAX_AUTHOR = 80;
const CC_BY = /^CC BY(-SA)? \d\.\d$/i;
const PHOTO_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);

const STOP_WORDS = new Set([
  "a", "au", "aux", "d", "de", "des", "du", "en", "et", "l", "la", "le", "les", "un", "une", "ou", "sur",
  "pour", "par", "avec", "facon", "style", "the", "of", "with", "and", "an", "in", "my", "mon", "ma", "mes",
  "recette", "recettes", "recipe", "recipes", "vrai", "vraie", "vrais", "vraies", "meilleur", "meilleure",
  "meilleurs", "meilleures", "best", "easy", "simple", "simples", "facile", "faciles", "rapide", "rapides",
  "quick", "express", "maison", "homemade", "ultime", "ultimes", "classique", "classiques", "traditionnel",
  "traditionnelle", "mamie", "grand", "mere",
]);

const DISH_WORDS = new Set([
  "plat", "met", "culinaire", "recette", "dessert", "patisserie", "gateau", "biscuit", "tarte", "tourte",
  "soupe", "potage", "veloute", "sauce", "salade", "pain", "viennoiserie", "confiserie", "entree", "cuisine",
  "crepe", "galette", "quiche", "ragout", "gratin", "beignet", "friandise", "sandwich", "pizza", "boisson",
  "cocktail", "omelette", "curry", "dish", "cake", "pastry", "soup", "bread", "cookie", "stew", "pasta",
  "beverage", "drink", "recipe", "pie", "tart", "confectionery", "snack", "salad",
]);

function normalize(text: string): string {
  return text.toLowerCase().replace(/œ/g, "oe").replace(/æ/g, "ae").normalize("NFD").replace(/\p{M}+/gu, "");
}

const singular = (w: string) => (w.length > 3 && (w.endsWith("s") || w.endsWith("x")) ? w.slice(0, -1) : w);

/** Mots significatifs : minuscules sans accents, mots vides retirés, au singulier. */
export function words(text: string): string[] {
  return normalize(text).split(/[^a-z0-9]+/).filter((w) => w !== "" && !STOP_WORDS.has(w)).map(singular);
}

/** Requêtes : préfixes du titre de 3 puis 2 mots significatifs, mots-clés anglais, puis le premier mot. */
export function wikiQueries(title: string, language: string, englishKeywords: string[] = []): WikiQuery[] {
  const keywords = englishKeywords.map((k) => k.trim()).filter((k) => k !== "")
    .map((text) => ({ text, language: "en", generic: false }));
  const tokens = title.split(/[,(:;/]/)[0].trim().split(/\s+/).filter((t) => t.trim() !== "");
  const significant = tokens.map((_, i) => i).filter((i) => words(tokens[i]).length > 0);
  if (significant.length === 0) return keywords;
  const start = significant[0];
  const prefix = (count: number) => tokens.slice(start, significant[count - 1] + 1).join(" ");
  const long = [3, 2].filter((n) => n <= significant.length).map((n) => ({ text: prefix(n), language, generic: false }));
  const head = { text: prefix(1), language, generic: significant.length > 1 };
  const ordered = head.generic ? [...long, ...keywords, head] : [...long, head, ...keywords];
  const seen = new Set<string>();
  return ordered.filter((q) => {
    const key = `${q.text.toLowerCase()}|${q.language}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  }).slice(0, MAX_QUERIES);
}

/** Description Wikidata d'un plat, d'un dessert, d'une boisson… */
export function isDish(description: string | null | undefined): boolean {
  return !!description && normalize(description).split(/[^a-z]+/).some((w) => DISH_WORDS.has(singular(w)));
}

/** Le nom trouvé ne doit contenir que des mots de la requête ou du titre (« Tori » ≠ « Torino »). */
export function matches(found: string, allowed: Set<string>): boolean {
  const w = words(found);
  return w.length > 0 && w.every((x) => allowed.has(x));
}

/** Licence acceptée, sous la forme gardée avec la photo ; null : refusée (GFDL, Art Libre…). */
export function license(shortName: string | null | undefined): string | null {
  const name = (shortName ?? "").trim();
  const lower = name.toLowerCase();
  if (lower === "cc0" || lower.startsWith("cc0 ")) return "cc0";
  if (lower.startsWith("public domain") || lower === "pd" || lower.startsWith("pd-")) return "pdm";
  if (CC_BY.test(name)) return name.toUpperCase();
  return null;
}

/** Auteur Commons (souvent du HTML) en texte simple et court. */
export function plainText(html: string | null | undefined): string | null {
  if (html === null || html === undefined) return null;
  const text = html.replace(/<[^>]+>/g, " ")
    .replace(/&amp;/g, "&").replace(/&quot;/g, "\"").replace(/&#0?39;/g, "'")
    .replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&nbsp;/g, " ")
    .replace(/\s+/g, " ").trim();
  if (!text) return null;
  return text.length > MAX_AUTHOR ? text.slice(0, MAX_AUTHOR - 1).trimEnd() + "…" : text;
}

/** Miniature Commons d'une autre largeur (seules les largeurs standard sont servies). */
export function resized(thumbUrl: string, width: number): string {
  const clean = thumbUrl.split("?")[0];
  return clean.replace(/\/\d+px-/, `/${width}px-`);
}

// ---------------------------------------------------------------------------------------------
// Recherche (navigateur)

type Fetch = typeof fetch;

async function json(get: Fetch, url: string): Promise<Record<string, unknown>> {
  const res = await get(url, { headers: { Accept: "application/json" } });
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  return await res.json() as Record<string, unknown>;
}

// deno-lint-ignore no-explicit-any
type Json = any;

/** Openverse : CC0 et domaine public, contenu adulte exclu. Lève une erreur si le service ne répond pas. */
export async function openverse(get: Fetch, query: string, page = 1): Promise<FreeImage[]> {
  const q = encodeURIComponent(query.trim());
  const body: Json = await json(get, `${OPENVERSE}/?q=${q}&license=cc0,pdm&mature=false&page_size=${PAGE_SIZE}&page=${page}`);
  const results: Json[] = Array.isArray(body?.results) ? body.results : [];
  return results.filter((r) => typeof r?.id === "string" && typeof r?.url === "string" && r.url.startsWith("https://"))
    .map((r) => ({
      id: r.id,
      title: typeof r.title === "string" ? r.title : null,
      // Copie pleine taille servie par Openverse : la source d'origine (Flickr…) n'autorise pas le site à la lire.
      url: `${OPENVERSE}/${encodeURIComponent(r.id)}/thumb/?full_size=true`,
      thumbnail: `${OPENVERSE}/${encodeURIComponent(r.id)}/thumb/`,
      creator: typeof r.creator === "string" ? r.creator : null,
      license: typeof r.license === "string" ? r.license : "cc0",
      provider: typeof r.provider === "string" ? r.provider : null,
      landingUrl: typeof r.foreign_landing_url === "string" ? r.foreign_landing_url : null,
    }));
}

/** Photos du plat sur Wikipédia ; [specific] le plat, [generic] sa catégorie. Jamais d'erreur. */
export async function wikimedia(get: Fetch, title: string, language: string): Promise<{ specific: FreeImage[]; generic: FreeImage[] }> {
  const none = { specific: [], generic: [] };
  const lang = /^[a-z]{2,3}$/.test(language) ? language : "en";
  try {
    const titleWords = new Set(words(title));
    for (const query of wikiQueries(title, lang)) {
      const allowed = new Set([...words(query.text), ...(query.language === lang ? titleWords : [])]);
      const search: Json = await json(get,
        `${WIKIDATA}?action=wbsearchentities&format=json&origin=*&type=item&limit=5&language=${query.language}` +
          `&uselang=${query.language}&search=${encodeURIComponent(query.text)}`);
      const hits = (Array.isArray(search?.search) ? search.search : [])
        .map((h: Json) => ({
          id: String(h?.id ?? ""), label: String(h?.label ?? ""), description: typeof h?.description === "string" ? h.description : null,
          match: typeof h?.match?.text === "string" ? h.match.text : String(h?.label ?? ""),
        }))
        .filter((h: { id: string; description: string | null; match: string }) => h.id && isDish(h.description) && matches(h.match, allowed))
        .slice(0, 2);
      const files: { label: string; file: string }[] = [];
      for (const hit of hits) {
        const claims: Json = await json(get, `${WIKIDATA}?action=wbgetclaims&format=json&origin=*&property=P18&entity=${encodeURIComponent(hit.id)}`);
        const file = (claims?.claims?.P18 ?? []).map((c: Json) => c?.mainsnak?.datavalue?.value).find((v: unknown) => typeof v === "string");
        if (file) files.push({ label: hit.label, file });
      }
      const images = await commons(get, files, lang);
      if (images.length > 0) return query.generic ? { specific: [], generic: images } : { specific: images, generic: [] };
    }
  } catch {
    // Service indisponible ou refus : Openverse prend le relais.
  }
  return none;
}

async function commons(get: Fetch, files: { label: string; file: string }[], language: string): Promise<FreeImage[]> {
  if (files.length === 0) return [];
  const titles = files.map((f) => `File:${f.file}`).join("|");
  const body: Json = await json(get,
    `${COMMONS}?action=query&format=json&formatversion=2&origin=*&prop=imageinfo&iiprop=url%7Cextmetadata%7Cmime` +
      `&iiurlwidth=1280&iiextmetadatafilter=LicenseShortName%7CArtist%7CCredit&iiextmetadatalanguage=${language}` +
      `&titles=${encodeURIComponent(titles)}`);
  const pages = new Map<string, Json>();
  for (const page of body?.query?.pages ?? []) {
    if (typeof page?.title === "string") pages.set(page.title.replace(/^File:/, "").replace(/_/g, " "), page);
  }
  const out: FreeImage[] = [];
  for (const { label, file } of files) {
    const info = pages.get(file.replace(/_/g, " "))?.imageinfo?.[0];
    if (!info || !PHOTO_TYPES.has(info.mime)) continue;
    const meta = (name: string) => info.extmetadata?.[name]?.value as string | undefined;
    const lic = license(meta("LicenseShortName"));
    if (!lic) continue;
    const author = plainText(meta("Artist")) ?? plainText(meta("Credit"));
    if (author === null && lic !== "cc0" && lic !== "pdm") continue;
    const photo: string | undefined = info.thumburl ?? info.url;
    if (!photo || !photo.startsWith("https://")) continue;
    out.push({
      id: `${WIKIMEDIA_PREFIX}${file}`, title: label || null, url: photo.split("?")[0], thumbnail: resized(photo, 330),
      creator: author, license: lic, provider: PROVIDER, landingUrl: typeof info.descriptionurl === "string" ? info.descriptionurl : null,
    });
  }
  return out;
}

/**
 * Choix manuel : exactement le texte affiché. Page 1 : Wikipédia en tête, puis Openverse, puis les
 * photos génériques ; page suivante : Openverse seul. Openverse en panne mais Wikipédia trouvé : ses
 * photos suffisent ; sinon l'erreur remonte.
 */
export async function searchExact(get: Fetch, query: string, language: string, page = 1): Promise<FreeImage[]> {
  const text = query.trim();
  if (page > 1) return openverse(get, text, page);
  const [wiki, open] = await Promise.all([
    wikimedia(get, text, language),
    openverse(get, text).then((images) => ({ images }), (error: unknown) => ({ error })),
  ]);
  if ("error" in open && wiki.specific.length === 0 && wiki.generic.length === 0) throw open.error;
  const images = [...wiki.specific, ...("images" in open ? open.images : []), ...wiki.generic];
  const seen = new Set<string>();
  return images.filter((i) => !seen.has(i.id) && (seen.add(i.id), true));
}
