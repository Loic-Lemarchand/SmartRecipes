// Fiche publique de la communauté (W15) : contenu de la version publiée, « Ajouter à mes recettes »
// (copie privée), note (après l'ajout), signalement, masquer l'auteur sur ce navigateur, variantes
// du même plat. Comme PublicRecipeScreen de l'application.
import { useEffect, useState, type FormEvent } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { type CommunityError, MAX_REPORT_NOTE, REPORT_REASONS, type ReportReason } from "@shared/community.ts";
import { ingredientLine, readIngredient } from "@shared/ingredients.ts";
import { stepWithQuantities } from "@shared/stepQuantities.ts";
import {
  CommunityFailure, familyVariants, type FamilyVariant, type PublicRecipe as Recipe, publicImageUrl, rate, report, saveCopy, variant,
} from "./communityData.ts";
import { ErrorNotice } from "./Community.tsx";
import { readBlocked, writeBlocked } from "./local.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loading, minutes, Modal, RecipeNotes, Toast, type ToastMessage, useShared } from "./ui.tsx";

const failure = (e: unknown): CommunityError => (e instanceof CommunityFailure ? e.error : "NETWORK");

export function PublicRecipe() {
  const { id = "" } = useParams();
  const { t, tn, lang } = useText();
  const { db, user } = useSession();
  const { prefs, reloadRecipes } = useShared();
  const navigate = useNavigate();
  const [recipe, setRecipe] = useState<Recipe | null>(null);
  const [error, setError] = useState<CommunityError | null>(null);
  const [tick, setTick] = useState(0);
  const [saving, setSaving] = useState(false);
  const [copyId, setCopyId] = useState<string | null>(null);
  const [rating, setRating] = useState(false);
  const [reporting, setReporting] = useState(false);
  const [variantsOpen, setVariantsOpen] = useState(false);
  const [toast, setToast] = useState<ToastMessage | null>(null);

  useEffect(() => {
    let alive = true;
    setError(null);
    setRecipe(null);
    variant(db, id).then((r) => alive && setRecipe(r), (e) => alive && setError(failure(e)));
    return () => {
      alive = false;
    };
  }, [db, id, tick]);

  if (error) return <ErrorNotice error={error} onRetry={() => setTick((n) => n + 1)} />;
  if (!recipe) return <Loading />;
  const c = recipe.content;

  const add = async () => {
    setSaving(true);
    try {
      const newId = await saveCopy(db, user.id, recipe.variant_id, lang, t("edit.untitled"));
      setCopyId(newId);
      setRecipe({ ...recipe, saved: true, can_rate: !recipe.mine });
      reloadRecipes();
      setToast({ text: t(recipe.mine ? "cm.addedCopy" : "cm.added"), action: { label: t("cm.openCopy"), to: `/app/recipes/${newId}` } });
    } catch (e) {
      setToast({ text: t(`cm.err.${failure(e)}`) });
    }
    setSaving(false);
  };

  const give = async (stars: number) => {
    if (rating) return;
    setRating(true);
    try {
      const r = await rate(db, recipe.variant_id, stars);
      setRecipe({ ...recipe, my_stars: stars, rating_avg: r.rating_avg, rating_count: r.rating_count });
      setToast({ text: t("cm.thanks") });
    } catch (e) {
      setToast({ text: t(`cm.err.${failure(e)}`) });
    }
    setRating(false);
  };

  const block = () => {
    const pseudo = recipe.author_pseudo;
    if (!pseudo || !window.confirm(t("cm.blockConfirm", { name: pseudo }))) return;
    const next = readBlocked();
    next.add(pseudo.toLowerCase());
    writeBlocked(next);
    navigate("/app/community", { state: { blocked: pseudo } });
  };

  const total = c.total_time ?? (((c.prep_time ?? 0) + (c.cook_time ?? 0)) || null);
  const image = recipe.image_path ? publicImageUrl(db, recipe.image_path) : null;
  let group: string | null = null;
  return (
    <article className="public-recipe">
      <p><Link className="linklike small" to="/app/community">← {t("community.title")}</Link></p>
      {image && <img className="public-photo" src={image} alt="" />}
      <p className="kicker">
        {recipe.mine ? t("community.byYou") : recipe.author_pseudo ? t("community.by", { name: `@${recipe.author_pseudo}` }) : t("cm.authorDeleted")}
      </p>
      <div className="app-head">
        <h1>{c.title}</h1>
        {/* Aussi sur ses propres recettes publiées (2026-12-19) : sinon impossibles à ajouter ou à cuisiner. */}
        {copyId
          ? <Link className="btn primary small" to={`/app/recipes/${copyId}`}>{t("cm.openCopy")}</Link>
          : (
            <button className="btn primary small" type="button" disabled={saving} onClick={add}>
              {t(saving ? "cm.adding" : recipe.mine ? "cm.addCopy" : recipe.saved ? "cm.alreadySaved" : "cm.add")}
            </button>
          )}
      </div>
      <p className="badges">
        {recipe.official && <span className="tag">{t("community.official")}</span>}
        <span className="tag">{recipe.status === "VERIFIED" ? t("community.verified") : t("community.unverifiedBadge")}</span>
        {recipe.rating_count > 0 && recipe.rating_avg !== null && (
          <span className="muted small">
            ★ {recipe.rating_avg.toLocaleString(lang, { maximumFractionDigits: 1, minimumFractionDigits: 1 })} ({recipe.rating_count})
          </span>
        )}
      </p>
      <p className="muted">
        {[
          c.servings ? tn("common.servings", c.servings) : null, minutes(t, total),
          c.difficulty && ["EASY", "MEDIUM", "HARD"].includes(c.difficulty) ? t(`cm.difficulty.${c.difficulty as "EASY"}`) : null,
          c.cuisine,
        ].filter(Boolean).join(" · ")}
      </p>
      {c.tags.length > 0 && <p className="chips">{c.tags.map((tag) => <span key={tag} className="chip">{tag}</span>)}</p>}
      {c.description && <p>{c.description}</p>}
      <div className="recipe-body">
        <section>
          <h2>{t("recipe.ingredients")}</h2>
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
          <h2>{t("recipe.steps")}</h2>
          <ol className="book-steps">{c.steps.map((s, index) => <li key={index}>{stepWithQuantities(s.text, c.ingredients, { system: prefs.unit_system, lang })}</li>)}</ol>
          <RecipeNotes notes={c.notes} />
        </section>
      </div>
      <p className="muted small">
        {[
          c.source_name ? t("cm.source", { name: c.source_name }) : null,
          c.image_credit?.author ? t("cm.photoBy", { name: c.image_credit.author }) : null,
          recipe.published_at ? t("cm.publishedOn", { date: new Date(recipe.published_at).toLocaleDateString(lang === "fr" ? "fr-FR" : "en-GB") }) : null,
          t("cm.version", { n: recipe.version_number }),
        ].filter(Boolean).join(" · ")}
        {c.source_url && <> · <a href={c.source_url} target="_blank" rel="noopener noreferrer nofollow">{new URL(c.source_url).hostname}</a></>}
      </p>

      <section className="card">
        <h2>{t("cm.rate")}</h2>
        {recipe.mine
          ? <p className="muted small">{t("cm.mine")}</p>
          : recipe.can_rate
          ? (
            <div className="stars" role="radiogroup" aria-label={t("cm.rate")}>
              {[1, 2, 3, 4, 5].map((n) => (
                <button key={n} type="button" role="radio" aria-checked={recipe.my_stars === n} aria-label={tn("cm.star", n)}
                  className={(recipe.my_stars ?? 0) >= n ? "star on" : "star"} disabled={rating} onClick={() => void give(n)}>★</button>
              ))}
            </div>
          )
          : <p className="muted small">{t("cm.rateHint")}</p>}
      </section>

      <div className="btn-row">
        <button className="btn ghost small" type="button" onClick={() => setVariantsOpen(true)}>
          {t("community.variants")} ({recipe.variant_count})
        </button>
        {!recipe.mine && (
          <button className="btn ghost small" type="button" disabled={recipe.reported} onClick={() => setReporting(true)}>
            {t(recipe.reported ? "cm.reported" : "cm.report")}
          </button>
        )}
        {!recipe.mine && recipe.author_pseudo && (
          <button className="btn ghost small danger" type="button" onClick={block}>{t("cm.block")}</button>
        )}
      </div>

      {reporting && (
        <ReportDialog onClose={() => setReporting(false)} onSend={async (reason, note) => {
          try {
            const hidden = await report(db, recipe.variant_id, reason, note);
            setRecipe({ ...recipe, reported: true });
            setReporting(false);
            setToast({ text: t(hidden ? "cm.reportHidden" : "cm.reportSent") });
          } catch (e) {
            setToast({ text: t(`cm.err.${failure(e)}`) });
          }
        }} />
      )}
      {variantsOpen && <VariantsDialog recipe={recipe} onClose={() => setVariantsOpen(false)} />}
      <Toast message={toast} onDone={() => setToast(null)} />
    </article>
  );
}

function ReportDialog({ onClose, onSend }: { onClose: () => void; onSend: (reason: ReportReason, note: string) => Promise<void> }) {
  const { t } = useText();
  const [reason, setReason] = useState<ReportReason | null>(null);
  const [note, setNote] = useState("");
  const [sending, setSending] = useState(false);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!reason) return;
    setSending(true);
    await onSend(reason, note);
    setSending(false);
  };
  return (
    <Modal title={t("cm.reportTitle")} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <fieldset className="plain-fieldset">
          {REPORT_REASONS.map((r) => (
            <label key={r} className="check">
              <input type="radio" name="report-reason" checked={reason === r} onChange={() => setReason(r)} />
              {t(`cm.reason.${r}`)}
            </label>
          ))}
        </fieldset>
        <label>
          {t("cm.reportNote")}
          <textarea rows={3} maxLength={MAX_REPORT_NOTE} value={note} onChange={(e) => setNote(e.target.value)} />
        </label>
        <div className="btn-row">
          <button className="btn primary small" type="submit" disabled={!reason || sending}>{t("cm.reportSend")}</button>
          <button className="btn ghost small" type="button" onClick={onClose}>{t("common.cancel")}</button>
        </div>
      </form>
    </Modal>
  );
}

function VariantsDialog({ recipe, onClose }: { recipe: Recipe; onClose: () => void }) {
  const { t, lang } = useText();
  const { db } = useSession();
  const [list, setList] = useState<FamilyVariant[] | null | "failed">(null);
  useEffect(() => {
    let alive = true;
    familyVariants(db, recipe.family_id).then((v) => alive && setList(v), () => alive && setList("failed"));
    return () => {
      alive = false;
    };
  }, [db, recipe.family_id]);
  return (
    <Modal title={t("community.variantsOf", { name: recipe.family_title })} onClose={onClose}>
      {list === null && <Loading />}
      {list === "failed" && <p className="notice">{t("community.unavailable")}</p>}
      {Array.isArray(list) && list.length === 0 && <p className="muted">{t("community.variantsNone")}</p>}
      {Array.isArray(list) && list.length > 0 && (
        <ul className="variant-list">
          {list.map((v) => (
            <li key={v.variant_id}>
              {v.variant_id === recipe.variant_id
                ? <strong>{v.title}</strong>
                : <Link to={`/app/community/${v.variant_id}`} onClick={onClose}><strong>{v.title}</strong></Link>}
              <span className="muted small">
                {[
                  v.is_mine ? t("community.byYou") : v.author_pseudo ? t("community.by", { name: `@${v.author_pseudo}` }) : "",
                  v.rating_count > 0 && v.rating_avg !== null ? `★ ${v.rating_avg.toLocaleString(lang, { maximumFractionDigits: 1 })} (${v.rating_count})` : "",
                ].filter(Boolean).join(" · ")}
              </span>
              <span className="badges">
                {v.is_official && <span className="tag">{t("community.official")}</span>}
                <span className="tag">{v.public_state === "VERIFIED" ? t("community.verified") : t("community.unverifiedBadge")}</span>
              </span>
            </li>
          ))}
        </ul>
      )}
    </Modal>
  );
}
