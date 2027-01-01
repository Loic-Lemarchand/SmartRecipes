// Recettes épinglées « à faire » (2027-01-01), comme PinnedUi dans l'application : tableau en tête de la
// bibliothèque et question posée quand une recette épinglée est terminée.
import { useState } from "react";
import { Link } from "react-router-dom";
import type { LibraryRecipe } from "./data.ts";
import { useText } from "./text.ts";
import { Modal } from "./ui.tsx";

const FOLDED_COUNT = 4;

export function PinnedBoard({ recipes, photos, onUnpin }: {
  recipes: LibraryRecipe[];
  photos: Record<string, string>;
  onUnpin: (recipe: LibraryRecipe) => void;
}) {
  const { t, tn } = useText();
  const [expanded, setExpanded] = useState(false);
  const shown = expanded ? recipes : recipes.slice(0, FOLDED_COUNT);
  return (
    <section className="pinned" aria-label={t("pinned.title")}>
      <div className="pinned-head">
        <h2><span aria-hidden="true">📌</span> {t("pinned.title")}</h2>
        <span className="muted small">{tn("recipes.count", recipes.length)}</span>
      </div>
      <ul>
        {shown.map((r) => {
          const photo = photos[r.thumb_path ?? r.image_path ?? ""];
          return (
            <li key={r.id}>
              <Link to={`/app/recipes/${r.id}`} className="recipe-card">
                <div className="thumb">{photo ? <img src={photo} alt="" loading="lazy" /> : <span aria-hidden="true">🍲</span>}</div>
                <div className="body"><strong>{r.title}</strong></div>
              </Link>
              <button className="unpin" type="button" onClick={() => onUnpin(r)} title={t("pinned.unpin")}
                aria-label={t("pinned.unpinNamed", { title: r.title })}>📌</button>
            </li>
          );
        })}
      </ul>
      {recipes.length > FOLDED_COUNT && (
        <button className="link-btn" type="button" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
          {expanded ? t("pinned.showLess") : t("pinned.showAll", { n: recipes.length })}
        </button>
      )}
    </section>
  );
}

/** « La désépingler ? » ; fermer sans répondre garde l'épingle et la question reviendra. */
export function UnpinDialog({ title, onAnswer, onDismiss }: {
  title: string;
  onAnswer: (unpin: boolean, remember: boolean) => void;
  onDismiss: () => void;
}) {
  const { t } = useText();
  const [never, setNever] = useState(false);
  return (
    <Modal title={t("pinned.askTitle")} onClose={onDismiss}>
      <p>{t("pinned.askDetail", { title })}</p>
      <label className="check never">
        <input type="checkbox" checked={never} onChange={(e) => setNever(e.target.checked)} />
        <span>
          {t("pinned.never")}
          <span className="muted small block">{t("pinned.neverDetail")}</span>
        </span>
      </label>
      <div className="btn-row end">
        <button className="btn ghost" type="button" onClick={() => onAnswer(false, never)}>{t("pinned.keep")}</button>
        <button className="btn primary" type="button" onClick={() => onAnswer(true, never)}>{t("pinned.unpin")}</button>
      </div>
    </Modal>
  );
}
