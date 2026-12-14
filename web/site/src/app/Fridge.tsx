// « Mon frigo » (W14), comme l'application : ce que l'on a sous la main, en puces, gardé dans le
// compte ; les recettes de la bibliothèque classées par ingrédients manquants (sel, poivre, eau,
// huile et sucre toujours comptés) ; les manquants s'ajoutent aux courses. Réglage « Mon frigo
// dans les courses ». La photo du frigo et la recette inventée par l'IA restent dans l'application.
import { useMemo, useState, type FormEvent } from "react";
import { Link } from "react-router-dom";
import { fridgeSuggestions, goodMatch, withAdded } from "@shared/fridge.ts";
import { lowerNoAccents } from "@shared/ingredients.ts";
import { matchFridge } from "@shared/planning.ts";
import { recipeSelection } from "@shared/shopping.ts";
import { addToShopping, recipesIngredients } from "./detail.ts";
import { useFridge } from "./fridgeStore.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loading, Toast, type ToastMessage, useShared } from "./ui.tsx";

const SHOWN = 30;

export function Fridge() {
  const { t, tn } = useText();
  const { db, user } = useSession();
  const { recipes } = useShared();
  const fridge = useFridge();
  const [input, setInput] = useState("");
  const [editing, setEditing] = useState<{ entry: string; value: string } | null>(null);
  const [toast, setToast] = useState<ToastMessage | null>(null);
  const [adding, setAdding] = useState<string | null>(null);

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
            <li key={entry} className="chip">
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
      <Toast message={toast} onDone={() => setToast(null)} />
    </>
  );
}
