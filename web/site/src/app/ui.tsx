// Briques communes de l'espace connecté : chargement, erreurs, recettes en cache, sélecteur.
import {
  createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode,
} from "react";
import { lowerNoAccents } from "@shared/ingredients.ts";
import { getPreferences, listRecipes, type Preferences, type RecipeSummary } from "./data.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";

export type Load<T> =
  | { status: "loading" }
  | { status: "error" }
  | { status: "ready"; data: T };

/** Charge une donnée ; `reload` relance. Une réponse arrivée après un changement est ignorée. */
export function useLoad<T>(load: () => Promise<T>, deps: unknown[]): [Load<T>, () => void, (data: T) => void] {
  const [state, setState] = useState<Load<T>>({ status: "loading" });
  const [tick, setTick] = useState(0);
  useEffect(() => {
    let alive = true;
    setState((s) => (s.status === "ready" ? s : { status: "loading" }));
    load().then(
      (data) => alive && setState({ status: "ready", data }),
      () => alive && setState({ status: "error" }),
    );
    return () => {
      alive = false;
    };
  }, [...deps, tick]);
  const reload = useCallback(() => setTick((n) => n + 1), []);
  const set = useCallback((data: T) => setState({ status: "ready", data }), []);
  return [state, reload, set];
}

export function Loading() {
  const { t } = useText();
  return <p className="muted" role="status">{t("common.loading")}</p>;
}

export function LoadError({ retry }: { retry: () => void }) {
  const { t } = useText();
  return (
    <div className="notice">
      <p className="error" role="alert">{t("common.error")}</p>
      <button className="btn ghost small" type="button" onClick={retry}>{t("common.retry")}</button>
    </div>
  );
}

/** Rend `children(data)` quand la donnée est prête. */
export function Loaded<T>({ load, retry, children }: { load: Load<T>; retry: () => void; children: (data: T) => ReactNode }) {
  if (load.status === "loading") return <Loading />;
  if (load.status === "error") return <LoadError retry={retry} />;
  return <>{children(load.data)}</>;
}

/** Recherche sans accents ni majuscules. */
export function matches(text: string, query: string): boolean {
  return lowerNoAccents(text).includes(lowerNoAccents(query.trim()));
}

export function minutes(t: (k: "common.min" | "common.hours", v?: Record<string, string | number>) => string, total: number | null) {
  if (!total) return null;
  if (total < 60) return t("common.min", { n: total });
  return t("common.hours", { h: Math.floor(total / 60), m: String(total % 60).padStart(2, "0") });
}

// ---------------------------------------------------------------------------------------------
// Recettes et préférences gardées pour toute la session (sélecteurs, planning, collections).

interface Shared {
  recipes: Load<RecipeSummary[]>;
  reloadRecipes: () => void;
  prefs: Preferences;
  setPrefs: (p: Preferences) => void;
}

const SharedContext = createContext<Shared | null>(null);

export function SharedProvider({ children }: { children: ReactNode }) {
  const { db, user } = useSession();
  const [recipes, reloadRecipes] = useLoad(() => listRecipes(db), [db, user.id]);
  const [prefs, setPrefs] = useState<Preferences>({ id: null, unit_system: "METRIC", language: "fr", default_servings: 4 });
  useEffect(() => {
    getPreferences(db).then(setPrefs, () => {});
  }, [db, user.id]);
  const value = useMemo(() => ({ recipes, reloadRecipes, prefs, setPrefs }), [recipes, reloadRecipes, prefs]);
  return <SharedContext.Provider value={value}>{children}</SharedContext.Provider>;
}

export function useShared(): Shared {
  const ctx = useContext(SharedContext);
  if (!ctx) throw new Error("useShared hors de SharedProvider");
  return ctx;
}

/** Choix d'une recette par recherche dans le titre. */
export function RecipePicker({ onPick, exclude = [] }: { onPick: (r: RecipeSummary) => void; exclude?: string[] }) {
  const { t } = useText();
  const { recipes } = useShared();
  const [query, setQuery] = useState("");
  const input = useRef<HTMLInputElement>(null);
  useEffect(() => input.current?.focus(), []);
  const found = recipes.status === "ready"
    ? recipes.data.filter((r) => !exclude.includes(r.id) && matches(r.title, query)).slice(0, 8)
    : [];
  return (
    <div className="picker">
      <input
        ref={input}
        type="search"
        value={query}
        placeholder={t("picker.placeholder")}
        aria-label={t("picker.placeholder")}
        onChange={(e) => setQuery(e.target.value)}
      />
      {recipes.status === "loading" && <Loading />}
      {recipes.status === "ready" && (
        found.length === 0
          ? <p className="muted">{t("picker.none")}</p>
          : (
            <ul className="picker-list">
              {found.map((r) => (
                <li key={r.id}>
                  <button type="button" onClick={() => onPick(r)}>{r.title}</button>
                </li>
              ))}
            </ul>
          )
      )}
    </div>
  );
}
