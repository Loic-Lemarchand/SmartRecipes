// « À vérifier » (W15), comme ReviewScreen : une version à la fois, sans l'auteur ; « Oui,
// cohérente » ou « Non » avec des raisons ; « Passer ». La file est rechargée quand elle est vide.
import { useCallback, useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { type CommunityError, REVIEW_REASONS } from "@shared/community.ts";
import { ingredientLine, readIngredient } from "@shared/ingredients.ts";
import { stepWithQuantities } from "@shared/stepQuantities.ts";
import { CommunityFailure, publicImageUrl, review, reviewQueue, type ReviewItem } from "./communityData.ts";
import { ErrorNotice } from "./Community.tsx";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loading, minutes, RecipeNotes, Toast, type ToastMessage, useShared } from "./ui.tsx";

const failure = (e: unknown): CommunityError => (e instanceof CommunityFailure ? e.error : "NETWORK");

export function Review() {
  const { t, tn, lang } = useText();
  const { db } = useSession();
  const { prefs } = useShared();
  const [queue, setQueue] = useState<ReviewItem[] | null>(null);
  const [error, setError] = useState<CommunityError | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [reviewed, setReviewed] = useState(0);
  const [refusing, setRefusing] = useState(false);
  const [reasons, setReasons] = useState<string[]>([]);
  const [toast, setToast] = useState<ToastMessage | null>(null);

  const load = useCallback(() => {
    setError(null);
    setQueue(null);
    reviewQueue(db).then(setQueue, (e) => setError(failure(e)));
  }, [db]);
  useEffect(load, [load]);

  const next = (rest: ReviewItem[]) => {
    setRefusing(false);
    setReasons([]);
    if (rest.length === 0) load();
    else setQueue(rest);
  };

  const answer = async (approve: boolean) => {
    const item = queue?.[0];
    if (!item || submitting) return;
    setSubmitting(true);
    try {
      const status = await review(db, item.version_id, approve, approve ? [] : reasons);
      if (status === "VERIFIED") setToast({ text: t("cm.reviewVerified") });
      if (status === "REJECTED") setToast({ text: t("cm.reviewRejected") });
    } catch (e) {
      setToast({ text: t(`cm.err.${failure(e)}`) });
    }
    setSubmitting(false);
    setReviewed((n) => n + 1);
    next(queue!.slice(1));
  };

  const head = (
    <>
      <p><Link className="linklike small" to="/app/community">← {t("community.title")}</Link></p>
      <h1>{t("cm.review")}</h1>
      {reviewed > 0 && <p className="muted" role="status">{tn("cm.reviewDone", reviewed)}</p>}
    </>
  );

  if (error) {
    return (
      <div className="stack">
        {head}
        {error === "NOT_ELIGIBLE" ? <p className="notice">{t("cm.reviewNotAllowed")}</p> : <ErrorNotice error={error} onRetry={load} />}
      </div>
    );
  }
  if (!queue) return <div className="stack">{head}<Loading /></div>;
  const item = queue[0];
  if (!item) {
    return (
      <div className="stack">
        {head}
        <div className="empty-state">
          <h2>{t("cm.reviewEmpty")}</h2>
          <p className="muted">{t("cm.reviewEmptyDetail")}</p>
        </div>
      </div>
    );
  }
  const c = item.content;
  const total = c.total_time ?? (((c.prep_time ?? 0) + (c.cook_time ?? 0)) || null);
  let group: string | null = null;
  return (
    <div className="stack review-page">
      {head}
      <article className="card">
        <p className="kicker">{t("cm.reviewDish", { name: item.family_title, n: item.version_number })}</p>
        {item.image_path && <img className="public-photo" src={publicImageUrl(db, item.image_path)} alt="" />}
        <h2>{c.title}</h2>
        <p className="muted small">
          {[c.servings ? tn("common.servings", c.servings) : null, minutes(t, total),
            t("cm.reviewVotes", { yes: item.approve_count, no: item.reject_count })].filter(Boolean).join(" · ")}
        </p>
        {c.description && <p>{c.description}</p>}
        <div className="recipe-body">
          <section>
            <h3>{t("recipe.ingredients")}</h3>
            <ul className="plain-list">
              {c.ingredients.map((i, index) => {
                const heading = i.group && i.group !== group ? i.group : null;
                group = i.group;
                return (
                  <li key={index}>
                    {heading && <strong className="book-group">{heading}</strong>}
                    {ingredientLine(readIngredient(i), { system: prefs.unit_system, lang })}
                  </li>
                );
              })}
            </ul>
          </section>
          <section>
            <h3>{t("recipe.steps")}</h3>
            <ol className="book-steps">{c.steps.map((s, index) => <li key={index}>{stepWithQuantities(s.text, c.ingredients, { system: prefs.unit_system, lang })}</li>)}</ol>
            <RecipeNotes notes={c.notes} />
          </section>
        </div>
      </article>
      <section className="card">
        <p><strong>{t("cm.reviewQuestion")}</strong></p>
        {!refusing
          ? (
            <div className="btn-row">
              <button className="btn primary small" type="button" disabled={submitting} onClick={() => void answer(true)}>{t("cm.reviewYes")}</button>
              <button className="btn ghost small" type="button" disabled={submitting} onClick={() => setRefusing(true)}>{t("cm.reviewNo")}</button>
              <button className="linklike small" type="button" disabled={submitting} onClick={() => next(queue.slice(1))}>{t("cm.reviewSkip")}</button>
            </div>
          )
          : (
            <>
              <p className="muted small">{t("cm.reviewWhat")}</p>
              <div className="chips">
                {REVIEW_REASONS.map((r) => {
                  const on = reasons.includes(r);
                  return (
                    <button key={r} type="button" className={on ? "chip on" : "chip"} aria-pressed={on}
                      onClick={() => setReasons(on ? reasons.filter((x) => x !== r) : [...reasons, r])}>{t(`cm.rr.${r}`)}</button>
                  );
                })}
              </div>
              <div className="btn-row">
                <button className="btn primary small" type="button" disabled={submitting} onClick={() => void answer(false)}>{t("cm.reviewSend")}</button>
                <button className="btn ghost small" type="button" disabled={submitting} onClick={() => setRefusing(false)}>{t("common.cancel")}</button>
              </div>
            </>
          )}
      </section>
      <Toast message={toast} onDone={() => setToast(null)} />
    </div>
  );
}
