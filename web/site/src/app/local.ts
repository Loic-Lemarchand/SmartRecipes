// Réglages propres à cet appareil, comme les SharedPreferences de l'application : disposition et tri
// de la bibliothèque, filtre « Pour mon foyer », IA avancée (activée par défaut).
import type { SortOrder } from "@shared/library.ts";
import { clampAdjust } from "@shared/pricing.ts";
import type { SavedCommunityPicks, SavedTonight } from "@shared/tonight.ts";

const KEY = "faitout.device";

export interface DeviceSettings {
  layout: "GRID" | "LIST";
  sort: SortOrder;
  householdOnly: boolean;
  heavyAi: boolean;
}

const DEFAULTS: DeviceSettings = { layout: "GRID", sort: "RECENT", householdOnly: false, heavyAi: true };
const SORTS: SortOrder[] = ["RECENT", "ALPHABETICAL", "MOST_COOKED", "FASTEST"];

export function readDevice(): DeviceSettings {
  try {
    const raw = JSON.parse(localStorage.getItem(KEY) ?? "{}") as Partial<DeviceSettings>;
    return {
      layout: raw.layout === "LIST" ? "LIST" : "GRID",
      sort: SORTS.includes(raw.sort as SortOrder) ? raw.sort as SortOrder : DEFAULTS.sort,
      householdOnly: raw.householdOnly === true,
      heavyAi: raw.heavyAi !== false,
    };
  } catch {
    return { ...DEFAULTS };
  }
}

export function writeDevice(patch: Partial<DeviceSettings>): DeviceSettings {
  const next = { ...readDevice(), ...patch };
  try {
    localStorage.setItem(KEY, JSON.stringify(next));
  } catch {
    // Stockage refusé (navigation privée) : le réglage vaut pour cette visite.
  }
  return next;
}

// Prix saisis (« Je paie plutôt… ») et « Mes prix par rapport à la moyenne » : gardés sur l'appareil,
// comme dans l'application (euros par unité du catalogue, par clé d'ingrédient).
const PRICES = "faitout.prices";
const ADJUST = "faitout.priceAdjust";

export function readUserPrices(): Record<string, number> {
  try {
    const raw = JSON.parse(localStorage.getItem(PRICES) ?? "{}") as Record<string, unknown>;
    return Object.fromEntries(Object.entries(raw).filter((e): e is [string, number] => typeof e[1] === "number" && e[1] > 0));
  } catch {
    return {};
  }
}

/** Prix pour `key` ; null ou ≤ 0 : revenir à la moyenne. */
export function writeUserPrice(key: string, price: number | null): Record<string, number> {
  const next = readUserPrices();
  if (price === null || !(price > 0)) delete next[key];
  else next[key] = price;
  try {
    localStorage.setItem(PRICES, JSON.stringify(next));
  } catch {
    // Stockage refusé : le prix vaut pour cette visite.
  }
  return next;
}

export function readPriceAdjust(): number {
  const value = Number(localStorage.getItem(ADJUST) ?? "0");
  return Number.isFinite(value) ? value : 0;
}

/** « Mes prix par rapport à la moyenne » (−50 à +50 %), réglé dans Compte. */
export function writePriceAdjust(percent: number): number {
  const value = clampAdjust(percent);
  try {
    localStorage.setItem(ADJUST, String(value));
  } catch {
    // Stockage refusé : le réglage vaut pour cette visite.
  }
  return value;
}

// Ordre des rayons de « mon magasin » (AisleOrder de l'application) : gardé sur l'appareil.
const AISLE_ORDER = "faitout.aisleOrder";

export function readAisleOrder(): string[] {
  try {
    const raw = JSON.parse(localStorage.getItem(AISLE_ORDER) ?? "[]") as unknown;
    return Array.isArray(raw) ? raw.filter((a): a is string => typeof a === "string") : [];
  } catch {
    return [];
  }
}

export function writeAisleOrder(order: string[] | null) {
  try {
    if (order === null) localStorage.removeItem(AISLE_ORDER);
    else localStorage.setItem(AISLE_ORDER, JSON.stringify(order));
  } catch {
    // Stockage refusé : l'ordre vaut pour cette visite.
  }
}

// « Mon frigo dans les courses » (PantryPrefs de l'application) : réglage de l'appareil, actif par défaut.
const USE_FRIDGE = "faitout.useFridge";

export function readUseFridge(): boolean {
  return localStorage.getItem(USE_FRIDGE) !== "false";
}

export function writeUseFridge(value: boolean) {
  try {
    localStorage.setItem(USE_FRIDGE, String(value));
  } catch {
    // Stockage refusé : le réglage vaut pour cette visite.
  }
}

// Recette épinglée terminée (PinnedRecipes de l'application) : demander, désépingler ou garder.
const AFTER_COOKING = "faitout.afterCooking";
export const AFTER_COOKING_CHOICES = ["ASK", "UNPIN", "KEEP"] as const;
export type AfterCooking = typeof AFTER_COOKING_CHOICES[number];

export function readAfterCooking(): AfterCooking {
  try {
    const raw = localStorage.getItem(AFTER_COOKING);
    return AFTER_COOKING_CHOICES.find((c) => c === raw) ?? "ASK";
  } catch {
    return "ASK";
  }
}

export function writeAfterCooking(value: AfterCooking): AfterCooking {
  try {
    localStorage.setItem(AFTER_COOKING, value);
  } catch {
    // Stockage refusé : la question sera reposée.
  }
  return value;
}

// « Ce soir ? » choisi par l'IA (TonightIdeas de l'application) : gardé pour la journée.
const TONIGHT = "faitout.tonight";

export function readTonight(): SavedTonight | null {
  try {
    const raw = JSON.parse(localStorage.getItem(TONIGHT) ?? "null") as Partial<SavedTonight> | null;
    return raw && typeof raw.day === "string" && typeof raw.user === "string" && Array.isArray(raw.ideas)
      ? { day: raw.day, user: raw.user, locale: String(raw.locale ?? ""), at: Number(raw.at) || 0, ideas: raw.ideas }
      : null;
  } catch {
    return null;
  }
}

export function writeTonight(value: SavedTonight): SavedTonight {
  try {
    localStorage.setItem(TONIGHT, JSON.stringify(value));
  } catch {
    // Stockage refusé : le choix vaut pour cette visite.
  }
  return value;
}

// Communauté choisie par l'IA (CommunityIdeas de l'application) : gardée pour la semaine.
const COMMUNITY_PICKS = "faitout.communityPicks";

export function readCommunityPicks(): SavedCommunityPicks | null {
  try {
    const raw = JSON.parse(localStorage.getItem(COMMUNITY_PICKS) ?? "null") as SavedCommunityPicks | null;
    return raw && typeof raw.week === "string" && Array.isArray(raw.forYou) && Array.isArray(raw.thisWeek) ? raw : null;
  } catch {
    return null;
  }
}

export function writeCommunityPicks(value: SavedCommunityPicks): SavedCommunityPicks {
  try {
    localStorage.setItem(COMMUNITY_PICKS, JSON.stringify(value));
  } catch {
    // Stockage refusé : le choix vaut pour cette visite.
  }
  return value;
}

// Communauté : auteurs masqués (BlockedAuthors, pseudos en minuscules) et règles acceptées
// (CommunityRules), sur cet appareil comme dans l'application.
const BLOCKED = "faitout.blockedAuthors";
const RULES = "faitout.communityRules";

export function readBlocked(): Set<string> {
  try {
    const raw = JSON.parse(localStorage.getItem(BLOCKED) ?? "[]") as unknown;
    return new Set(Array.isArray(raw) ? raw.filter((p): p is string => typeof p === "string").map((p) => p.toLowerCase()) : []);
  } catch {
    return new Set();
  }
}

export function writeBlocked(next: Set<string>): Set<string> {
  try {
    localStorage.setItem(BLOCKED, JSON.stringify([...next]));
  } catch {
    // Stockage refusé : vaut pour cette visite.
  }
  return next;
}

export function readRulesAccepted(): boolean {
  try {
    return localStorage.getItem(RULES) === "1";
  } catch {
    return false;
  }
}

export function writeRulesAccepted() {
  try {
    localStorage.setItem(RULES, "1");
  } catch {
    // Stockage refusé : les règles seront redemandées.
  }
}
