// Communauté (W15), règles reprises du module shared de l'application : lignes des RPC de recherche,
// Découvrir et fiche publique (CommunityBrowseDtos), contenu figé d'une version (publicContent),
// erreurs (CommunityErrorMapper), auteurs masqués (BlockedAuthors), copie privée (CommunityCopies).

export interface CommunityCard {
  family_id: string;
  family_title: string;
  variant_count: number;
  variant_id: string;
  title: string;
  author_pseudo: string | null;
  verified: boolean;
  official: boolean;
  rating_avg: number | null;
  rating_count: number;
  image_path: string | null;
  thumb_path: string | null;
  tags: string[];
  total_time: number | null;
  difficulty: string | null;
  category_key?: string | null;
  category_label?: string | null;
  category_tag?: string | null;
  section?: string | null;
}

export interface CategoryRow {
  key: string;
  label: string;
  tag: string;
  cards: CommunityCard[];
}

export interface DiscoverFeed {
  forYou: CommunityCard[];
  popularToday: CommunityCard[];
  popularWeek: CommunityCard[];
  newest: CommunityCard[];
}

/** Ligne reçue → carte, avec les valeurs par défaut des DTO (variant_count 1, tags vides…). */
export function card(raw: Record<string, unknown>): CommunityCard {
  const num = (v: unknown) => (typeof v === "number" && Number.isFinite(v) ? v : null);
  const str = (v: unknown) => (typeof v === "string" ? v : null);
  return {
    family_id: String(raw.family_id ?? ""),
    family_title: String(raw.family_title ?? ""),
    variant_count: num(raw.variant_count) ?? 1,
    variant_id: String(raw.variant_id ?? ""),
    title: String(raw.title ?? ""),
    author_pseudo: str(raw.author_pseudo),
    verified: raw.verified === true,
    official: raw.official === true,
    rating_avg: num(raw.rating_avg),
    rating_count: num(raw.rating_count) ?? 0,
    image_path: str(raw.image_path),
    thumb_path: str(raw.thumb_path),
    tags: Array.isArray(raw.tags) ? raw.tags.filter((t): t is string => typeof t === "string") : [],
    total_time: num(raw.total_time),
    difficulty: str(raw.difficulty),
    category_key: str(raw.category_key),
    category_label: str(raw.category_label),
    category_tag: str(raw.category_tag),
    section: str(raw.section),
  };
}

/** Catégories dans l'ordre reçu (déjà triées par le serveur). */
export function categoryRows(rows: CommunityCard[]): CategoryRow[] {
  const out = new Map<string, CategoryRow>();
  for (const c of rows) {
    if (!c.category_key) continue;
    const row = out.get(c.category_key) ??
      { key: c.category_key, label: c.category_label ?? c.category_key, tag: c.category_tag ?? c.category_key, cards: [] };
    row.cards.push(c);
    out.set(c.category_key, row);
  }
  return [...out.values()];
}

export function discoverFeed(rows: CommunityCard[]): DiscoverFeed {
  const of = (section: string) => rows.filter((c) => c.section === section);
  return { forYou: of("for_you"), popularToday: of("popular_day"), popularWeek: of("popular_week"), newest: of("new") };
}

// --- Auteurs masqués (sur cet appareil, en minuscules) -----------------------------------------

export function isBlocked(blocked: Set<string>, pseudo: string | null): boolean {
  return pseudo !== null && blocked.has(pseudo.toLowerCase());
}

export function withoutBlocked(cards: CommunityCard[], blocked: Set<string>): CommunityCard[] {
  return cards.filter((c) => !isBlocked(blocked, c.author_pseudo));
}

export function rowsWithoutBlocked(rows: CategoryRow[], blocked: Set<string>): CategoryRow[] {
  return rows.map((r) => ({ ...r, cards: withoutBlocked(r.cards, blocked) })).filter((r) => r.cards.length > 0);
}

export function feedWithoutBlocked(feed: DiscoverFeed, blocked: Set<string>): DiscoverFeed {
  return {
    forYou: withoutBlocked(feed.forYou, blocked),
    popularToday: withoutBlocked(feed.popularToday, blocked),
    popularWeek: withoutBlocked(feed.popularWeek, blocked),
    newest: withoutBlocked(feed.newest, blocked),
  };
}

// --- Contenu figé d'une version -----------------------------------------------------------------

export interface PublicIngredient {
  group: string | null;
  quantity: number | null;
  quantity_max: number | null;
  unit: string | null;
  name: string;
  note: string | null;
}

export interface PublicContent {
  title: string;
  description: string | null;
  notes: string | null;
  servings: number | null;
  prep_time: number | null;
  cook_time: number | null;
  total_time: number | null;
  difficulty: string | null;
  cuisine: string | null;
  tags: string[];
  diet_flags: string[];
  language: string | null;
  origin: string | null;
  source_url: string | null;
  source_name: string | null;
  ingredients: PublicIngredient[];
  steps: { text: string; timer_seconds: number | null }[];
  thumb_path: string | null;
  image_credit: { author: string | null; license: string | null; url: string | null } | null;
}

function text(v: unknown): string | null {
  if (typeof v === "number" && Number.isFinite(v)) return String(v);
  if (typeof v !== "string") return null;
  const t = v.trim();
  return t === "" ? null : t;
}

function number(v: unknown): number | null {
  const t = text(v);
  if (t === null) return null;
  const n = Number(t);
  return Number.isFinite(n) ? n : null;
}

/** Contenu JSON écrit par community-publish, lu avec tolérance (texte seul accepté pour un ingrédient ou une étape). */
export function publicContent(raw: unknown, fallbackTitle: string): PublicContent {
  const obj = raw && typeof raw === "object" && !Array.isArray(raw) ? raw as Record<string, unknown> : {};
  const int = (k: string) => {
    const n = number(obj[k]);
    return n === null ? null : Math.trunc(n);
  };
  const strings = (k: string) => (Array.isArray(obj[k]) ? (obj[k] as unknown[]).map(text).filter((s): s is string => s !== null) : []);
  const ingredients = (Array.isArray(obj.ingredients) ? obj.ingredients : []).map((item): PublicIngredient | null => {
    if (item && typeof item === "object") {
      const i = item as Record<string, unknown>;
      const name = text(i.name);
      return name === null ? null : {
        group: text(i.group_name), quantity: number(i.quantity), quantity_max: number(i.quantity_max), unit: text(i.unit), name, note: text(i.note),
      };
    }
    const name = text(item);
    return name === null ? null : { group: null, quantity: null, quantity_max: null, unit: null, name, note: null };
  }).filter((i): i is PublicIngredient => i !== null);
  const steps = (Array.isArray(obj.steps) ? obj.steps : []).map((item) => {
    if (item && typeof item === "object") {
      const s = item as Record<string, unknown>;
      const t = text(s.text);
      const timer = number(s.timer_seconds);
      return t === null ? null : { text: t, timer_seconds: timer === null ? null : Math.trunc(timer) };
    }
    const t = text(item);
    return t === null ? null : { text: t, timer_seconds: null };
  }).filter((s): s is { text: string; timer_seconds: number | null } => s !== null);
  const credit = obj.image_credit && typeof obj.image_credit === "object" ? obj.image_credit as Record<string, unknown> : null;
  return {
    title: text(obj.title) ?? fallbackTitle,
    description: text(obj.description),
    notes: text(obj.notes),
    servings: int("servings"),
    prep_time: int("prep_time"),
    cook_time: int("cook_time"),
    total_time: int("total_time"),
    difficulty: text(obj.difficulty),
    cuisine: text(obj.cuisine),
    tags: strings("tags"),
    diet_flags: strings("diet_flags"),
    language: text(obj.language),
    origin: text(obj.origin),
    source_url: text(obj.source_url),
    source_name: text(obj.source_name),
    ingredients,
    steps,
    thumb_path: text(obj.thumb_path),
    image_credit: credit ? { author: text(credit.author), license: text(credit.license), url: text(credit.url) } : null,
  };
}

// --- Erreurs ------------------------------------------------------------------------------------

export type CommunityError =
  | "PSEUDO_REQUIRED" | "PSEUDO_INVALID" | "PSEUDO_RESERVED" | "PSEUDO_TAKEN" | "NOT_SYNCED" | "NEED_INGREDIENTS"
  | "NEED_STEPS" | "INCOMPLETE" | "LIMIT" | "NOT_FOUND" | "NOT_ELIGIBLE" | "OWN_RECIPE" | "ALREADY_REVIEWED"
  | "NOT_REVIEWABLE" | "NOT_ADMIN" | "ACCOUNT_REQUIRED" | "UNAUTHORIZED" | "AI" | "NETWORK" | "UNKNOWN";

/** Message d'une exception levée par une fonction SQL (texte de l'erreur PostgREST). */
export function errorFromDatabase(message: string | null | undefined): CommunityError {
  const t = message ?? "";
  const rules: [string, CommunityError][] = [
    ["pseudo_invalid", "PSEUDO_INVALID"], ["pseudo_reserved", "PSEUDO_RESERVED"], ["pseudo_taken", "PSEUDO_TAKEN"],
    ["not_authenticated", "UNAUTHORIZED"], ["not_eligible", "NOT_ELIGIBLE"], ["own_recipe", "OWN_RECIPE"],
    ["already_reviewed", "ALREADY_REVIEWED"], ["not_reviewable", "NOT_REVIEWABLE"], ["not_admin", "NOT_ADMIN"],
    ["account_required", "ACCOUNT_REQUIRED"], ["not_found", "NOT_FOUND"],
  ];
  return rules.find(([needle]) => t.includes(needle))?.[1] ?? "UNKNOWN";
}

/** Code d'erreur de `community-publish` (corps `{error, hint, retry_after_s}`). */
export function errorFromFunction(code: string | null | undefined, hint: string | null | undefined): CommunityError {
  switch (code) {
    case "PSEUDO_REQUIRED": return "PSEUDO_REQUIRED";
    case "NOT_SYNCED": return "NOT_SYNCED";
    case "CONTENT_INCOMPLETE": return hint === "ingredients" ? "NEED_INGREDIENTS" : hint === "steps" ? "NEED_STEPS" : "INCOMPLETE";
    case "PUBLISH_LIMIT": return "LIMIT";
    case "NOT_FOUND": return "NOT_FOUND";
    case "UNAUTHORIZED": return "UNAUTHORIZED";
    case "ACCOUNT_REQUIRED": return "ACCOUNT_REQUIRED";
    case "AI_UNAVAILABLE": case "AI_TIMEOUT": case "AI_INVALID_RESPONSE": return "AI";
    default: return "UNKNOWN";
  }
}

export const REPORT_REASONS = ["COPYRIGHT", "INAPPROPRIATE", "DANGEROUS", "SPAM", "OTHER"] as const;
export type ReportReason = (typeof REPORT_REASONS)[number];
export const REVIEW_REASONS = ["QUANTITIES", "MISSING_STEP", "DUPLICATE", "NOT_A_RECIPE", "INAPPROPRIATE"] as const;
export const MAX_REPORT_NOTE = 500;

/** « D'après @pseudo » suivi de la source d'origine (CommunityCopies.attribution), 200 caractères au plus. */
export function copyAttribution(author: string | null, source: string | null, lang: "fr" | "en"): string {
  const from = author ? (lang === "fr" ? `D’après @${author}` : `From @${author}`) : (lang === "fr" ? "D’après la communauté" : "From the community");
  return [from, source?.trim() || null].filter(Boolean).join(" · ").slice(0, 200);
}
