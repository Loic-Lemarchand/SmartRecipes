// Mon frigo : aliments gardés dans les préférences du compte (`user_preferences.fridge_items`,
// synchronisées avec l'application), et réglage « Mon frigo dans les courses » de l'appareil.
import { useCallback, useRef, useState } from "react";
import { inFridge, withBought } from "@shared/fridge.ts";
import type { Selection } from "@shared/shopping.ts";
import { savePreferences } from "./data.ts";
import { readUseFridge, writeUseFridge } from "./local.ts";
import { useSession } from "./session.tsx";
import { useShared } from "./ui.tsx";

export function useFridge() {
  const { db, user } = useSession();
  const { prefs, setPrefs } = useShared();
  const latest = useRef(prefs);
  latest.current = prefs;
  const [enabled, setEnabledState] = useState(readUseFridge);

  /** Modifie la liste et l'enregistre ; revient en arrière si l'enregistrement échoue. */
  const update = useCallback(async (transform: (items: string[]) => string[]) => {
    const before = latest.current;
    const next = { ...before, fridge_items: transform(before.fridge_items).slice(0, 200) };
    latest.current = next;
    setPrefs(next);
    try {
      const saved = await savePreferences(db, user.id, next);
      if (!before.id) setPrefs({ ...latest.current, id: saved.id });
    } catch (e) {
      latest.current = before;
      setPrefs(before);
      throw e;
    }
  }, [db, user.id, setPrefs]);

  const setEnabled = (value: boolean) => {
    writeUseFridge(value);
    setEnabledState(value);
  };

  /** Clés à ne pas ajouter aux courses (vide si le réglage est coupé). */
  const skipped = (selections: Selection[]) => (enabled ? inFridge(selections, prefs.fridge_items) : new Set<string>());

  /** Range les achats dans Mon frigo (si le réglage est actif) ; renvoie le nombre d'aliments ajoutés. */
  const store = async (bought: string[]): Promise<number> => {
    if (!enabled || bought.length === 0) return 0;
    const before = latest.current.fridge_items.length;
    let after = before;
    await update((items) => {
      const next = withBought(items, bought);
      after = next.length;
      return next;
    });
    return after - before;
  };

  return { items: prefs.fridge_items, enabled, setEnabled, update, skipped, store };
}
