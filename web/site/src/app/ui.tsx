// Briques communes de l'espace connecté : chargement, erreurs, recettes en cache, sélecteur.
import {
  createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode,
} from "react";
import { Link } from "react-router-dom";
import { lowerNoAccents } from "@shared/ingredients.ts";
import {
  haystack, matchesTags, matchesWords, searchWords, sortRecipes, type SortOrder, tagKey, tagsByFrequency,
} from "@shared/library.ts";
import {
  DEFAULT_PREFERENCES, getPreferences, loadLibrary, type Library, type LibraryRecipe, type Preferences, type RecipeState,
} from "./data.ts";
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
  library: Load<Library>;
  /** Recettes seules, pour les sélecteurs, le planning et les collections. */
  recipes: Load<LibraryRecipe[]>;
  states: RecipeState[];
  reloadRecipes: () => void;
  prefs: Preferences;
  setPrefs: (p: Preferences) => void;
}

const SharedContext = createContext<Shared | null>(null);

export function SharedProvider({ children }: { children: ReactNode }) {
  const { db, user } = useSession();
  const [library, reloadRecipes] = useLoad(() => loadLibrary(db), [db, user.id]);
  const [prefs, setPrefs] = useState<Preferences>(DEFAULT_PREFERENCES);
  useEffect(() => {
    getPreferences(db).then(setPrefs, () => {});
  }, [db, user.id]);
  const value = useMemo((): Shared => {
    const recipes: Load<LibraryRecipe[]> = library.status === "ready" ? { status: "ready", data: library.data.recipes } : library;
    const states = library.status === "ready" ? library.data.states : [];
    return { library, recipes, states, reloadRecipes, prefs, setPrefs };
  }, [library, reloadRecipes, prefs]);
  return <SharedContext.Provider value={value}>{children}</SharedContext.Provider>;
}

export function useShared(): Shared {
  const ctx = useContext(SharedContext);
  if (!ctx) throw new Error("useShared hors de SharedProvider");
  return ctx;
}

const SORTS: SortOrder[] = ["RECENT", "ALPHABETICAL", "MOST_COOKED", "FASTEST"];

/** Choix d'une recette : recherche (titre, ingrédients, étiquettes), étiquettes à combiner et tri, comme l'application. */
export function RecipePicker({ onPick, exclude = [] }: { onPick: (r: LibraryRecipe) => void; exclude?: string[] }) {
  const { t } = useText();
  const { recipes } = useShared();
  const [query, setQuery] = useState("");
  const [tags, setTags] = useState<Set<string>>(new Set());
  const [sort, setSort] = useState<SortOrder>("RECENT");
  const input = useRef<HTMLInputElement>(null);
  useEffect(() => input.current?.focus(), []);
  const all = recipes.status === "ready" ? recipes.data : null;
  const prepared = useMemo(() => ({
    texts: new Map((all ?? []).map((r) => [r.id, haystack(r)])),
    tags: tagsByFrequency((all ?? []).map((r) => r.tags), Number.MAX_SAFE_INTEGER),
  }), [all]);
  const words = searchWords(query);
  const found = sortRecipes(
    (all ?? []).filter((r) =>
      !exclude.includes(r.id) && matchesTags(r.tags, tags) && matchesWords(prepared.texts.get(r.id) ?? "", words)
    ),
    sort,
  );
  const toggle = (key: string) => setTags((current) => {
    const next = new Set(current);
    if (!next.delete(key)) next.add(key);
    return next;
  });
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
      {all && (
        <>
          <select value={sort} aria-label={t("recipes.sortBy")} onChange={(e) => setSort(e.target.value as SortOrder)}>
            {SORTS.map((s) => <option key={s} value={s}>{t(`sort.${s}`)}</option>)}
          </select>
          {prepared.tags.length > 0 && (
            <div className="chips picker-tags" role="group" aria-label={t("recipes.tags")}>
              {prepared.tags.map((tag) => {
                const on = tags.has(tagKey(tag));
                return (
                  <button key={tag} type="button" className={on ? "chip on" : "chip"} aria-pressed={on} onClick={() => toggle(tagKey(tag))}>
                    {tag}
                  </button>
                );
              })}
            </div>
          )}
          {found.length === 0
            ? <p className="muted">{t("picker.none")}</p>
            : (
              <ul className="picker-list">
                {found.map((r) => (
                  <li key={r.id}>
                    <button type="button" onClick={() => onPick(r)}>{r.title}</button>
                  </li>
                ))}
              </ul>
            )}
        </>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------------------------
// Fenêtre modale (élément <dialog> natif : focus gardé, Échap ferme) et message temporaire.

export function Modal({ title, onClose, children, wide = false }: {
  title: string;
  onClose: () => void;
  children: ReactNode;
  wide?: boolean;
}) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    if (dialog && !dialog.open) dialog.showModal();
    return () => dialog?.close();
  }, []);
  return (
    <dialog
      ref={ref}
      className={wide ? "modal wide" : "modal"}
      aria-label={title}
      onCancel={(e) => {
        e.preventDefault();
        onClose();
      }}
      onClick={(e) => e.target === ref.current && onClose()}
    >
      <div className="modal-body">
        <h2>{title}</h2>
        {children}
      </div>
    </dialog>
  );
}

export interface ToastMessage {
  text: string;
  /** Lien (`to`) ou geste (`run`, par exemple « Annuler »). */
  action?: { label: string; to: string } | { label: string; run: () => void };
}

/** Message en bas de l'écran, effacé après quelques secondes (snackbar de l'application). */
export function Toast({ message, onDone }: { message: ToastMessage | null; onDone: () => void }) {
  useEffect(() => {
    if (!message) return;
    const timer = setTimeout(onDone, message.action ? 8000 : 4000);
    return () => clearTimeout(timer);
  }, [message, onDone]);
  if (!message) return null;
  return (
    <div className="toast" role="status">
      <span>{message.text}</span>
      {message.action && ("to" in message.action
        ? <Link className="toast-action" to={message.action.to}>{message.action.label}</Link>
        : <button className="link-btn toast-action" type="button" onClick={message.action.run}>{message.action.label}</button>)}
    </div>
  );
}

/** Rend les éléments par tranches à mesure qu'on fait défiler : tout reste accessible, rien n'est coupé. */
export function useProgressive(total: number, step = 60): [number, (node: Element | null) => void] {
  const [count, setCount] = useState(step);
  const observer = useRef<IntersectionObserver | null>(null);
  useEffect(() => setCount(step), [total, step]);
  const sentinel = useCallback((node: Element | null) => {
    observer.current?.disconnect();
    if (!node) return;
    observer.current = new IntersectionObserver((entries) => {
      if (entries.some((e) => e.isIntersecting)) setCount((n) => n + step);
    }, { rootMargin: "800px" });
    observer.current.observe(node);
  }, [step]);
  return [Math.min(count, total), sentinel];
}

/** Conseils, variantes et conservation d'une recette, sous ses étapes. */
export function RecipeNotes({ notes }: { notes?: string | null }) {
  const { t } = useText();
  const text = notes?.trim();
  if (!text) return null;
  return (
    <div className="recipe-notes">
      <h2>{t("recipe.notes")}</h2>
      <p className="notes-text">{text}</p>
    </div>
  );
}
