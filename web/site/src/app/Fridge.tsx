// « Mon frigo » (W14), comme l'application : ce que l'on a sous la main, en puces, gardé dans le
// compte ; les recettes de la bibliothèque classées par ingrédients manquants (sel, poivre, eau,
// huile et sucre toujours comptés) ; les manquants s'ajoutent aux courses. Réglage « Mon frigo
// dans les courses ». IA avancée (réglage de l'appareil) : photo du frigo (`recipe-ai` pantry, les
// aliments douteux sont marqués « à vérifier ») et recette inventée, qui cuit en arrière-plan.
import { useMemo, useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { fridgeSuggestions, goodMatch, withAdded } from "@shared/fridge.ts";
import { lowerNoAccents } from "@shared/ingredients.ts";
import { matchFridge } from "@shared/planning.ts";
import { recipeSelection } from "@shared/shopping.ts";
import { generatedInput, useCuissons } from "./cuissons.tsx";
import { FunctionError, scanPantry } from "./data.ts";
import { addToShopping, recipesIngredients } from "./detail.ts";
import { imagePart } from "./importing.ts";
import { readDevice } from "./local.ts";
import { aiError } from "./RecipeParts.tsx";
import { useFridge } from "./fridgeStore.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loading, Toast, type ToastMessage, useShared } from "./ui.tsx";

const SHOWN = 30;
const MAX_PHOTOS = 4;
const DEFAULT_SERVINGS = 4;
const MAX_SERVINGS = 12;

export function Fridge() {
  const { t, tn, lang } = useText();
  const { db, user } = useSession();
  const { recipes } = useShared();
  const fridge = useFridge();
  const [input, setInput] = useState("");
  const [editing, setEditing] = useState<{ entry: string; value: string } | null>(null);
  const [toast, setToast] = useState<ToastMessage | null>(null);
  const [adding, setAdding] = useState<string | null>(null);
  const heavyAi = readDevice().heavyAi;
  const cuissons = useCuissons();
  const [scanning, setScanning] = useState(false);
  const [uncertain, setUncertain] = useState<Set<string>>(new Set());
  const [servings, setServings] = useState(DEFAULT_SERVINGS);

  // Photo du frigo : les aliments reconnus s'ajoutent ; ceux dont l'IA doute sont à vérifier.
  const scan = async (files: FileList | null) => {
    const photos = Array.from(files ?? []).filter((f) => f.type.startsWith("image/")).slice(0, MAX_PHOTOS);
    if (!photos.length) return;
    setScanning(true);
    try {
      let parts;
      try {
        parts = await Promise.all(photos.map(imagePart));
      } catch {
        setToast({ text: t("import.unreadable") });
        return;
      }
      const found = await scanPantry(db, parts.map((p) => p.data_base64), lang);
      const before = new Set(fridge.items.map(lowerNoAccents));
      const added = found.filter((f) => !before.has(lowerNoAccents(f.name.trim())));
      await fridge.update((items) => withAdded(items, found.map((f) => f.name)));
      const doubtful = added.filter((f) => !f.sure).map((f) => lowerNoAccents(f.name.trim()));
      setUncertain((u) => new Set([...u, ...doubtful]));
      setToast({
        text: found.length === 0
          ? t("fridge.scanNone")
          : added.length === 0
          ? t("fridge.scanNothingNew")
          : doubtful.length === 0
          ? tn("fridge.scanAdded", added.length)
          : t("fridge.scanAddedCheck", { what: tn("fridge.scanAddedShort", added.length), n: doubtful.length }),
      });
    } catch (e) {
      setToast({ text: aiError(e instanceof FunctionError ? e.code : "", t) });
    } finally {
      setScanning(false);
    }
  };

  // Recette inventée avec ce qu'il y a : elle cuit en arrière-plan et arrive dans la bibliothèque.
  const invent = () => {
    if (!fridge.items.length) return;
    cuissons.start("GENERATED", generatedInput(servings, fridge.items));
    setToast({ text: t("fridge.generating"), action: { label: t("import.startedLibrary"), to: "/app/recipes" } });
  };

  const library = recipes.status === "ready" ? recipes.data : [];
  const allNames = useMemo(() => library.flatMap((r) => r.ingredientNames), [library]);
  const suggestions = fridgeSuggestions(allNames, input, fridge.items);
  const results = useMemo(() => {
    if (fridge.items.length === 0) return [];
    const candidates = library.map((r) => ({ id: r.id, ingredients: r.ingredientNames.map((name, i) => ({ id: String(i), name })) }));
    const byId = new Map(library.map((r) => [r.id, r]));
    return matchFridge(candidates, fridge.items).map((m) => {
      const recipe = byId.get(m.recipeId)!;
      return { recipe, match: m, missing: m.missingIngredientIds.map((i) => recipe.ingredientNames[Number(i)]) };
    });
  }, [library, fridge.items]);

  const save = (transform: (items: string[]) => string[]) =>
    fridge.update(transform).catch(() => setToast({ text: t("common.saveFailed") }));

  const typed = (value: string) => {
    // Une virgule ou un retour à la ligne valide l'entrée (« œufs, tomates »).
    if (/[,\n]/.test(value)) {
      void save((items) => withAdded(items, value.split(/[,\n]/)));
      setInput("");
    } else setInput(value);
  };

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (!input.trim()) return;
    void save((items) => withAdded(items, [input]));
    setInput("");
  };

  const rename = (entry: string, value: string) => {
    const clean = value.trim().toLowerCase();
    void save((items) => withAdded([], items.map((i) => (i === entry ? clean : i))));
    setUncertain((u) => {
      const next = new Set(u);
      next.delete(lowerNoAccents(entry));
      return next;
    });
    setEditing(null);
  };

  const addMissing = async (recipeId: string, servings: number | null, missingNames: string[]) => {
    setAdding(recipeId);
    try {
      const ingredients = (await recipesIngredients(db, [recipeId])).get(recipeId) ?? [];
      const wanted = new Set(missingNames.map(lowerNoAccents));
      const missing = ingredients.filter((i) => wanted.has(lowerNoAccents(i.name)));
      const selection = recipeSelection({ id: recipeId, servings, ingredients: missing }, new Set(), servings ?? 4);
      if (!selection) return;
      const { list, count } = await addToShopping(db, user.id, selection, t("detail.defaultList"));
      setToast({ text: tn("detail.shoppingAdded", count, { list }), action: { label: t("detail.shoppingOpen"), to: "/app/list" } });
    } catch {
      setToast({ text: t("common.saveFailed") });
    } finally {
      setAdding(null);
    }
  };

  const shown = results.slice(0, SHOWN);
  return (
    <>
      <div className="app-head">
        <div>
          <h1>{t("fridge.title")}</h1>
          <p className="muted">{t("fridge.subtitle")}</p>
        </div>
        {fridge.items.length > 0 && (
          <button className="btn ghost small" type="button" onClick={() => window.confirm(t("fridge.clearConfirm")) && void save(() => [])}>
            {t("fridge.clear")}
          </button>
        )}
      </div>

      <form className="inline-form fridge-form" onSubmit={submit}>
        <input value={input} placeholder={t("fridge.placeholder")} aria-label={t("fridge.placeholder")} maxLength={60}
          onChange={(e) => typed(e.target.value)} />
        <button className="btn primary small" type="submit" disabled={!input.trim()}>{t("common.add")}</button>
      </form>
      {heavyAi && (
        <div className="fridge-photo">
          <label className={scanning ? "btn ghost small file-pick disabled" : "btn ghost small file-pick"}>
            📷 {t(scanning ? "fridge.scanning" : "fridge.photo")}
            <input type="file" accept="image/*" multiple disabled={scanning} onChange={(e) => {
              void scan(e.target.files);
              e.target.value = "";
            }} />
          </label>
          <span className="muted small">{t("fridge.photoDetail")}</span>
        </div>
      )}
      {suggestions.length > 0 && (
        <div className="chips suggestions" aria-label={t("fridge.suggestions")}>
          {suggestions.map((s) => (
            <button key={s} type="button" className="chip ghost" onClick={() => {
              void save((items) => withAdded(items, [s]));
              setInput("");
            }}>+ {s}</button>
          ))}
        </div>
      )}

      {fridge.items.length > 0 && (
        <ul className="chips fridge-items">
          {fridge.items.map((entry) => (
            <li key={entry} className={uncertain.has(lowerNoAccents(entry)) ? "chip uncertain" : "chip"}>
              {editing?.entry === entry
                ? (
                  <form onSubmit={(e) => {
                    e.preventDefault();
                    rename(entry, editing.value);
                  }}>
                    <input autoFocus value={editing.value} aria-label={t("fridge.fix")} maxLength={60}
                      onChange={(e) => setEditing({ entry, value: e.target.value })}
                      onBlur={() => rename(entry, editing.value)}
                      onKeyDown={(e) => e.key === "Escape" && setEditing(null)} />
                  </form>
                )
                : <button type="button" className="chip-text" title={t("fridge.fix")} onClick={() => setEditing({ entry, value: entry })}>{entry}</button>}
              <button type="button" className="chip-remove" aria-label={t("fridge.remove", { name: entry })} title={t("common.remove")}
                onClick={() => void save((items) => items.filter((i) => i !== entry))}>×</button>
            </li>
          ))}
        </ul>
      )}

      {fridge.items.some((e) => uncertain.has(lowerNoAccents(e))) && <p className="muted small">{t("fridge.uncertainHint")}</p>}

      <label className="check fridge-setting">
        <input type="checkbox" checked={fridge.enabled} onChange={(e) => fridge.setEnabled(e.target.checked)} />
        <span>
          <strong>{t("fridge.pantry")}</strong>
          <span className="muted small"> {t("fridge.pantryDetail")}</span>
        </span>
      </label>

      {recipes.status === "loading" && <Loading />}
      {fridge.items.length === 0
        ? (
          <div className="notice">
            <strong>{t("fridge.empty")}</strong>
            <p>{t("fridge.emptyDetail")}</p>
          </div>
        )
        : results.length === 0
        ? <p className="notice">{t("fridge.noMatch")}</p>
        : (
          <ul className="fridge-results">
            {shown.map(({ recipe, match, missing }) => (
              <li key={recipe.id} className={goodMatch(match) ? "card fridge-result good" : "card fridge-result"}>
                <div>
                  <Link to={`/app/recipes/${recipe.id}`}><strong>{recipe.title}</strong></Link>
                  <p className="muted small">
                    {tn("fridge.matched", match.matchedCount, { all: match.matchedCount + match.missingCount })}
                  </p>
                  <p className="small">{missing.length === 0 ? t("fridge.haveAll") : t("fridge.missing", { names: missing.join(", ") })}</p>
                </div>
                {missing.length > 0 && (
                  <button className="btn ghost small" type="button" disabled={adding === recipe.id}
                    onClick={() => void addMissing(recipe.id, recipe.servings, missing)}>
                    🛒 {t("fridge.addMissing")}
                  </button>
                )}
              </li>
            ))}
          </ul>
        )}
      {heavyAi && fridge.items.length > 0 && (
        <div className="card fridge-invent">
          <div>
            <strong>{t(results.some((r) => goodMatch(r.match)) ? "fridge.inventOther" : "fridge.inventProminent")}</strong>
            <p className="muted small">{t("fridge.inventDetail")}</p>
          </div>
          <div className="btn-row">
            <span className="stepper">
              <button className="icon" type="button" aria-label={t("fridge.fewer")} disabled={servings <= 1}
                onClick={() => setServings((n) => Math.max(1, n - 1))}>−</button>
              <span>{tn("fridge.people", servings)}</span>
              <button className="icon" type="button" aria-label={t("fridge.more")} disabled={servings >= MAX_SERVINGS}
                onClick={() => setServings((n) => Math.min(MAX_SERVINGS, n + 1))}>+</button>
            </span>
            <button className="btn primary small" type="button" onClick={invent}>✨ {t("fridge.invent")}</button>
          </div>
        </div>
      )}
      <Toast message={toast} onDone={() => setToast(null)} />
    </>
  );
}
