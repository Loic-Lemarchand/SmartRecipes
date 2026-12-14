// Collections manuelles : liste, création (vide, ou remplie avec les recettes d'une étiquette),
// renommage, suppression, contenu, livre de recettes à imprimer ou enregistrer en PDF (W13).
import { useState, type FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { hasTag, tagCounts } from "@shared/library.ts";
import { createCollection, createCollectionWithRecipes, deleteCollection, listCollections, renameCollection, setInCollection, type Collection } from "./data.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, RecipePicker, useLoad, useShared } from "./ui.tsx";

const NAME_MAX = 60;

export function CollectionList() {
  const { t } = useText();
  const { db, user } = useSession();
  const [load, retry] = useLoad(() => listCollections(db), [db]);
  const { recipes } = useShared();
  const [name, setName] = useState("");
  const [tag, setTag] = useState("");
  const [busy, setBusy] = useState(false);
  const tags = recipes.status === "ready" ? tagCounts(recipes.data) : [];

  const create = async (e: FormEvent, all: Collection[]) => {
    e.preventDefault();
    if (!name.trim()) return;
    setBusy(true);
    try {
      if (tag && recipes.status === "ready") {
        await createCollectionWithRecipes(db, user.id, name, recipes.data.filter((r) => hasTag(r.tags, tag)).map((r) => r.id));
      } else {
        await createCollection(db, user.id, name, Math.max(0, ...all.map((c) => c.position)) + 1);
      }
      setName("");
      setTag("");
      retry();
    } catch {
      window.alert(t("common.saveFailed"));
    }
    setBusy(false);
  };

  return (
    <>
      <h1>{t("collections.title")}</h1>
      <p className="muted">{t("collections.lead")}</p>
      <Loaded load={load} retry={retry}>
        {(all) => (
          <>
            <form className="inline-form" onSubmit={(e) => create(e, all)}>
              <input aria-label={t("collections.name")} placeholder={t("collections.new")} value={name} maxLength={NAME_MAX}
                onChange={(e) => setName(e.target.value)} />
              {tags.length > 0 && (
                <select aria-label={t("collections.fillWith")} value={tag} onChange={(e) => {
                  setTag(e.target.value);
                  if (e.target.value && !name.trim()) setName(e.target.value.charAt(0).toUpperCase() + e.target.value.slice(1));
                }}>
                  <option value="">{t("collections.fillNone")}</option>
                  {tags.map((c) => <option key={c.tag} value={c.tag}>{t("collections.fillTag", { tag: c.tag, n: c.count })}</option>)}
                </select>
              )}
              <button className="btn primary small" type="submit" disabled={busy || !name.trim()}>{t("collections.create")}</button>
            </form>
            {all.length === 0 ? <p className="notice">{t("collections.empty")}</p> : (
              <ul className="tiles">
                {all.map((c) => (
                  <li key={c.id}>
                    <Link to={`/app/collections/${c.id}`} className="tile" style={c.color ? { borderLeftColor: c.color } : undefined}>
                      <strong>{c.emoji ? `${c.emoji} ` : ""}{c.name}</strong>
                      <span className="muted small">{t("collections.count", { n: c.recipeIds.length })}</span>
                    </Link>
                  </li>
                ))}
              </ul>
            )}
          </>
        )}
      </Loaded>
    </>
  );
}

export function CollectionView() {
  const { id = "" } = useParams();
  const { t } = useText();
  const { db, user } = useSession();
  const { recipes } = useShared();
  const navigate = useNavigate();
  const [load, retry, set] = useLoad(() => listCollections(db), [db]);
  const [adding, setAdding] = useState(false);

  const titles = new Map(recipes.status === "ready" ? recipes.data.map((r) => [r.id, r.title]) : []);

  const rename = async (c: Collection) => {
    const next = window.prompt(t("collections.renamePrompt"), c.name)?.trim();
    if (!next || next === c.name) return;
    try {
      await renameCollection(db, c.id, next.slice(0, NAME_MAX));
      retry();
    } catch {
      window.alert(t("common.saveFailed"));
    }
  };

  const remove = async (c: Collection) => {
    if (!window.confirm(t("collections.deleteConfirm", { name: c.name }))) return;
    try {
      await deleteCollection(db, c.id);
      navigate("/app/collections");
    } catch {
      window.alert(t("common.saveFailed"));
    }
  };

  const toggle = async (all: Collection[], c: Collection, recipeId: string, inside: boolean) => {
    set(all.map((x) => x.id === c.id
      ? { ...x, recipeIds: inside ? [...x.recipeIds, recipeId] : x.recipeIds.filter((r) => r !== recipeId) }
      : x));
    try {
      await setInCollection(db, user.id, c.id, recipeId, inside);
    } catch {
      set(all);
      window.alert(t("common.saveFailed"));
    }
  };

  return (
    <Loaded load={load} retry={retry}>
      {(all) => {
        const c = all.find((x) => x.id === id);
        if (!c) return <p className="notice">{t("collections.notFound")}</p>;
        // Une recette supprimée peut rester liée un instant : on n'affiche que les recettes connues.
        const inside = c.recipeIds.filter((r) => titles.has(r));
        return (
          <>
            <p><Link to="/app/collections">← {t("collections.title")}</Link></p>
            <div className="app-head">
              <h1>{c.emoji ? `${c.emoji} ` : ""}{c.name}</h1>
              <div className="btn-row">
                {inside.length > 0 && <Link className="btn ghost small" to={`/app/collections/${c.id}/book`}>📖 {t("book.open")}</Link>}
                <button className="btn ghost small" type="button" onClick={() => rename(c)}>{t("common.rename")}</button>
                <button className="btn ghost small danger" type="button" onClick={() => remove(c)}>{t("common.delete")}</button>
              </div>
            </div>
            {inside.length === 0 ? <p className="muted">{t("collections.emptyOne")}</p> : (
              <ul className="plain-list">
                {inside.map((r) => (
                  <li key={r}>
                    <Link to={`/app/recipes/${r}`}>{titles.get(r)}</Link>
                    <button className="linklike small" type="button" onClick={() => toggle(all, c, r, false)}>{t("common.remove")}</button>
                  </li>
                ))}
              </ul>
            )}
            {adding
              ? (
                <div className="card">
                  <RecipePicker exclude={c.recipeIds} onPick={(r) => void toggle(all, c, r.id, true)} />
                  <button className="btn ghost small" type="button" onClick={() => setAdding(false)}>{t("common.cancel")}</button>
                </div>
              )
              : <button className="btn primary small" type="button" onClick={() => setAdding(true)}>+ {t("collections.add")}</button>}
          </>
        );
      }}
    </Loaded>
  );
}
