// L'application s'appelait « Mijote » jusqu'au 2027-01-02. Les données gardées dans le navigateur
// (connexion, langue, réglages, mode cuisine, brouillons) portaient ce nom : elles passent sous
// « faitout » au démarrage, sinon chacun serait déconnecté et perdrait ses réglages.
// À importer en premier dans main.tsx, avant tout module qui lit le stockage.

const OLD = /^mijote(?=[.-])/;

/** Renomme les clés `mijote.*` et `mijote-*` en `faitout…` ; une clé déjà présente est gardée. */
export function renameStorageKeys(store: Storage): void {
  const keys = Array.from({ length: store.length }, (_, i) => store.key(i)).filter((k): k is string => k !== null);
  for (const key of keys.filter((k) => OLD.test(k))) {
    const next = key.replace(OLD, "faitout");
    const value = store.getItem(key);
    // L'ancienne valeur part d'abord : un stockage presque plein ne peut pas contenir les deux.
    store.removeItem(key);
    if (value === null || store.getItem(next) !== null) continue;
    try {
      store.setItem(next, value);
    } catch {
      store.setItem(key, value);
    }
  }
}

for (const name of ["localStorage", "sessionStorage"] as const) {
  try {
    const store = (globalThis as { document?: unknown }).document ? globalThis[name] : null;
    if (store) renameStorageKeys(store);
  } catch { /* stockage bloqué par le navigateur : rien à reprendre */ }
}
