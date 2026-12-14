// Réglages propres à cet appareil, comme les SharedPreferences de l'application : disposition et tri
// de la bibliothèque, filtre « Pour mon foyer », IA avancée (activée par défaut).
import type { SortOrder } from "@shared/library.ts";

const KEY = "mijote.device";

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
const PRICES = "mijote.prices";
const ADJUST = "mijote.priceAdjust";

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
