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
