// Recettes « en cuisson » (W10), comme Kitchen / CookingRun dans l'application : un import lancé
// continue pendant qu'on navigue dans le site, puis la recette est enregistrée directement dans la
// bibliothèque. Une cuisson à la fois (quotas de l'IA). Les cuissons de texte, de lien et de fichier
// sont gardées dans le navigateur (localStorage, par compte) : un rechargement les reprend. Les
// images ne sont gardées qu'en mémoire : après un rechargement, la cuisson est marquée interrompue.
// Fichiers d'autres applications (Paprika, CSV) : l'analyse locale d'abord, sans IA ni quota ;
// l'IA seulement si le texte n'est pas assez structuré. Une source qui contient plusieurs recettes
// ouvre un menu (IM1, comme ChoiceContent dans l'application) : chaque recette cochée devient une cuisson.
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { Link } from "react-router-dom";
import { analyzeLocally, parseLocally } from "@shared/localParse.ts";
import { PREMIUM_REQUIRED } from "@shared/premium.ts";
import { passageOf, type RecipeChoice } from "@shared/several.ts";
import { FunctionError, generateRecipe } from "./data.ts";
import {
  type ImagePart, importError, type ImportError, parsedDraft, readImages, type Reading, readText, readUrl, saveDraft,
} from "./importing.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Modal, useShared } from "./ui.tsx";

export type CuissonSource = "TEXT" | "LINK" | "FILE" | "IMAGES" | "GENERATED";

/** Entrée d'une recette inventée : personnes et ingrédients disponibles (GeneratedRecipeInput). */
export function generatedInput(servings: number, ingredients: string[]): string {
  return JSON.stringify({ servings, ingredients });
}

function readGenerated(input: string): { servings: number; ingredients: string[] } {
  try {
    const v = JSON.parse(input) as { servings?: unknown; ingredients?: unknown };
    const ingredients = Array.isArray(v.ingredients) ? v.ingredients.filter((i): i is string => typeof i === "string") : [];
    return { servings: typeof v.servings === "number" ? v.servings : 4, ingredients };
  } catch {
    return { servings: 4, ingredients: [] };
  }
}

type CuissonError = ImportError | "interrupted" | "premium" | "account";

function cuissonError(e: unknown): CuissonError {
  if (e instanceof Error && e.message === "interrupted") return "interrupted";
  const code = e instanceof FunctionError ? e.code : "";
  if (code === PREMIUM_REQUIRED) return "premium";
  if (code === "ACCOUNT_REQUIRED" || code === "HTTP_403") return "account";
  return importError(e);
}

export interface Cuisson {
  id: string;
  source: CuissonSource;
  /** Texte, adresse ou texte structuré d'un fichier ; vide pour des images. */
  input: string;
  /** Titre provisoire (analyse locale, première ligne, domaine du lien). */
  preview: string | null;
  imageCount: number;
  /** `choice` : la source contient plusieurs recettes (`choices`), il reste à dire lesquelles importer. */
  state: "cooking" | "failed" | "choice";
  error: CuissonError | null;
  /** Seule recette à garder d'une source qui en contient plusieurs. */
  only?: string;
  choices?: RecipeChoice[];
}

export interface Ready {
  id: string;
  recipeId: string;
  title: string;
  /** Analyse simplifiée, sans IA : à vérifier. */
  local: boolean;
}

interface Cuissons {
  jobs: Cuisson[];
  ready: Ready[];
  /** Cuisson dont le menu de choix doit s'ouvrir de lui-même. */
  toChoose: string | null;
  start: (source: CuissonSource, input: string, images?: ImagePart[]) => void;
  /** Plusieurs recettes déjà repérées dans une source : menu, sans nouvelle analyse. */
  offer: (source: CuissonSource, input: string, choices: RecipeChoice[], images?: ImagePart[]) => void;
  /** Ouvre ou ferme le menu d'une cuisson, sans rien importer. */
  openChoice: (id: string | null) => void;
  /** Recettes cochées (leurs numéros) : une cuisson chacune, à la place de la cuisson d'origine. */
  choose: (id: string, selected: Set<number>) => void;
  retry: (id: string) => void;
  discard: (id: string) => void;
  dismiss: (id: string) => void;
  dismissAll: () => void;
}

const Context = createContext<Cuissons | null>(null);
const PREVIEW_MAX = 60;
/** Au-delà (gros fichier importé), une seule ligne résume les recettes prêtes. */
const MANY_READY = 3;

export function useCuissons(): Cuissons {
  const ctx = useContext(Context);
  if (!ctx) throw new Error("CuissonsProvider manquant");
  return ctx;
}

function newCuisson(source: CuissonSource, input: string, imageCount: number, only?: string): Cuisson {
  return {
    id: crypto.randomUUID(), source, input, preview: only ?? previewOf(source, input), imageCount, state: "cooking", error: null, only,
  };
}

function previewOf(source: CuissonSource, input: string): string | null {
  if (source === "LINK") {
    try {
      return new URL(input.trim()).host.replace(/^www\./, "");
    } catch {
      return null;
    }
  }
  if (source === "IMAGES") return null;
  if (source === "GENERATED") return null;
  const local = parseLocally(input)?.title;
  const first = input.split("\n").map((l) => l.trim()).find((l) => l !== "");
  return (local ?? first ?? "").slice(0, PREVIEW_MAX) || null;
}

const storageKey = (uid: string) => `faitout.cuissons.${uid}`;

function readStored(uid: string): Cuisson[] {
  try {
    const raw = JSON.parse(localStorage.getItem(storageKey(uid)) ?? "[]") as Cuisson[];
    if (!Array.isArray(raw)) return [];
    return raw.filter((j) => j && typeof j.id === "string" && typeof j.input === "string").map((j) =>
      j.source === "IMAGES" && j.state !== "failed" ? { ...j, state: "failed", error: "interrupted" } : j
    );
  } catch {
    return [];
  }
}

export function CuissonsProvider({ children }: { children: ReactNode }) {
  const { db, user } = useSession();
  const { lang, t } = useText();
  const { reloadRecipes, recipes } = useShared();
  const [jobs, setJobs] = useState<Cuisson[]>(() => readStored(user.id));
  const [ready, setReady] = useState<Ready[]>([]);
  const images = useRef(new Map<string, ImagePart[]>());
  const running = useRef<string | null>(null);
  const [toChoose, setToChoose] = useState<string | null>(null);
  const known = useMemo(
    () => (recipes.status === "ready" ? [...new Set(recipes.data.flatMap((r) => r.tags))].slice(0, 200) : []),
    [recipes],
  );
  const context = useRef({ known, lang, untitled: t("edit.untitled") });
  context.current = { known, lang, untitled: t("edit.untitled") };

  useEffect(() => {
    try {
      localStorage.setItem(storageKey(user.id), JSON.stringify(jobs));
    } catch {
      // Stockage plein ou refusé : les cuissons restent en mémoire.
    }
  }, [jobs, user.id]);

  const cook = useCallback(async (job: Cuisson): Promise<Reading> => {
    const { known: tags, lang: locale } = context.current;
    switch (job.source) {
      case "FILE": {
        const analysis = analyzeLocally(job.input);
        if (analysis?.complete) return { kind: "one", recipe: analysis.recipe, local: true };
        return readText(db, job.input, locale, tags, job.only);
      }
      case "TEXT":
        return readText(db, job.input, locale, tags, job.only);
      case "LINK":
        return readUrl(db, job.input, locale, job.only);
      case "GENERATED": {
        const { servings, ingredients } = readGenerated(job.input);
        return { kind: "one", recipe: await generateRecipe(db, ingredients, servings, locale), local: false };
      }
      case "IMAGES": {
        const parts = images.current.get(job.id);
        if (!parts) throw new Error("interrupted");
        return readImages(db, parts, locale, tags, job.only);
      }
    }
  }, [db]);

  // Une cuisson à la fois, dans l'ordre de lancement.
  useEffect(() => {
    if (running.current) return;
    const next = jobs.find((j) => j.state === "cooking");
    if (!next) return;
    running.current = next.id;
    (async () => {
      try {
        const reading = await cook(next);
        if (reading.kind === "several") {
          setJobs((all) => all.map((j) => (j.id === next.id ? { ...j, state: "choice", choices: reading.choices } : j)));
          setToChoose(next.id);
          return;
        }
        const { recipe, local } = reading;
        const id = await saveDraft(db, user.id, parsedDraft(recipe), context.current.untitled);
        images.current.delete(next.id);
        setJobs((all) => all.filter((j) => j.id !== next.id));
        setReady((all) => [...all, { id: next.id, recipeId: id, title: recipe.title?.trim() || context.current.untitled, local }]);
        reloadRecipes();
      } catch (e) {
        const error = cuissonError(e);
        setJobs((all) => all.map((j) => (j.id === next.id ? { ...j, state: "failed", error } : j)));
      } finally {
        running.current = null;
        // Relance la boucle pour la cuisson suivante.
        setJobs((all) => [...all]);
      }
    })();
  }, [jobs, cook, db, user.id, reloadRecipes]);

  const start = useCallback((source: CuissonSource, input: string, parts?: ImagePart[]) => {
    const job = newCuisson(source, input, parts?.length ?? 0);
    if (parts) images.current.set(job.id, parts);
    setJobs((all) => [...all, job]);
  }, []);
  const offer = useCallback((source: CuissonSource, input: string, choices: RecipeChoice[], parts?: ImagePart[]) => {
    const job: Cuisson = { ...newCuisson(source, input, parts?.length ?? 0), state: "choice", choices };
    if (parts) images.current.set(job.id, parts);
    setJobs((all) => [...all, job]);
    setToChoose(job.id);
  }, []);
  const choose = useCallback((id: string, selected: Set<number>) => {
    const job = jobs.find((j) => j.id === id && j.state === "choice");
    if (!job) return;
    const all = images.current.get(id) ?? [];
    const chosen = (job.choices ?? []).filter((_, i) => selected.has(i)).map((choice): Cuisson => {
      if (choice.url) return { ...newCuisson("LINK", choice.url, 0), preview: choice.title };
      if (job.source === "IMAGES") {
        const wanted = (choice.images ?? []).flatMap((i) => (all[i] ? [all[i]] : []));
        const parts = wanted.length ? wanted : all;
        const next = newCuisson("IMAGES", "", parts.length, choice.title);
        images.current.set(next.id, parts);
        return next;
      }
      const passage = job.source === "LINK" ? null : passageOf(choice, job.input);
      return newCuisson(job.source, passage ?? job.input, 0, choice.title);
    });
    images.current.delete(id);
    setToChoose(null);
    setJobs((list) => list.flatMap((j) => (j.id === id ? chosen : [j])));
  }, [jobs]);
  const retry = useCallback((id: string) => {
    setJobs((all) => all.map((j) => (j.id === id && j.error !== "interrupted" ? { ...j, state: "cooking", error: null } : j)));
  }, []);
  const discard = useCallback((id: string) => {
    images.current.delete(id);
    setJobs((all) => all.filter((j) => j.id !== id || running.current === id));
  }, []);
  const dismiss = useCallback((id: string) => setReady((all) => all.filter((r) => r.id !== id)), []);
  const dismissAll = useCallback(() => setReady([]), []);

  const value = useMemo(
    () => ({ jobs, ready, toChoose, start, offer, openChoice: setToChoose, choose, retry, discard, dismiss, dismissAll }),
    [jobs, ready, toChoose, start, offer, choose, retry, discard, dismiss, dismissAll],
  );
  return <Context.Provider value={value}>{children}</Context.Provider>;
}

/**
 * Menu de choix : la source contient plusieurs recettes. Rien n'est coché au départ : chaque recette
 * importée peut compter dans le quota d'IA du jour.
 */
function ChoiceMenu({ job }: { job: Cuisson }) {
  const { t, tn } = useText();
  const { choose, discard, openChoice } = useCuissons();
  const choices = job.choices ?? [];
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const all = selected.size === choices.length;
  const toggle = (i: number) => {
    const next = new Set(selected);
    if (!next.delete(i)) next.add(i);
    setSelected(next);
  };
  return (
    <Modal title={tn("choice.found", choices.length)} onClose={() => openChoice(null)}>
      <p className="muted">{t("choice.prompt")}</p>
      <div className="choices">
        <label className="check all">
          <input
            type="checkbox"
            checked={all}
            ref={(box) => {
              if (box) box.indeterminate = selected.size > 0 && !all;
            }}
            onChange={() => setSelected(all ? new Set() : new Set(choices.keys()))}
          />
          <span>{t("choice.all")}</span>
        </label>
        <ul>
          {choices.map((c, i) => (
            <li key={i}>
              <label className="check">
                <input type="checkbox" checked={selected.has(i)} onChange={() => toggle(i)} />
                <span>{c.title}{c.url && <span className="muted small"> · {previewOf("LINK", c.url)}</span>}</span>
              </label>
            </li>
          ))}
        </ul>
      </div>
      <div className="btn-row">
        <button className="btn primary" type="button" disabled={selected.size === 0} onClick={() => choose(job.id, selected)}>
          {selected.size ? tn("choice.submit", selected.size) : t("import.submit")}
        </button>
        <button className="btn ghost" type="button" onClick={() => {
          openChoice(null);
          discard(job.id);
        }}>{t("choice.none")}</button>
      </div>
    </Modal>
  );
}

/** Cuissons en cours, ratées et recettes prêtes (en tête de la bibliothèque et de l'import). */
export function CuissonList() {
  const { t, tn } = useText();
  const { jobs, ready, toChoose, openChoice, retry, discard, dismiss, dismissAll } = useCuissons();
  if (!jobs.length && !ready.length) return null;
  const label = (j: Cuisson) => {
    if (j.preview) return j.preview;
    if (j.source === "IMAGES") return j.imageCount > 1 ? tn("cuisson.images", j.imageCount) : t("cuisson.photo");
    if (j.source === "GENERATED") {
      const names = readGenerated(j.input).ingredients.slice(0, 3);
      return names.length ? t("cuisson.idea", { names: names.join(", ") }) : t("cuisson.invented");
    }
    return t(j.source === "LINK" ? "cuisson.web" : "cuisson.new");
  };
  const failure = (j: Cuisson) => {
    switch (j.error) {
      case "interrupted":
        return t("cuisson.interrupted");
      case "premium":
        return t("ai.errorPremium");
      case "account":
        return t("ai.errorAccount");
      case "NO_RECIPE_FOUND":
        return t(j.source === "GENERATED" ? "cuisson.failGenerated" : "import.err.NO_RECIPE_FOUND");
      case null:
      case "invalidUrl":
        return t("import.err.other");
      default:
        return t(`import.err.${j.error}`);
    }
  };
  const cooking = jobs.filter((j) => j.state === "cooking").length;
  const choosing = jobs.find((j) => j.id === toChoose && j.state === "choice");
  return (
    <section className="cuissons" aria-label={t("cuisson.title")}>
      {choosing && <ChoiceMenu key={choosing.id} job={choosing} />}
      {cooking > 0 && <p className="muted small" role="status">{tn("cuisson.count", cooking)}</p>}
      <ul>
        {ready.length > MANY_READY && (
          <li className="cuisson ready">
            <span>
              <strong>{tn("cuisson.readyMany", ready.length)}</strong>{" "}
              <Link to="/app/recipes">{t("import.startedLibrary")}</Link>
              {ready.some((r) => r.local) && <span className="muted small"> · {t("cuisson.simplifiedMany")}</span>}
            </span>
            <button className="btn ghost small" type="button" onClick={dismissAll}>{t("cuisson.dismiss")}</button>
          </li>
        )}
        {ready.length <= MANY_READY && ready.map((r) => (
          <li key={r.id} className="cuisson ready">
            <span>
              <strong>{t("cuisson.ready")}</strong>{" "}
              <Link to={`/app/recipes/${r.recipeId}`}>{r.title}</Link>
              {r.local && <span className="muted small"> · {t("cuisson.simplified")}</span>}
            </span>
            <button className="btn ghost small" type="button" onClick={() => dismiss(r.id)}>{t("cuisson.dismiss")}</button>
          </li>
        ))}
        {jobs.map((j) => (
          <li key={j.id} className={j.state === "failed" ? "cuisson failed" : "cuisson"}>
            <span>
              {j.state === "cooking" ? <span className="spinner" aria-hidden="true" /> : null}
              <strong>{label(j)}</strong>{" "}
              <span className="muted small">
                {j.state === "cooking" && t("cuisson.cooking")}
                {j.state === "failed" && failure(j)}
                {j.state === "choice" && tn("choice.waiting", j.choices?.length ?? 0)}
              </span>
            </span>
            {j.state === "choice" && (
              <span className="btn-row">
                <button className="btn primary small" type="button" onClick={() => openChoice(j.id)}>{t("choice.open")}</button>
                <button className="btn ghost small" type="button" onClick={() => discard(j.id)}>{t("cuisson.discard")}</button>
              </span>
            )}
            {j.state === "failed" && (
              <span className="btn-row">
                {j.error !== "interrupted" && j.error !== "premium" && j.error !== "account" && (
                  <button className="btn ghost small" type="button" onClick={() => retry(j.id)}>{t("cuisson.retry")}</button>
                )}
                <button className="btn ghost small" type="button" onClick={() => discard(j.id)}>{t("cuisson.discard")}</button>
              </span>
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}
