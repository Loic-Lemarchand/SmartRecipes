// Morceaux de la fiche d'une recette (W7) : mes notes, coût estimé, photo, photo libre, IA avancée,
// signalement d'un résultat de l'IA, Communauté. Mêmes écrans et mêmes règles que l'application.
import { PublishButton, QuotaLine } from "./Publish.tsx";
import { useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { searchExact, type FreeImage } from "@shared/freephotos.ts";
import { type CostEstimate, type Entry, formatEuro } from "@shared/pricing.ts";
import { collapsedCount, type TagChip } from "@shared/library.ts";
import { weekNutrition } from "@shared/planning.ts";
import { PREMIUM_REQUIRED } from "@shared/premium.ts";
import { cleanNotes, nextRating, NOTES_MAX } from "@shared/share.ts";
import type { Recipe, RecipeState } from "./data.ts";
import {
  type AiReportReason, type FamilyVariant, type ImageCredit, type MyPublication, type Nutrition, type PublishQuota,
  recipeVariants, reportAi, reviewNotes,
} from "./detail.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Modal } from "./ui.tsx";

type T = ReturnType<typeof useText>;

// ---------------------------------------------------------------------------------------------
// Mes notes : note sur 5 (toucher l'étoile choisie la retire) et texte libre

export function PersonalNotesCard({ state, onRate, onSaveNotes }: {
  state: RecipeState | null;
  onRate: (stars: number | null) => void;
  onSaveNotes: (notes: string | null) => void;
}) {
  const { t } = useText();
  const [editing, setEditing] = useState(false);
  const rating = state?.personal_rating ?? null;
  const notes = state?.personal_notes ?? null;
  return (
    <section className="card notes-card">
      <h2>{t("notes.title")}</h2>
      <div className="stars" role="group" aria-label={t("notes.title")}>
        {[1, 2, 3, 4, 5].map((n) => (
          <button key={n} type="button" className={rating !== null && n <= rating ? "star on" : "star"}
            aria-label={t("notes.star", { n })} aria-pressed={rating === n}
            onClick={() => onRate(nextRating(rating, n))}>
            ★
          </button>
        ))}
      </div>
      {notes && <p className="notes-text">{notes}</p>}
      <button className="link-btn" type="button" onClick={() => setEditing(true)}>
        {notes ? t("notes.edit") : t("notes.add")}
      </button>
      {editing && (
        <NotesDialog initial={notes ?? ""} onClose={() => setEditing(false)} onSave={(text) => {
          setEditing(false);
          onSaveNotes(cleanNotes(text));
        }} />
      )}
    </section>
  );
}

function NotesDialog({ initial, onClose, onSave }: { initial: string; onClose: () => void; onSave: (text: string) => void }) {
  const { t } = useText();
  const [text, setText] = useState(initial);
  return (
    <Modal title={t("notes.title")} onClose={onClose}>
      <textarea className="notes-field" rows={7} maxLength={NOTES_MAX} value={text} placeholder={t("notes.hint")}
        aria-label={t("notes.title")} autoFocus onChange={(e) => setText(e.target.value)} />
      <div className="btn-row end">
        <button className="btn ghost small" type="button" onClick={onClose}>{t("common.cancel")}</button>
        <button className="btn primary small" type="button" onClick={() => onSave(text)}>{t("common.save")}</button>
      </div>
    </Modal>
  );
}

// ---------------------------------------------------------------------------------------------
// Coût estimé : ligne sous les ingrédients, détail avec « Je paie plutôt… »

export function costLine(estimate: CostEstimate, { t, tn, lang }: T): string {
  const people = estimate.servings;
  if (!estimate.displayable) {
    return t("price.atLeast", { price: formatEuro(estimate.total, lang) }) + (people ? " · " + tn("price.people", people) : "");
  }
  if (estimate.perServing !== null && people !== null) {
    return t("price.perServing", { price: formatEuro(estimate.perServing, lang) }) + " · " +
      tn("price.forPeople", people, { price: formatEuro(estimate.total, lang) });
  }
  return t("price.total", { price: formatEuro(estimate.total, lang) });
}

function sourceLabel(entry: Entry, { t, lang }: T): string {
  const price = entry.price !== null ? `${formatEuro(entry.price, lang)} / ${t(`price.unit.${entry.basis}`)}` : null;
  return [t(`price.source.${entry.source}`), entry.source !== "USER" ? entry.asOf : null, price].filter(Boolean).join(" · ");
}

export function CostDialog({ estimate, userPrices, onSetPrice, onClose }: {
  estimate: CostEstimate;
  userPrices: Record<string, number>;
  onSetPrice: (key: string, price: number | null) => void;
  onClose: () => void;
}) {
  const text = useText();
  const { t, lang } = text;
  const [editing, setEditing] = useState<Entry | null>(null);
  const unknown = estimate.lines.filter((l) => l.kind === "UNKNOWN").map((l) => l.name);
  return (
    <Modal title={t("price.detailTitle")} onClose={onClose} wide>
      <p className="lead-number">{costLine(estimate, text)}</p>
      <ul className="cost-lines">
        {estimate.lines.map((line, i) => line.kind === "ESTIMATED" && (
          <li key={i}>
            <div>
              <strong>{line.name}</strong>
              <span className="muted small">{sourceLabel(line.entry, text)}</span>
            </div>
            <span className="cost">{formatEuro(line.cost, lang)}</span>
            <button className="link-btn small" type="button" onClick={() => setEditing(line.entry)}>{t("price.iPay")}</button>
          </li>
        ))}
      </ul>
      {unknown.length > 0 && <p className="muted small">{t("price.notEstimated", { names: unknown.join(", ") })}</p>}
      <p className="muted small">{t("price.coverage", { done: estimate.estimated, all: estimate.considered })}</p>
      <p className="muted small">{t("price.disclaimer")}</p>
      {editing && (
        <PriceDialog entry={editing} current={userPrices[editing.key] ?? null} onClose={() => setEditing(null)}
          onSave={(value) => {
            onSetPrice(editing.key, value);
            setEditing(null);
          }} />
      )}
    </Modal>
  );
}

function PriceDialog({ entry, current, onSave, onClose }: {
  entry: Entry;
  current: number | null;
  onSave: (value: number | null) => void;
  onClose: () => void;
}) {
  const { t, lang } = useText();
  const [text, setText] = useState(current !== null ? String(current).replace(".", lang === "fr" ? "," : ".") : "");
  const value = Number(text.replace(",", ".").trim());
  const valid = text.trim() !== "" && Number.isFinite(value) && value > 0 && value < 10_000;
  const unit = t(`price.unit.${entry.basis}`);
  return (
    <Modal title={t("price.dialogTitle", { name: entry.key })} onClose={onClose}>
      <label>
        {t("price.dialogHint", { unit })}
        <input inputMode="decimal" value={text} autoFocus onChange={(e) => setText(e.target.value)} />
      </label>
      {entry.price !== null && entry.source !== "USER" && (
        <p className="muted small">{t("price.dialogAverage", { price: formatEuro(entry.price, lang), unit })}</p>
      )}
      <div className="btn-row end">
        {current !== null
          ? <button className="btn ghost small" type="button" onClick={() => onSave(null)}>{t("price.reset")}</button>
          : <button className="btn ghost small" type="button" onClick={onClose}>{t("common.cancel")}</button>}
        <button className="btn primary small" type="button" disabled={!valid} onClick={() => onSave(value)}>{t("common.save")}</button>
      </div>
    </Modal>
  );
}

// ---------------------------------------------------------------------------------------------
// Photo : choisir une image, photo libre, illustration par l'IA, retirer

export function PhotoDialog({ hasPhoto, heavyAi, onPick, onFree, onIllustrate, onRemove, onClose }: {
  hasPhoto: boolean;
  heavyAi: boolean;
  onPick: (file: File) => void;
  onFree: () => void;
  onIllustrate: () => void;
  onRemove: () => void;
  onClose: () => void;
}) {
  const { t } = useText();
  return (
    <Modal title={t("photo.title")} onClose={onClose}>
      <ul className="menu-list">
        <li>
          <label className="menu-item">
            <input type="file" accept="image/*" className="visually-hidden" onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) onPick(file);
            }} />
            <strong>{t("photo.pick")}</strong>
            <span className="muted small">{t("photo.pickDetail")}</span>
          </label>
        </li>
        <li>
          <button className="menu-item" type="button" onClick={onFree}>
            <strong>{t("photo.free")}</strong>
            <span className="muted small">{t("photo.freeDetail")}</span>
          </button>
        </li>
        {heavyAi && (
          <li>
            <button className="menu-item" type="button" onClick={onIllustrate}>
              <strong>✨ {t("photo.illustrate")}</strong>
              <span className="muted small">{t("photo.illustrateDetail")}</span>
            </button>
          </li>
        )}
        {hasPhoto && (
          <li>
            <button className="menu-item danger" type="button" onClick={onRemove}>
              <strong>{t("photo.remove")}</strong>
            </button>
          </li>
        )}
      </ul>
    </Modal>
  );
}

type FreeState =
  | { status: "loading"; query: string }
  | { status: "failed"; query: string }
  | { status: "ready"; query: string; images: FreeImage[]; page: number; loadingMore: boolean; end: boolean };

/** Choix d'une photo libre : le titre tel quel à l'ouverture, modifiable ; jamais reformulé. */
export function FreeImageDialog({ title, language, onPick, onClose }: {
  title: string;
  language: string;
  onPick: (image: FreeImage) => void;
  onClose: () => void;
}) {
  const { t } = useText();
  const [field, setField] = useState(title.trim());
  const [state, setState] = useState<FreeState>({ status: "loading", query: title.trim() });
  const [chosen, setChosen] = useState<FreeImage | null>(null);

  const run = (query: string) => {
    if (!query.trim()) return;
    setChosen(null);
    setState({ status: "loading", query });
  };

  useEffect(() => {
    if (state.status !== "loading") return;
    let alive = true;
    searchExact(fetch.bind(window), state.query, language).then(
      (images) => alive && setState({ status: "ready", query: state.query, images, page: 1, loadingMore: false, end: false }),
      () => alive && setState({ status: "failed", query: state.query }),
    );
    return () => {
      alive = false;
    };
  }, [state, language]);

  const more = async () => {
    if (state.status !== "ready" || state.loadingMore || state.end) return;
    setState({ ...state, loadingMore: true });
    const next = await searchExact(fetch.bind(window), state.query, language, state.page + 1).catch(() => []);
    const known = new Set(state.images.map((i) => i.id));
    const added = next.filter((i) => !known.has(i.id));
    setState({ ...state, images: [...state.images, ...added], page: state.page + 1, loadingMore: false, end: added.length === 0 });
  };

  return (
    <Modal title={t("photo.free")} onClose={onClose} wide>
      <p className="muted small">{t("free.subtitle")}</p>
      <form className="inline-form tight" onSubmit={(e) => {
        e.preventDefault();
        run(field.trim());
      }}>
        <input type="search" value={field} aria-label={t("free.searchLabel")} placeholder={t("free.searchLabel")}
          onChange={(e) => setField(e.target.value)} />
        <button className="btn ghost small" type="submit">{t("common.search")}</button>
      </form>
      {state.status === "loading" && <p className="muted" role="status">{t("common.loading")}</p>}
      {state.status === "failed" && (
        <p className="notice">{t("free.failed")} <button className="link-btn" type="button" onClick={() => run(state.query)}>{t("common.retry")}</button></p>
      )}
      {state.status === "ready" && state.images.length === 0 && <p className="muted">{t("free.none", { q: state.query })}</p>}
      {state.status === "ready" && state.images.length > 0 && (
        <>
          <ul className="free-grid">
            {state.images.map((image) => (
              <li key={image.id}>
                <button type="button" className={chosen?.id === image.id ? "free-image on" : "free-image"}
                  aria-pressed={chosen?.id === image.id} onClick={() => setChosen(image)}>
                  <img src={image.thumbnail} alt={image.title ?? ""} loading="lazy" referrerPolicy="no-referrer" />
                  <span className="small muted">
                    {image.license === "cc0" || image.license === "pdm" ? t("free.publicDomain") : image.license}
                    {image.creator ? ` · ${t("free.by", { who: image.creator })}` : ""}
                  </span>
                </button>
              </li>
            ))}
          </ul>
          {!state.end && (
            <button className="btn ghost small" type="button" disabled={state.loadingMore} onClick={more}>{t("free.more")}</button>
          )}
        </>
      )}
      <div className="btn-row end">
        <button className="btn ghost small" type="button" onClick={onClose}>{t("common.cancel")}</button>
        <button className="btn primary small" type="button" disabled={!chosen} onClick={() => chosen && onPick(chosen)}>
          {t("photo.free")}
        </button>
      </div>
    </Modal>
  );
}

/** « Photo : auteur · licence (Openverse / Wikimedia Commons) », comme l'application. */
export function creditText(credit: ImageCredit, t: T["t"]): string {
  const who = credit.author?.trim() || t("photo.creditUnknown");
  const licence = credit.license?.trim() ? credit.license.trim().toUpperCase() : null;
  const source = credit.url?.includes("wikimedia.org") ? "Wikimedia Commons" : "Openverse";
  return t("photo.credit", { who: licence ? `${who} · ${licence}` : who, source });
}

// ---------------------------------------------------------------------------------------------
// IA avancée : nutrition par personne, étiquettes proposées

export type NutritionUi = { status: "idle" } | { status: "loading" } | { status: "ready"; value: Nutrition } | { status: "failed"; message: string };

/** Étiquettes repliées après quelques puces, proposition de l'IA à la suite (RecipeTags.kt). */
export function RecipeTags({ chips, suggesting, onSuggest }: {
  chips: TagChip[];
  suggesting: boolean;
  /** Absent sans l'IA avancée. */
  onSuggest?: () => void;
}) {
  const { t, tn } = useText();
  const [expanded, setExpanded] = useState(false);
  if (chips.length === 0 && !onSuggest) return null;
  const collapsed = collapsedCount(chips.length);
  const hidden = chips.length - collapsed;
  return (
    <div className="chips recipe-tags">
      {chips.slice(0, expanded ? chips.length : collapsed).map((c) => c.diet
        ? <span key={`d:${c.text}`} className="chip diet">{c.text}</span>
        : <Link key={c.text} className="chip" to={`/app/recipes?tag=${encodeURIComponent(c.text)}`}>{c.text}</Link>)}
      {hidden > 0 && (
        <button className="chip more" type="button" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}
          aria-label={expanded ? undefined : tn("tags.moreDetail", hidden)}>
          {expanded ? t("tags.less") : `+${hidden}`}
        </button>
      )}
      {onSuggest && (suggesting || expanded || chips.length < 3) && (
        <button className="chip suggest" type="button" disabled={suggesting} onClick={onSuggest}>
          ✨ {t(suggesting ? "tags.searching" : chips.length === 0 ? "tags.suggest" : "tags.complete")}
        </button>
      )}
    </div>
  );
}

/** Nutrition par personne, sous les ingrédients et leur prix (NutritionCard.kt). */
export function NutritionCard({ nutrition, onEstimate }: {
  nutrition: NutritionUi;
  /** Absent sans l'IA avancée : seule une estimation déjà faite est montrée. */
  onEstimate?: () => void;
}) {
  const { t, tn } = useText();
  if (nutrition.status !== "ready") {
    if (!onEstimate) return null;
    if (nutrition.status === "failed") {
      return (
        <section className="card nutrition">
          <p className="danger-text">{nutrition.message}</p>
          <button className="link-btn" type="button" onClick={onEstimate}>{t("common.retry")}</button>
        </section>
      );
    }
    const loading = nutrition.status === "loading";
    return (
      <button className="card nutrition estimate" type="button" disabled={loading} onClick={onEstimate}>
        <span>
          <strong>{t(loading ? "ai.nutritionLoading" : "ai.nutritionEstimate")}</strong>
          <span className="muted small">{t("ai.nutritionEstimateDetail")}</span>
        </span>
        <span aria-hidden="true">✨</span>
      </button>
    );
  }
  const n = nutrition.value;
  const shares = weekNutrition([n])!;
  const macros = [
    { key: "protein", label: t("nutrition.protein"), grams: n.protein_g, pct: shares.proteinPct },
    { key: "carbs", label: t("nutrition.carbs"), grams: n.carbs_g, pct: shares.carbsPct },
    { key: "fat", label: t("nutrition.fat"), grams: n.fat_g, pct: shares.fatPct },
  ];
  // La remarque de l'IA dit déjà ce qui est incertain : le texte général ne sert qu'à défaut.
  const doubt = n.note ?? (n.confidence < 0.5 ? t("ai.nutritionRough") : null);
  return (
    <section className="card nutrition">
      <h3>{t("ai.nutrition")}</h3>
      <p className="kcal"><strong>{n.kcal}</strong> {t("ai.kcal")} {t("ai.perPerson")}</p>
      {macros.some((m) => m.pct > 0) && (
        <div className="energy" aria-hidden="true">
          {macros.filter((m) => m.pct > 0).map((m) => <span key={m.key} className={m.key} style={{ flexGrow: m.pct }} />)}
        </div>
      )}
      <dl className="macros">
        {macros.map((m) => (
          <div key={m.key}>
            <dt><span className={`dot ${m.key}`} aria-hidden="true" />{m.label}</dt>
            <dd>{m.grams} g · {m.pct} %</dd>
          </div>
        ))}
      </dl>
      {n.fiber_g > 0 && <p className="small">{t("ai.fiber", { n: n.fiber_g })}</p>}
      {doubt && <p className="small">{doubt}</p>}
      <p className="small">{tn("ai.nutritionBasis", n.servings)}</p>
    </section>
  );
}

/** Message d'une erreur de `recipe-ai` (AiMessages de l'application). */
export function aiError(code: string, t: T["t"]): string {
  if (code === "QUOTA_EXCEEDED" || code === "RATE_LIMITED") return t("ai.errorQuota");
  if (code === PREMIUM_REQUIRED) return t("ai.errorPremium");
  if (code === "ACCOUNT_REQUIRED" || code === "HTTP_403") return t("ai.errorAccount");
  if (code === "NETWORK") return t("ai.errorNetwork");
  if (code.startsWith("AI_") || code === "HTTP_503" || code === "HTTP_502") return t("ai.errorUnavailable");
  return t("ai.errorGeneric");
}

// ---------------------------------------------------------------------------------------------
// Signaler un résultat de l'IA

export function ReportAiButton({ kind, recipe, excerpt: given, onDone }: {
  kind: "ILLUSTRATION" | "RECIPE" | "ANSWER";
  recipe: Recipe;
  /** Texte signalé (réponse de l'assistant) ; sinon le titre ou la recette. */
  excerpt?: string;
  onDone: (message: string) => void;
}) {
  const { t } = useText();
  const { db } = useSession();
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState<AiReportReason>("WRONG");
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const excerpt = given ?? (kind === "ILLUSTRATION"
    ? recipe.title
    : [recipe.title, ...recipe.ingredients.map((i) => i.name), ...recipe.steps.map((s) => s.text)].join("\n"));
  const send = async () => {
    setBusy(true);
    try {
      await reportAi(db, kind, reason, recipe.id, excerpt, note);
      onDone(t("ai.reportSent"));
      setOpen(false);
    } catch {
      onDone(t("ai.reportFailed"));
    }
    setBusy(false);
  };
  return (
    <>
      <button className="link-btn small" type="button" onClick={() => setOpen(true)}>{t("ai.report")}</button>
      {open && (
        <Modal title={t("ai.reportTitle")} onClose={() => setOpen(false)}>
          <fieldset className="radios">
            {(["OFFENSIVE", "DANGEROUS", "WRONG", "OTHER"] as const).map((r) => (
              <label key={r} className="radio">
                <input type="radio" name="reason" checked={reason === r} onChange={() => setReason(r)} />
                {t(`ai.report.${r}`)}
              </label>
            ))}
          </fieldset>
          <label>
            {t("ai.reportNote")}
            <input value={note} maxLength={500} onChange={(e) => setNote(e.target.value)} />
          </label>
          <div className="btn-row end">
            <button className="btn ghost small" type="button" onClick={() => setOpen(false)}>{t("common.cancel")}</button>
            <button className="btn primary small" type="button" disabled={busy} onClick={send}>{t("ai.reportSend")}</button>
          </div>
        </Modal>
      )}
    </>
  );
}

// ---------------------------------------------------------------------------------------------
// Communauté : état de la publication et variantes du plat

export type CommunityUi =
  | { status: "loading" }
  | { status: "unavailable" }
  | { status: "ready"; publication: MyPublication | null; quota: PublishQuota | null };

function statusText(p: MyPublication, { t, tn }: T): string {
  const approvals = tn("community.approvals", p.approve_count);
  if (p.hidden) return t("community.status.hidden");
  switch (p.latest_status) {
    case "VERIFIED": return t("community.status.verified");
    case "UNVERIFIED":
      return p.current_number !== null
        ? t("community.status.versionChecking", { n: p.latest_number, approvals })
        : t("community.status.pending", { approvals });
    case "AI_REJECTED": return t("community.status.aiRejected");
    case "REJECTED": return t("community.status.rejected");
    case "AI_REVIEW": return t("community.status.aiReview");
    case "HIDDEN": return t("community.status.hidden");
    default: return t("community.status.published");
  }
}

function statusDetail(p: MyPublication, { t }: T): string | null {
  if (p.hidden) return t("community.detail.hidden");
  if (p.latest_status === "AI_REJECTED") {
    return p.current_number !== null ? t("community.detail.aiRejectedVisible", { n: p.current_number }) : t("community.detail.aiRejected");
  }
  if (p.latest_status === "REJECTED") return t("community.detail.rejected");
  if (p.latest_status === "UNVERIFIED" && p.current_number !== null) return t("community.detail.versionVisible", { n: p.current_number });
  if (p.latest_status === "UNVERIFIED") return t("community.detail.unverified");
  return null;
}

export function CommunityCard({ ui, recipe, onRetry, onMessage }: {
  ui: CommunityUi;
  recipe: Recipe;
  onRetry: () => void;
  onMessage: (text: string) => void;
}) {
  const text = useText();
  const { t, tn, lang } = text;
  const [variants, setVariants] = useState(false);
  const p = ui.status === "ready" ? ui.publication : null;
  const rejected = p?.latest_status === "AI_REJECTED" || p?.latest_status === "REJECTED";
  const outdated = p !== null && new Date(recipe.updated_at) > new Date(p.latest_source_updated_at ?? p.latest_submitted_at);
  const notes = p ? reviewNotes(p.latest_ai_reasons) : [];
  const dot = !p ? "" : p.hidden || rejected ? "bad" : p.latest_status === "VERIFIED" ? "good" : "wait";
  return (
    <section className="card community-card">
      <h2>{t("community.title")}</h2>
      {ui.status === "loading" && <p className="muted" role="status">{t("common.loading")}</p>}
      {ui.status === "unavailable" && (
        <p className="muted small">
          {t("community.unavailable")} <button className="link-btn" type="button" onClick={onRetry}>{t("common.retry")}</button>
        </p>
      )}
      {ui.status === "ready" && !p && (
        <>
          <p className="muted small">{t("community.explain")}</p>
          <QuotaLine quota={ui.quota} />
          <div className="btn-row">
            <PublishButton recipeId={recipe.id} updatedAt={recipe.updated_at} quota={ui.quota} label="cm.publish"
              onPublished={onRetry} onMessage={onMessage} />
          </div>
        </>
      )}
      {p && (
        <>
          <p className="status-line"><span className={`dot ${dot}`} aria-hidden="true" /> <strong>{statusText(p, text)}</strong></p>
          {statusDetail(p, text) && <p className="muted small">{statusDetail(p, text)}</p>}
          <p className="muted small">
            {t("community.dish", { name: p.family_title })} · {tn("community.variantCount", p.variant_count)}
            {p.rating_count > 0 && p.rating_avg !== null
              ? ` · ★ ${p.rating_avg.toLocaleString(lang, { maximumFractionDigits: 1, minimumFractionDigits: 1 })} (${p.rating_count})`
              : ""}
          </p>
          {notes.length > 0 && (
            <div>
              <p className={rejected ? "small danger-text" : "small muted"}>{rejected ? t("community.toFix") : t("community.suggestions")}</p>
              <ul className="small">{notes.map((n, i) => <li key={i}>{n}</li>)}</ul>
            </div>
          )}
          {(outdated || rejected) && !p.hidden && ui.status === "ready" && (
            <>
              {outdated && <p className="muted small">{t("community.detail.outdated")}</p>}
              <QuotaLine quota={ui.quota} />
              <div className="btn-row">
                <PublishButton recipeId={recipe.id} updatedAt={recipe.updated_at} quota={ui.quota}
                  label={rejected && !outdated ? "cm.publishResend" : "cm.publishUpdate"} onPublished={onRetry} onMessage={onMessage} />
              </div>
            </>
          )}
        </>
      )}
      {ui.status === "ready" && (
        <button className="link-btn" type="button" onClick={() => setVariants(true)}>{t("community.variants")}</button>
      )}
      {variants && <VariantsDialog recipe={recipe} fallbackTitle={p?.family_title ?? null} onClose={() => setVariants(false)} />}
    </section>
  );
}

function VariantsDialog({ recipe, fallbackTitle, onClose }: { recipe: Recipe; fallbackTitle: string | null; onClose: () => void }) {
  const { t, lang } = useText();
  const { db } = useSession();
  const [list, setList] = useState<FamilyVariant[] | null | "failed">(null);
  useEffect(() => {
    let alive = true;
    recipeVariants(db, recipe.id, recipe.title).then((v) => alive && setList(v), () => alive && setList("failed"));
    return () => {
      alive = false;
    };
  }, [db, recipe.id, recipe.title]);
  const ready = Array.isArray(list) ? list : [];
  const same = useMemo(() => ready.filter((v) => v.match_kind !== "related"), [ready]);
  const related = useMemo(() => ready.filter((v) => v.match_kind === "related"), [ready]);
  const family = same[0]?.family_title ?? fallbackTitle;
  const row = (v: FamilyVariant, showFamily: boolean) => (
    <li key={(showFamily ? "r_" : "") + v.variant_id}>
      <strong>{v.title}</strong>
      <span className="muted small">
        {[
          showFamily ? v.family_title : "",
          v.is_mine ? t("community.byYou") : v.author_pseudo ? t("community.by", { name: v.author_pseudo }) : "",
          v.rating_count > 0 && v.rating_avg !== null ? `★ ${v.rating_avg.toLocaleString(lang, { maximumFractionDigits: 1 })} (${v.rating_count})` : "",
        ].filter(Boolean).join(" · ")}
      </span>
      <span className="badges">
        {v.is_official && <span className="tag">{t("community.official")}</span>}
        <span className="tag">{v.public_state === "VERIFIED" ? t("community.verified") : t("community.unverifiedBadge")}</span>
      </span>
    </li>
  );
  return (
    <Modal title={family ? t("community.variantsOf", { name: family }) : t("community.variants")} onClose={onClose}>
      {list === null && <p className="muted" role="status">{t("common.loading")}</p>}
      {list === "failed" && <p className="notice">{t("community.unavailable")}</p>}
      {Array.isArray(list) && same.length === 0 && <p className="muted">{t("community.variantsNone")}</p>}
      {same.length > 0 && <ul className="variant-list">{same.map((v) => row(v, false))}</ul>}
      {related.length > 0 && (
        <>
          <h3>{t("community.variantsRelated")}</h3>
          <ul className="variant-list">{related.map((v) => row(v, true))}</ul>
        </>
      )}
    </Modal>
  );
}
