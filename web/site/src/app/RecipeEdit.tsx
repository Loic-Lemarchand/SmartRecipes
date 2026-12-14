// Créer, modifier ou importer une recette. L'import (parse-recipe) ouvre ce même formulaire,
// pré-rempli, pour vérifier avant d'enregistrer.
import { useState, type FormEvent } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import { isUnitCode, resolveUnit, unitLabel, UNITS, type Lang, type UnitCode } from "@shared/ingredients.ts";
import type { RecipeDraft } from "@shared/bounds.ts";
import { FunctionError, getRecipe, parseUrl, saveRecipe, type ParsedRecipe, type Recipe } from "./data.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, useLoad, useShared } from "./ui.tsx";

interface IngredientRow {
  key: string;
  id: string | null;
  quantity: string;
  unit: string;
  name: string;
  note: string;
  group: string;
  original: string | null;
  quantityMax: number | null;
}

interface StepRow {
  key: string;
  id: string | null;
  text: string;
  timer: string;
}

interface Form {
  title: string;
  description: string;
  servings: string;
  prep: string;
  cook: string;
  total: string;
  tags: string;
  sourceUrl: string;
  sourceName: string;
  language: string | null;
  cuisine: string | null;
  ingredients: IngredientRow[];
  steps: StepRow[];
}

const key = () => crypto.randomUUID();
const num = (v: number | null | undefined) => (v === null || v === undefined ? "" : String(v));

/** Libellé d'une unité dans le champ (« pièce » plutôt que rien pour PIECE). */
function unitText(code: UnitCode, lang: Lang): string {
  if (code === "PIECE") return lang === "fr" ? "pièce" : "piece";
  return unitLabel(code, lang);
}

function storedUnitText(stored: string | null, lang: Lang): string {
  if (!stored) return "";
  return isUnitCode(stored) ? unitText(stored, lang) : stored;
}

function emptyIngredient(): IngredientRow {
  return { key: key(), id: null, quantity: "", unit: "", name: "", note: "", group: "", original: null, quantityMax: null };
}

function emptyStep(): StepRow {
  return { key: key(), id: null, text: "", timer: "" };
}

function fromRecipe(r: Recipe, lang: Lang): Form {
  return {
    title: r.title, description: r.description ?? "", servings: num(r.servings), prep: num(r.prep_time),
    cook: num(r.cook_time), total: num(r.total_time), tags: r.tags.join(", "), sourceUrl: r.source_url ?? "",
    sourceName: r.source_name ?? "", language: r.language, cuisine: r.cuisine,
    ingredients: r.ingredients.map((i) => ({
      key: i.id, id: i.id, quantity: num(i.quantity), unit: storedUnitText(i.unit, lang), name: i.name,
      note: i.note ?? "", group: i.group_name ?? "", original: i.original_text, quantityMax: i.quantity_max,
    })),
    steps: r.steps.map((s) => ({ key: s.id, id: s.id, text: s.text, timer: s.timer_seconds ? num(Math.round(s.timer_seconds / 60)) : "" })),
  };
}

/** Recette lue par parse-recipe : unités reconnues comme dans l'application (UnitCatalog). */
export function fromParsed(p: ParsedRecipe, lang: Lang): Form {
  return {
    title: p.title ?? "", description: p.description ?? "", servings: num(p.servings), prep: num(p.prep_time),
    cook: num(p.cook_time), total: num(p.total_time), tags: (p.tags ?? []).join(", "), sourceUrl: p.source_url ?? "",
    sourceName: p.source_name ?? "", language: p.language ?? null, cuisine: p.cuisine ?? null,
    ingredients: (p.ingredients ?? []).map((i) => {
      const code = resolveUnit(i.unit);
      return {
        ...emptyIngredient(), quantity: num(i.quantity), unit: code ? unitText(code, lang) : (i.unit ?? "").trim(),
        name: i.name, note: i.note ?? "", group: i.group ?? "",
      };
    }),
    steps: [...(p.steps ?? [])].sort((a, b) => a.order - b.order).map((s) => ({
      ...emptyStep(), text: s.text, timer: s.timer_seconds ? num(Math.max(1, Math.round(s.timer_seconds / 60))) : "",
    })),
  };
}

const EMPTY: Form = {
  title: "", description: "", servings: "4", prep: "", cook: "", total: "", tags: "", sourceUrl: "", sourceName: "",
  language: null, cuisine: null, ingredients: [emptyIngredient()], steps: [emptyStep()],
};

function parseNumber(text: string): number | null {
  const clean = text.trim().replace(",", ".");
  if (!clean) return null;
  const value = Number(clean);
  return Number.isFinite(value) ? value : null;
}

function parseInteger(text: string): number | null {
  const value = parseNumber(text);
  return value === null ? null : Math.round(value);
}

function toDraft(f: Form): { draft: RecipeDraft; ingredientIds: (string | null)[]; stepIds: (string | null)[] } {
  const ingredients = f.ingredients.filter((i) => i.name.trim());
  const steps = f.steps.filter((s) => s.text.trim());
  return {
    draft: {
      title: f.title, description: f.description, servings: parseInteger(f.servings), prep_time: parseInteger(f.prep),
      cook_time: parseInteger(f.cook), total_time: parseInteger(f.total), cuisine: f.cuisine,
      tags: f.tags.split(",").map((x) => x.trim()).filter(Boolean), source_url: f.sourceUrl || null,
      source_name: f.sourceName || null, language: f.language,
      ingredients: ingredients.map((i) => {
        const quantity = parseNumber(i.quantity);
        return {
          name: i.name, quantity, quantity_max: quantity === null ? null : i.quantityMax,
          unit: resolveUnit(i.unit) ?? (i.unit.trim() || null), note: i.note || null, group_name: i.group || null,
          original_text: i.original,
        };
      }),
      steps: steps.map((s) => {
        const minutes = parseInteger(s.timer);
        return { text: s.text, timer_seconds: minutes && minutes > 0 ? minutes * 60 : null };
      }),
    },
    ingredientIds: ingredients.map((i) => i.id),
    stepIds: steps.map((s) => s.id),
  };
}

export function RecipeEdit() {
  const { id } = useParams();
  const { db } = useSession();
  const { lang } = useText();
  const location = useLocation();
  const imported = (location.state as { imported?: Form } | null)?.imported;
  const [load, retry] = useLoad(async () => (id ? await getRecipe(db, id) : null), [db, id]);
  if (!id) return <Editor existing={null} initial={imported ?? EMPTY} imported={!!imported} />;
  return (
    <Loaded load={load} retry={retry}>
      {(recipe) => recipe ? <Editor existing={recipe} initial={fromRecipe(recipe, lang)} imported={false} /> : <NotFound />}
    </Loaded>
  );
}

function NotFound() {
  const { t } = useText();
  return <p className="notice">{t("recipe.notFound")}</p>;
}

function Editor({ existing, initial, imported }: { existing: Recipe | null; initial: Form; imported: boolean }) {
  const { t, lang } = useText();
  const { db, user } = useSession();
  const { reloadRecipes } = useShared();
  const navigate = useNavigate();
  const [form, setForm] = useState<Form>(initial);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<"titleMissing" | "saveFailed" | null>(null);

  const set = <K extends keyof Form>(k: K, v: Form[K]) => setForm((f) => ({ ...f, [k]: v }));
  const setIngredient = (index: number, patch: Partial<IngredientRow>) =>
    set("ingredients", form.ingredients.map((r, i) => (i === index ? { ...r, ...patch } : r)));
  const setStep = (index: number, patch: Partial<StepRow>) =>
    set("steps", form.steps.map((r, i) => (i === index ? { ...r, ...patch } : r)));
  const move = <T,>(rows: T[], from: number, to: number): T[] => {
    if (to < 0 || to >= rows.length) return rows;
    const copy = [...rows];
    const [row] = copy.splice(from, 1);
    copy.splice(to, 0, row);
    return copy;
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!form.title.trim()) {
      setError("titleMissing");
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const saved = await saveRecipe(db, user.id, toDraft(form), existing, imported ? "IMPORTED" : "CREATED", t("edit.untitled"));
      reloadRecipes();
      navigate(`/app/recipes/${saved}`, { replace: true });
    } catch {
      setError("saveFailed");
      setBusy(false);
    }
  };

  const heading = existing ? "edit.editTitle" : imported ? "edit.importTitle" : "edit.newTitle";
  const back = existing ? `/app/recipes/${existing.id}` : "/app/recipes";
  return (
    <form className="form wide" onSubmit={submit} noValidate>
      <p><Link to={back}>← {t("common.back")}</Link></p>
      <h1>{t(heading)}</h1>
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
            <input inputMode="numeric" value={form[k]} onChange={(e) => set(k, e.target.value)} />
          </label>
        ))}
      </div>
      <label>
        {t("edit.tags")}
        <input value={form.tags} onChange={(e) => set("tags", e.target.value)} />
      </label>

      <h2>{t("edit.ingredients")}</h2>
      <datalist id="units">
        {(Object.keys(UNITS) as UnitCode[]).map((u) => <option key={u} value={unitText(u, lang)} />)}
      </datalist>
      <ol className="rows">
        {form.ingredients.map((row, index) => (
          <li key={row.key} className="row ingredient-row">
            <input aria-label={t("edit.quantity")} placeholder={t("edit.quantity")} inputMode="decimal" value={row.quantity}
              onChange={(e) => setIngredient(index, { quantity: e.target.value, quantityMax: null })} />
            <input aria-label={t("edit.unit")} placeholder={t("edit.unit")} list="units" value={row.unit} maxLength={20}
              onChange={(e) => setIngredient(index, { unit: e.target.value })} />
            <input aria-label={t("edit.name")} placeholder={t("edit.name")} value={row.name} maxLength={200}
              onChange={(e) => setIngredient(index, { name: e.target.value, original: null })} />
            <input aria-label={t("edit.note")} placeholder={t("edit.note")} value={row.note} maxLength={500}
              onChange={(e) => setIngredient(index, { note: e.target.value })} />
            <input aria-label={t("edit.group")} placeholder={t("edit.group")} value={row.group} maxLength={80}
              onChange={(e) => setIngredient(index, { group: e.target.value })} />
            <RowButtons
              onUp={() => set("ingredients", move(form.ingredients, index, index - 1))}
              onDown={() => set("ingredients", move(form.ingredients, index, index + 1))}
              onRemove={() => set("ingredients", form.ingredients.filter((_, i) => i !== index))}
            />
          </li>
        ))}
      </ol>
      <button className="btn ghost small" type="button" onClick={() => set("ingredients", [...form.ingredients, emptyIngredient()])}>
        + {t("edit.addIngredient")}
      </button>

      <h2>{t("edit.steps")}</h2>
      <ol className="rows">
        {form.steps.map((row, index) => (
          <li key={row.key} className="row step-row">
            <textarea aria-label={t("edit.step", { n: index + 1 })} placeholder={t("edit.step", { n: index + 1 })} rows={3}
              value={row.text} maxLength={4000} onChange={(e) => setStep(index, { text: e.target.value })} />
            <input aria-label={t("edit.timer")} placeholder={t("edit.timer")} inputMode="numeric" value={row.timer}
              onChange={(e) => setStep(index, { timer: e.target.value })} />
            <RowButtons
              onUp={() => set("steps", move(form.steps, index, index - 1))}
              onDown={() => set("steps", move(form.steps, index, index + 1))}
              onRemove={() => set("steps", form.steps.filter((_, i) => i !== index))}
            />
          </li>
        ))}
      </ol>
      <button className="btn ghost small" type="button" onClick={() => set("steps", [...form.steps, emptyStep()])}>
        + {t("edit.addStep")}
      </button>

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
        <Link className="btn ghost" to={back}>{t("common.cancel")}</Link>
      </div>
    </form>
  );
}

function RowButtons({ onUp, onDown, onRemove }: { onUp: () => void; onDown: () => void; onRemove: () => void }) {
  const { t } = useText();
  return (
    <span className="row-buttons">
      <button type="button" className="icon" aria-label={t("edit.up")} title={t("edit.up")} onClick={onUp}>↑</button>
      <button type="button" className="icon" aria-label={t("edit.down")} title={t("edit.down")} onClick={onDown}>↓</button>
      <button type="button" className="icon" aria-label={t("common.remove")} title={t("common.remove")} onClick={onRemove}>×</button>
    </span>
  );
}

type ImportError = "invalidUrl" | "SOURCE_INACCESSIBLE" | "NO_RECIPE_FOUND" | "QUOTA_EXCEEDED" | "RATE_LIMITED" | "AI" | "other";

function importError(code: string): ImportError {
  if (code === "SOURCE_INACCESSIBLE" || code === "NO_RECIPE_FOUND" || code === "QUOTA_EXCEEDED" || code === "RATE_LIMITED") return code;
  if (code.startsWith("AI_")) return "AI";
  return "other";
}

export function RecipeImport() {
  const { t, lang } = useText();
  const { db } = useSession();
  const navigate = useNavigate();
  const [url, setUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ImportError | null>(null);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    const address = url.trim();
    if (!/^https?:\/\/\S+\.\S+/i.test(address)) {
      setError("invalidUrl");
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const parsed = await parseUrl(db, address, lang);
      navigate("/app/recipes/new", { state: { imported: fromParsed(parsed, lang) } });
    } catch (failure) {
      setError(importError(failure instanceof FunctionError ? failure.code : "other"));
      setBusy(false);
    }
  };

  return (
    <form className="form" onSubmit={submit} noValidate>
      <p><Link to="/app/recipes">← {t("nav.recipes")}</Link></p>
      <h1>{t("import.title")}</h1>
      <p className="lead">{t("import.lead")}</p>
      <label>
        {t("import.url")}
        <input type="url" inputMode="url" placeholder="https://" value={url} onChange={(e) => setUrl(e.target.value)} />
      </label>
      {error && <p className="error" role="alert">{t(error === "invalidUrl" ? "import.invalidUrl" : `import.err.${error}`)}</p>}
      <button className="btn primary" type="submit" disabled={busy}>{t(busy ? "import.busy" : "import.submit")}</button>
    </form>
  );
}
