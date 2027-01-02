// Livre de recettes d'une collection (CookbookPdf de l'application) : page de titre, puis une
// recette par page (photo, repères, ingrédients groupés, étapes numérotées). Le navigateur en fait
// un PDF avec « Imprimer » → « Enregistrer au format PDF » ; la mise en page est dans styles.css
// (@media print).
import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { ingredientLine, readIngredient } from "@shared/ingredients.ts";
import { stepWithQuantities } from "@shared/stepQuantities.ts";
import { getRecipe, listCollections, type Recipe, signedUrls } from "./data.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loading, minutes } from "./ui.tsx";

interface Book {
  title: string;
  recipes: Recipe[];
  photos: Record<string, string>;
}

export function Cookbook() {
  const { id = "" } = useParams();
  const { t, tn, lang } = useText();
  const { db } = useSession();
  const [book, setBook] = useState<Book | null>(null);
  const [state, setState] = useState<"loading" | "ready" | "missing" | "failed">("loading");
  const [progress, setProgress] = useState({ done: 0, all: 0 });

  useEffect(() => {
    let alive = true;
    (async () => {
      const collection = (await listCollections(db)).find((c) => c.id === id);
      if (!collection) {
        if (alive) setState("missing");
        return;
      }
      setProgress({ done: 0, all: collection.recipeIds.length });
      const recipes: Recipe[] = [];
      for (const recipeId of collection.recipeIds) {
        const recipe = await getRecipe(db, recipeId);
        if (!alive) return;
        if (recipe) recipes.push(recipe);
        setProgress((p) => ({ ...p, done: p.done + 1 }));
      }
      const paths = recipes.map((r) => r.image_path ?? r.thumb_path).filter((p): p is string => !!p);
      const photos = paths.length ? await signedUrls(db, paths).catch(() => ({})) : {};
      if (!alive) return;
      setBook({ title: collection.name, recipes, photos });
      setState("ready");
    })().catch(() => alive && setState("failed"));
    return () => {
      alive = false;
    };
  }, [db, id]);

  if (state === "missing") return <p className="notice">{t("collections.notFound")}</p>;
  if (state === "failed") return <p className="notice">{t("common.error")}</p>;
  if (!book) {
    return (
      <>
        <Loading />
        {progress.all > 0 && <p className="muted center">{t("book.loading", { done: progress.done, all: progress.all })}</p>}
      </>
    );
  }

  const total = (r: Recipe) => r.total_time ?? (((r.prep_time ?? 0) + (r.cook_time ?? 0)) || null);
  return (
    <div className="cookbook">
      <div className="no-print book-bar">
        <Link to={`/app/collections/${id}`}>← {book.title}</Link>
        <p className="muted">{t("book.hint")}</p>
        <button className="btn primary" type="button" onClick={() => window.print()}>{t("book.print")}</button>
      </div>
      <section className="book-page book-cover">
        <h1>{book.title}</h1>
        <p>{tn("book.recipes", book.recipes.length)}</p>
        <p className="muted">Faitout</p>
      </section>
      {book.recipes.map((r) => {
        const photo = book.photos[r.image_path ?? r.thumb_path ?? ""];
        const meta = [r.servings ? tn("book.servings", r.servings) : null, minutes(t, total(r))].filter(Boolean).join(" · ");
        let group: string | null = null;
        return (
          <article key={r.id} className="book-page">
            <h2>{r.title}</h2>
            {meta && <p className="book-meta">{meta}</p>}
            {r.description?.trim() && <p className="book-meta">{r.description.trim()}</p>}
            {photo && <img className="book-photo" src={photo} alt="" />}
            {r.ingredients.length > 0 && (
              <>
                <h3>{t("recipe.ingredients")}</h3>
                <ul className="book-ingredients">
                  {[...r.ingredients].sort((a, b) => a.position - b.position).map((i) => {
                    const heading = i.group_name && i.group_name !== group ? i.group_name : null;
                    group = i.group_name;
                    return (
                      <li key={i.id}>
                        {heading && <strong className="book-group">{heading}</strong>}
                        {ingredientLine(readIngredient(i), { system: "METRIC", lang })}
                      </li>
                    );
                  })}
                </ul>
              </>
            )}
            {r.steps.length > 0 && (
              <>
                <h3>{t("recipe.steps")}</h3>
                <ol className="book-steps">
                  {[...r.steps].sort((a, b) => a.position - b.position).map((s) => <li key={s.id}>{stepWithQuantities(s.text, r.ingredients, { system: "METRIC", lang })}</li>)}
                </ol>
              </>
            )}
            {r.notes?.trim() && (
              <>
                <h3>{t("recipe.notes")}</h3>
                <p className="notes-text">{r.notes.trim()}</p>
              </>
            )}
          </article>
        );
      })}
    </div>
  );
}
