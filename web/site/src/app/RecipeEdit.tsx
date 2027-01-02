// Créer, modifier ou importer une recette (W9) : même saisie que l'application. Une ligne par
// ingrédient ou par étape, un texte collé de plusieurs lignes devient plusieurs lignes, une ligne
// « Pâte : » ouvre une section, les lignes se déplacent (glisser ou flèches), les étiquettes se
// posent une à une avec des suggestions. La saisie survit à un rechargement de l'onglet, et
// quitter avec des changements demande confirmation. L'import (parse-recipe) ouvre ce même
// formulaire, pré-rempli, pour vérifier avant d'enregistrer.
import { useEffect, useMemo, useRef, useState, type FormEvent, type KeyboardEvent } from "react";
import { useLocation, useNavigate, useParams } from "react-router-dom";
import { ingredientLine, type Lang, readIngredient, resolveUnit } from "@shared/ingredients.ts";
import type { RecipeDraft } from "@shared/bounds.ts";
import {
  addLines, type EditorLine, ingredientLines, isHeader, line, linesToIngredients, linesToSteps, moveLine, removeLine,
  stepLines, takeInput, updateLine,
} from "@shared/editor.ts";
import { followSteps } from "@shared/stepQuantities.ts";
import { hasTag, normalizeTag, tagKey, tagsByFrequency } from "@shared/library.ts";
import { type EditableRecipe, FunctionError, getRecipe, saveRecipe, type ParsedRecipe, type Recipe } from "./data.ts";
import { parseText } from "./importing.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, Modal, useLoad, useShared } from "./ui.tsx";

interface Form {
  title: string;
  description: string;
  servings: string;
  prep: string;
  cook: string;
  total: string;
  tags: string[];
  tagInput: string;
  sourceUrl: string;
  sourceName: string;
  language: string | null;
  cuisine: string | null;
  ingredients: EditorLine[];
  ingredientInput: string;
  steps: EditorLine[];
  stepInput: string;
  notes: string;
}

/** Saisie pré-remplie par un import, passée à l'éditeur. */
export type ImportedForm = Form;

const num = (v: number | null | undefined) => (v === null || v === undefined ? "" : String(v));

function fromRecipe(r: Recipe, lang: Lang): Form {
  return {
    title: r.title, description: r.description ?? "", servings: num(r.servings), prep: num(r.prep_time),
    cook: num(r.cook_time), total: num(r.total_time), tags: [...r.tags], tagInput: "", sourceUrl: r.source_url ?? "",
    sourceName: r.source_name ?? "", language: r.language, cuisine: r.cuisine,
    ingredients: ingredientLines(r.ingredients, lang), ingredientInput: "",
    steps: stepLines(r.steps), stepInput: "", notes: r.notes ?? "",
  };
}

/** Recette lue par parse-recipe : une ligne par ingrédient, un titre à chaque section. */
export function fromParsed(p: ParsedRecipe, lang: Lang): ImportedForm {
  const ingredients: EditorLine[] = [];
  let group: string | null = null;
  for (const i of p.ingredients ?? []) {
    const g = i.group?.trim() || null;
    if (g && g !== group) ingredients.push(line(`${g}:`));
    group = g;
    const raw = i.unit?.trim() || null;
    const text = ingredientLine(readIngredient({ quantity: i.quantity ?? null, unit: resolveUnit(raw) ?? raw, name: i.name, note: i.note ?? null }), { lang });
    ingredients.push(line(text));
  }
  return {
    title: p.title ?? "", description: p.description ?? "", servings: num(p.servings), prep: num(p.prep_time),
    cook: num(p.cook_time), total: num(p.total_time), tags: [...(p.tags ?? [])], tagInput: "", sourceUrl: p.source_url ?? "",
    sourceName: p.source_name ?? "", language: p.language ?? null, cuisine: p.cuisine ?? null,
    ingredients, ingredientInput: "",
    steps: [...(p.steps ?? [])].sort((a, b) => a.order - b.order).map((s) => line(s.text)), stepInput: "", notes: p.notes ?? "",
  };
}

const EMPTY: Form = {
  title: "", description: "", servings: "4", prep: "", cook: "", total: "", tags: [], tagInput: "", sourceUrl: "",
  sourceName: "", language: null, cuisine: null, ingredients: [], ingredientInput: "", steps: [], stepInput: "", notes: "",
};

function parseInteger(text: string): number | null {
  const clean = text.trim().replace(",", ".");
  if (!clean) return null;
  const value = Number(clean);
  return Number.isFinite(value) ? Math.round(value) : null;
}

/** Le texte resté dans les champs d'ajout compte comme une ligne de plus (comme l'application). */
function settled(f: Form): Form {
  const tag = normalizeTag(f.tagInput);
  return {
    ...f,
    ingredients: addLines(f.ingredients, f.ingredientInput, false), ingredientInput: "",
    steps: addLines(f.steps, f.stepInput, true), stepInput: "",
    tags: tag && !hasTag(f.tags, tag) ? [...f.tags, tag] : f.tags, tagInput: "",
  };
}

function toDraft(f: Form, existing: Recipe | null, lang: Lang) {
  const ingredients = linesToIngredients(f.ingredients, existing?.ingredients ?? [], lang);
  const written = linesToSteps(f.steps, existing?.steps ?? []);
  // Quantité modifiée dans la liste : les étapes qui la citent suivent.
  const steps = existing ? followSteps(written, existing, ingredients, lang) : written;
  const draft: RecipeDraft = {
    title: f.title, description: f.description, notes: f.notes, servings: parseInteger(f.servings), prep_time: parseInteger(f.prep),
    cook_time: parseInteger(f.cook), total_time: parseInteger(f.total), cuisine: f.cuisine, tags: f.tags,
    source_url: f.sourceUrl || null, source_name: f.sourceName || null, language: f.language,
    ingredients: ingredients.map(({ id: _id, ...rest }) => rest),
    steps: steps.map(({ id: _id, ...rest }) => rest),
  };
  return { draft, ingredientIds: ingredients.map((i) => i.id), stepIds: steps.map((s) => s.id) };
}

/**
 * Recette prête à enregistrer après un remplacement proposé par l'assistant : mêmes champs, lignes
 * données (ingrédient remplacé, étapes réécrites). [title] : copie ; sans : la recette elle-même.
 */
export function assistantDraft(
  r: Recipe, lines: { ingredients: EditorLine[]; steps: EditorLine[] }, lang: Lang, title?: string,
): EditableRecipe {
  const form = { ...fromRecipe(r, lang), ingredients: lines.ingredients, steps: lines.steps };
  return toDraft(title === undefined ? form : { ...form, title }, title === undefined ? r : null, lang);
}

/** Ce qui compte pour « y a-t-il des changements ? » (les clés d'affichage n'en font pas partie). */
function fingerprint(f: Form): string {
  const { ingredients, steps, ...rest } = settled(f);
  return JSON.stringify({ ...rest, ingredients: ingredients.map((l) => [l.text, l.sourceId]), steps: steps.map((l) => [l.text, l.sourceId]) });
}

// Saisie gardée dans l'onglet (EditorDraftStore) : un rechargement ne la perd pas.
const draftKey = (id: string | undefined) => `faitout.editor.${id ?? "new"}`;

function readDraft(id: string | undefined): Form | null {
  try {
    const raw = sessionStorage.getItem(draftKey(id));
    return raw ? JSON.parse(raw) as Form : null;
  } catch {
    return null;
  }
}

export function RecipeEdit() {
  const { id } = useParams();
  const { db } = useSession();
  const { lang } = useText();
  const location = useLocation();
  const state = location.state as { imported?: Form; localSource?: string } | null;
  const imported = state?.imported;
  const [load, retry] = useLoad(async () => (id ? await getRecipe(db, id) : null), [db, id]);
  if (!id) return (
    <Editor key="new" existing={null} initial={imported ?? EMPTY} imported={!!imported} localSource={imported ? state?.localSource : undefined} />
  );
  return (
    <Loaded load={load} retry={retry}>
      {(recipe) => recipe ? <Editor key={recipe.id} existing={recipe} initial={fromRecipe(recipe, lang)} imported={false} /> : <NotFound />}
    </Loaded>
  );
}

function NotFound() {
  const { t } = useText();
  return <p className="notice">{t("recipe.notFound")}</p>;
}

function Editor({ existing, initial, imported, localSource }: {
  existing: Recipe | null;
  initial: Form;
  imported: boolean;
  /** Texte analysé sans IA (IA indisponible) : bandeau « Analysée sans IA » et « Améliorer avec l'IA ». */
  localSource?: string;
}) {
  const { t, lang } = useText();
  const { db, user } = useSession();
  const { reloadRecipes, recipes } = useShared();
  const navigate = useNavigate();
  const storeId = existing?.id;
  // Un import arrive avec sa propre saisie : elle remplace un brouillon « nouvelle recette » ancien.
  const [form, setForm] = useState<Form>(() => (!imported && readDraft(storeId)) || initial);
  const baseline = useMemo(() => fingerprint(initial), [initial]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<"titleMissing" | "saveFailed" | null>(null);
  const [leaving, setLeaving] = useState(false);
  const changed = fingerprint(form) !== baseline;
  const saved = useRef(false);
  const [local, setLocal] = useState(localSource ?? null);
  const [improving, setImproving] = useState(false);
  const [improveError, setImproveError] = useState<"AI" | "QUOTA_EXCEEDED" | "RATE_LIMITED" | "NO_RECIPE_FOUND" | null>(null);

  useEffect(() => {
    if (saved.current) return;
    if (changed) sessionStorage.setItem(draftKey(storeId), JSON.stringify(form));
    else sessionStorage.removeItem(draftKey(storeId));
  }, [form, changed, storeId]);

  // Fermer ou recharger l'onglet avec des changements : le navigateur demande confirmation.
  useEffect(() => {
    if (!changed) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    addEventListener("beforeunload", warn);
    return () => removeEventListener("beforeunload", warn);
  }, [changed]);

  const set = <K extends keyof Form>(k: K, v: Form[K]) => setForm((f) => ({ ...f, [k]: v }));
  const known = useMemo(
    () => (recipes.status === "ready" ? tagsByFrequency(recipes.data.map((r) => r.tags)) : []),
    [recipes],
  );

  // Relance l'IA sur le texte d'origine ; la recette lue remplace la saisie (comme dans l'application).
  const improve = async () => {
    if (!local) return;
    setImproving(true);
    setImproveError(null);
    try {
      const parsed = await parseText(db, local, lang, known);
      setForm(fromParsed(parsed, lang));
      setLocal(null);
    } catch (e) {
      const code = e instanceof FunctionError ? e.code : "AI";
      setImproveError(code === "QUOTA_EXCEEDED" || code === "RATE_LIMITED" || code === "NO_RECIPE_FOUND" ? code : "AI");
    } finally {
      setImproving(false);
    }
  };

  const back = existing ? `/app/recipes/${existing.id}` : "/app/recipes";
  const leave = () => {
    saved.current = true;
    sessionStorage.removeItem(draftKey(storeId));
    navigate(back);
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const final = settled(form);
    setForm(final);
    if (!final.title.trim()) {
      setError("titleMissing");
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const id = await saveRecipe(db, user.id, toDraft(final, existing, lang), existing, imported ? "IMPORTED" : "CREATED", t("edit.untitled"));
      saved.current = true;
      sessionStorage.removeItem(draftKey(storeId));
      reloadRecipes();
      navigate(`/app/recipes/${id}`, { replace: true });
    } catch {
      setError("saveFailed");
      setBusy(false);
    }
  };

  const heading = existing ? "edit.editTitle" : imported ? "edit.importTitle" : "edit.newTitle";
  return (
    <form className="form wide editor" onSubmit={submit} noValidate>
      <p>
        <a href={back} onClick={(e) => {
          e.preventDefault();
          if (changed) setLeaving(true);
          else leave();
        }}>← {t("common.back")}</a>
      </p>
      <h1>{t(heading)}</h1>
      {local && (
        <div className="notice local-parse" role="status">
          <p><strong>{t("edit.localTitle")}</strong> {t("edit.localDetail")}</p>
          {improveError && <p className="error" role="alert">{t(`import.err.${improveError}`)}</p>}
          <button className="btn small" type="button" disabled={improving} onClick={improve}>
            {t(improving ? "import.reading" : "edit.localImprove")}
          </button>
        </div>
      )}
      <label>
        {t("edit.title")}
        <input value={form.title} maxLength={200} onChange={(e) => set("title", e.target.value)} required />
      </label>
      <label>
        {t("edit.description")}
        <textarea rows={3} value={form.description} maxLength={4000} onChange={(e) => set("description", e.target.value)} />
      </label>
      <div className="grid4">
        {([["servings", "edit.servings"], ["prep", "edit.prep"], ["cook", "edit.cook"], ["total", "edit.total"]] as const).map(([k, label]) => (
          <label key={k}>
            {t(label)}
            <input inputMode="numeric" value={form[k]} onChange={(e) => set(k, e.target.value.replace(/[^\d]/g, "").slice(0, k === "servings" ? 3 : 5))} />
          </label>
        ))}
      </div>

      <LineList
        title={t("edit.ingredients")} hint={t("edit.ingredientsHint")} placeholder={t("edit.ingredientsPlaceholder")}
        lines={form.ingredients} input={form.ingredientInput} numbered={false}
        onLines={(lines) => set("ingredients", lines)} onInput={(value) => {
          const [lines, pending] = takeInput(form.ingredients, value, false);
          setForm((f) => ({ ...f, ingredients: lines, ingredientInput: pending }));
        }}
      />
      <LineList
        title={t("edit.steps")} hint={t("edit.stepsHint")} placeholder={t("edit.stepsPlaceholder")}
        lines={form.steps} input={form.stepInput} numbered stripNumbering
        onLines={(lines) => set("steps", lines)} onInput={(value) => {
          const [lines, pending] = takeInput(form.steps, value, true);
          setForm((f) => ({ ...f, steps: lines, stepInput: pending }));
        }}
      />

      <label>
        {t("edit.notes")}
        <span className="muted small">{t("edit.notesHint")}</span>
        <textarea rows={4} value={form.notes} maxLength={4000} onChange={(e) => set("notes", e.target.value)} />
      </label>

      <TagEditor tags={form.tags} input={form.tagInput} known={known}
        onTags={(tags) => set("tags", tags)} onInput={(value) => set("tagInput", value)} />

      <div className="grid2">
        <label>
          {t("edit.sourceUrl")}
          <input type="url" value={form.sourceUrl} maxLength={2048} onChange={(e) => set("sourceUrl", e.target.value)} />
        </label>
        <label>
          {t("edit.sourceName")}
          <input value={form.sourceName} maxLength={200} onChange={(e) => set("sourceName", e.target.value)} />
        </label>
      </div>
      <p className="muted small">{t("edit.photoNote")}</p>
      {error && <p className="error" role="alert">{t(error === "titleMissing" ? "edit.titleMissing" : "common.saveFailed")}</p>}
      <div className="btn-row">
        <button className="btn primary" type="submit" disabled={busy}>{t(busy ? "common.saving" : "common.save")}</button>
        <button className="btn ghost" type="button" onClick={() => (changed ? setLeaving(true) : leave())}>{t("common.cancel")}</button>
      </div>
      {leaving && (
        <Modal title={t(existing ? "edit.discardChanges" : "edit.discardRecipe")} onClose={() => setLeaving(false)}>
          <p>{t("edit.discardDetail")}</p>
          <div className="btn-row end">
            <button className="btn ghost small" type="button" onClick={() => setLeaving(false)}>{t("edit.keepEditing")}</button>
            <button className="btn small danger-fill" type="button" onClick={leave}>{t("edit.discard")}</button>
          </div>
        </Modal>
      )}
    </form>
  );
}

// ---------------------------------------------------------------------------------------------
// Liste de lignes (EditableLineList)

function LineList({ title, hint, placeholder, lines, input, numbered, stripNumbering = false, onLines, onInput }: {
  title: string;
  hint: string;
  placeholder: string;
  lines: EditorLine[];
  input: string;
  numbered: boolean;
  stripNumbering?: boolean;
  onLines: (lines: EditorLine[]) => void;
  onInput: (value: string) => void;
}) {
  const { t } = useText();
  const [dragged, setDragged] = useState<number | null>(null);
  const focusNext = useRef<string | null>(null);
  const refs = useRef(new Map<string, HTMLTextAreaElement>());
  const addRef = useRef<HTMLTextAreaElement>(null);

  // Après un découpage (Entrée), le curseur passe sur la nouvelle ligne.
  useEffect(() => {
    const target = focusNext.current;
    if (!target) return;
    focusNext.current = null;
    const el = refs.current.get(target);
    if (el) {
      el.focus();
      el.setSelectionRange(0, 0);
    }
  });

  const onKey = (index: number) => (e: KeyboardEvent<HTMLTextAreaElement>) => {
    const el = e.currentTarget;
    if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      const text = el.value.slice(0, el.selectionStart) + "\n" + el.value.slice(el.selectionEnd);
      const next = updateLine(lines, index, text, stripNumbering);
      if (next.length > lines.length) {
        focusNext.current = next[index + 1].key;
        onLines(next);
      } else {
        // Entrée en fin de ligne : on passe à la ligne suivante, ou au champ d'ajout.
        const following = lines[index + 1];
        const target = following ? refs.current.get(following.key) : addRef.current;
        target?.focus();
        target?.setSelectionRange(target.value.length, target.value.length);
      }
    } else if (e.key === "Backspace" && el.value === "" ) {
      e.preventDefault();
      const previous = lines[index - 1];
      onLines(removeLine(lines, index));
      if (previous) focusNext.current = previous.key;
    } else if (e.altKey && (e.key === "ArrowUp" || e.key === "ArrowDown")) {
      e.preventDefault();
      onLines(moveLine(lines, index, index + (e.key === "ArrowUp" ? -1 : 1)));
    }
  };

  let number = 0;
  return (
    <section className="line-list">
      <h2>{title}</h2>
      <p className="muted small">{hint} {t("edit.moveHint")}</p>
      <ol className="lines">
        {lines.map((l, index) => {
          const header = isHeader(l.text);
          if (!header) number++;
          return (
            <li key={l.key}
              className={["line", header ? "header" : "", dragged === index ? "dragging" : ""].filter(Boolean).join(" ")}
              onDragOver={(e) => {
                if (dragged === null) return;
                e.preventDefault();
                if (dragged !== index) {
                  onLines(moveLine(lines, dragged, index));
                  setDragged(index);
                }
              }}
              onDrop={(e) => e.preventDefault()}
            >
              <span className="handle" draggable aria-hidden="true" title={t("edit.move")}
                onDragStart={(e) => {
                  e.dataTransfer.effectAllowed = "move";
                  e.dataTransfer.setData("text/plain", l.text);
                  setDragged(index);
                }}
                onDragEnd={() => setDragged(null)}>⋮⋮</span>
              {numbered && !header && <span className="line-number">{number}</span>}
              <textarea
                ref={(el) => {
                  if (el) refs.current.set(l.key, el);
                  else refs.current.delete(l.key);
                }}
                rows={1} value={l.text} maxLength={4000} aria-label={numbered ? t("edit.step", { n: number }) : title}
                onChange={(e) => onLines(updateLine(lines, index, e.target.value, stripNumbering))}
                onKeyDown={onKey(index)}
              />
              <span className="row-buttons">
                <button type="button" className="icon" aria-label={t("edit.up")} title={t("edit.up")} disabled={index === 0}
                  onClick={() => onLines(moveLine(lines, index, index - 1))}>↑</button>
                <button type="button" className="icon" aria-label={t("edit.down")} title={t("edit.down")} disabled={index === lines.length - 1}
                  onClick={() => onLines(moveLine(lines, index, index + 1))}>↓</button>
                <button type="button" className="icon" aria-label={t("edit.removeLine", { text: l.text.slice(0, 30) })} title={t("common.remove")}
                  onClick={() => onLines(removeLine(lines, index))}>×</button>
              </span>
            </li>
          );
        })}
      </ol>
      <textarea ref={addRef} className="line-add" rows={1} value={input} placeholder={placeholder} aria-label={placeholder}
        onChange={(e) => onInput(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
            e.preventDefault();
            onInput(input + "\n");
          }
        }} />
    </section>
  );
}

// ---------------------------------------------------------------------------------------------
// Étiquettes (TagEditor)

function TagEditor({ tags, input, known, onTags, onInput }: {
  tags: string[];
  input: string;
  known: string[];
  onTags: (tags: string[]) => void;
  onInput: (value: string) => void;
}) {
  const { t } = useText();
  const add = (raw: string, list = tags): string[] => {
    const tag = normalizeTag(raw);
    return tag && !hasTag(list, tag) ? [...list, tag] : list;
  };
  const typed = tagKey(input);
  const suggestions = known.filter((x) => !hasTag(tags, x) && (typed === "" || tagKey(x).includes(typed))).slice(0, 12);
  return (
    <section className="tag-editor">
      <h2>{t("edit.tagsTitle")}</h2>
      <p className="muted small">{t("edit.tagsDetail")}</p>
      {tags.length > 0 && (
        <p className="chips">
          {tags.map((x) => (
            <button key={x} type="button" className="chip on" aria-label={t("edit.tagRemove", { tag: x })}
              onClick={() => onTags(tags.filter((y) => y !== x))}>{x} ×</button>
          ))}
        </p>
      )}
      <input value={input} placeholder={t("edit.tagPlaceholder")} aria-label={t("edit.tagsTitle")} maxLength={60}
        onChange={(e) => {
          const value = e.target.value;
          // Une virgule valide (« dessert, rapide »).
          if (value.includes(",")) {
            const parts = value.split(",");
            let next = tags;
            for (const part of parts.slice(0, -1)) next = add(part, next);
            onTags(next);
            onInput(parts[parts.length - 1].trimStart());
          } else onInput(value);
        }}
        onKeyDown={(e) => {
          if (e.key === "Enter") {
            e.preventDefault();
            onTags(add(input));
            onInput("");
          }
        }} />
      {suggestions.length > 0 && (
        <p className="chips suggestions">
          {suggestions.map((x) => (
            <button key={x} type="button" className="chip" onClick={() => {
              onTags(add(x));
              onInput("");
            }}>+ {x}</button>
          ))}
        </p>
      )}
    </section>
  );
}
