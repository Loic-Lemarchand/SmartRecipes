// Onglet Communauté (W15), comme l'application : « Rechercher » (catégories, recherche avec filtres,
// « Non vérifiées ») et « Découvrir » (pour vous, populaires, nouvelles), avec l'invitation à vérifier.
// Les auteurs masqués sur ce navigateur sont retirés des listes.
import { useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import {
  type CategoryRow, type CommunityCard, type CommunityError, type DiscoverFeed, feedWithoutBlocked, rowsWithoutBlocked, withoutBlocked,
} from "@shared/community.ts";
import { type DietFlag, DIET_FLAGS } from "@shared/library.ts";
import {
  type CommunityIdea, communityIdeas, communityRequest, communityRow, communityWeekCandidates, likedTitles, needsCommunityPick, type Pick,
  recentTitles,
} from "@shared/tonight.ts";
import {
  browse, CommunityFailure, type CommunityMe, discover, filtersEmpty, me as loadMe, NO_FILTERS, publicImageUrl, search, type SearchFilters,
} from "./communityData.ts";
import { callFunction } from "./data.ts";
import { readBlocked, readCommunityPicks, readDevice, writeBlocked, writeCommunityPicks } from "./local.ts";
import { isoDay, mondayOf } from "./Planning.tsx";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loading, minutes, useShared } from "./ui.tsx";

const QUICK_MINUTES = 30;
const GOOD_STARS = 4;
const TAB_KEY = "faitout.communityTab";

const failure = (e: unknown): CommunityError => (e instanceof CommunityFailure ? e.error : "NETWORK");

export function Community() {
  const { t } = useText();
  const [tab, setTab] = useState<"search" | "discover">(() => (sessionStorage.getItem(TAB_KEY) === "discover" ? "discover" : "search"));
  const [blocked, setBlocked] = useState(readBlocked);
  const choose = (next: "search" | "discover") => {
    setTab(next);
    sessionStorage.setItem(TAB_KEY, next);
  };
  return (
    <div className="stack community">
      <div className="app-head">
        <h1>{t("community.title")}</h1>
        {blocked.size > 0 && (
          <button className="linklike small" type="button" onClick={() => setBlocked(writeBlocked(new Set()))}>
            {t("cm.unblockAll", { n: blocked.size })}
          </button>
        )}
      </div>
      <div className="segmented" role="tablist">
        <button type="button" role="tab" aria-selected={tab === "search"} className={tab === "search" ? "on" : ""} onClick={() => choose("search")}>
          {t("cm.search")}
        </button>
        <button type="button" role="tab" aria-selected={tab === "discover"} className={tab === "discover" ? "on" : ""} onClick={() => choose("discover")}>
          {t("cm.discover")}
        </button>
      </div>
      {tab === "search" ? <SearchPane blocked={blocked} /> : <DiscoverPane blocked={blocked} />}
    </div>
  );
}

function SearchPane({ blocked }: { blocked: Set<string> }) {
  const { t } = useText();
  const { db } = useSession();
  const [typed, setTyped] = useState("");
  const [filters, setFilters] = useState<SearchFilters>(NO_FILTERS);
  const [rows, setRows] = useState<CategoryRow[] | null>(null);
  const [results, setResults] = useState<CommunityCard[] | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<CommunityError | null>(null);
  const [tick, setTick] = useState(0);

  // La recherche part après une courte pause (350 ms, comme l'application).
  useEffect(() => {
    const timer = setTimeout(() => {
      const query = typed.trim() || null;
      setFilters((f) => (f.query === query ? f : { ...f, query }));
    }, 350);
    return () => clearTimeout(timer);
  }, [typed]);

  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError(null);
    const run = filtersEmpty(filters)
      ? browse(db, filters.includeUnverified).then((r) => alive && (setRows(r), setResults(null)))
      : search(db, filters).then((r) => alive && setResults(r));
    run.catch((e) => alive && setError(failure(e))).finally(() => alive && setLoading(false));
    return () => {
      alive = false;
    };
  }, [db, filters, tick]);

  const set = (patch: Partial<SearchFilters>) => setFilters((f) => ({ ...f, ...patch }));
  const clear = () => {
    setTyped("");
    setFilters({ ...NO_FILTERS, includeUnverified: filters.includeUnverified });
  };
  const empty = filtersEmpty(filters);
  const visibleRows = useMemo(() => (rows ? rowsWithoutBlocked(rows, blocked) : null), [rows, blocked]);
  const visibleResults = useMemo(() => (results ? withoutBlocked(results, blocked) : null), [results, blocked]);

  return (
    <>
      <input className="search" type="search" placeholder={t("cm.placeholder")} aria-label={t("cm.search")} value={typed}
        onChange={(e) => setTyped(e.target.value)} />
      <div className="chips" role="group" aria-label={t("cm.search")}>
        {filters.tag && (
          <button type="button" className="chip on" aria-label={t("cm.removeTag", { name: filters.tag })} onClick={() => set({ tag: null })}>
            {filters.tag} ×
          </button>
        )}
        <button type="button" className={filters.maxMinutes !== null ? "chip on" : "chip"} aria-pressed={filters.maxMinutes !== null}
          onClick={() => set({ maxMinutes: filters.maxMinutes === null ? QUICK_MINUTES : null })}>{t("cm.filter.quick")}</button>
        <button type="button" className={filters.difficulty === "EASY" ? "chip on" : "chip"} aria-pressed={filters.difficulty === "EASY"}
          onClick={() => set({ difficulty: filters.difficulty === "EASY" ? null : "EASY" })}>{t("cm.filter.easy")}</button>
        <button type="button" className={filters.minStars !== null ? "chip on" : "chip"} aria-pressed={filters.minStars !== null}
          onClick={() => set({ minStars: filters.minStars === null ? GOOD_STARS : null })}>{t("cm.filter.rating")}</button>
        <button type="button" className={filters.includeUnverified ? "chip on" : "chip"} aria-pressed={filters.includeUnverified}
          onClick={() => set({ includeUnverified: !filters.includeUnverified })}>{t("cm.filter.unverified")}</button>
        {!empty && <button type="button" className="linklike small" onClick={clear}>{t("cm.clear")}</button>}
      </div>
      {error && <ErrorNotice error={error} onRetry={() => setTick((n) => n + 1)} />}
      {!error && loading && !visibleRows && !visibleResults && <Loading />}
      {!error && !empty && visibleResults && (
        visibleResults.length === 0 && !loading
          ? <Empty title={t("cm.emptySearch")} detail={t("cm.emptySearchDetail")} />
          : <CardGrid cards={visibleResults} />
      )}
      {!error && empty && visibleRows && (
        visibleRows.length === 0
          ? <Empty title={t("cm.starting")} detail={t("cm.startingDetail")} />
          : visibleRows.map((row) => (
            <section key={row.key} className="cm-section">
              <div className="cm-section-head">
                <h2>{row.label}</h2>
                <button type="button" className="linklike small" onClick={() => set({ tag: row.tag })}>{t("cm.seeAll")}</button>
              </div>
              <CardGrid cards={row.cards} />
            </section>
          ))
      )}
    </>
  );
}

/** En dessous, la sélection du serveur suffit. */
const MIN_CANDIDATES = 4;

interface AiRows {
  forYou: CommunityIdea[];
  thisWeek: CommunityIdea[];
}

/**
 * « Pour vous » et « Cette semaine » choisis par l'IA (CommunityIdeas de l'application), une fois par semaine,
 * si l'IA avancée est activée ; null : la sélection du serveur.
 */
function useAiRows(blocked: Set<string>): AiRows | null {
  const { db, user } = useSession();
  const { lang } = useText();
  const { library, prefs } = useShared();
  const [rows, setRows] = useState<AiRows | null>(null);
  const ready = library.status === "ready";
  const week = isoDay(mondayOf(new Date()));
  useEffect(() => {
    if (!ready || !readDevice().heavyAi) return;
    let alive = true;
    (async () => {
      const cards = withoutBlocked(await search(db, NO_FILTERS, 100), blocked);
      let saved = readCommunityPicks();
      if (needsCommunityPick(saved, week, user.id, lang, Date.now())) {
        const keep = (picks: Pick[], candidates: CommunityCard[]) => writeCommunityPicks({
          week, user: user.id, locale: lang, at: Date.now(),
          forYou: communityRow(picks, "you", candidates, week), thisWeek: communityRow(picks, "week", candidates, week),
        });
        // Noté avant l'appel : un autre onglet ou un nouveau rendu ne redemande pas.
        saved = keep([], []);
        const { recipes, states } = library.data;
        const own = recipes.map((r) => r.title);
        const household = prefs.diet_flags.filter((f): f is DietFlag => (DIET_FLAGS as readonly string[]).includes(f));
        const candidates = communityWeekCandidates(cards, own, household, week);
        if (candidates.length < MIN_CANDIDATES) return;
        const request = communityRequest(
          candidates, own, likedTitles(recipes, states), recentTitles(recipes, states, Date.now()), week, lang,
        );
        const result = await callFunction<{ picks?: Pick[] }>(db, "suggest", request);
        saved = keep(result?.picks ?? [], candidates);
      }
      if (alive && saved) setRows({ forYou: communityIdeas(saved.forYou, cards), thisWeek: communityIdeas(saved.thisWeek, cards) });
    })().catch(() => {
      // IA indisponible, quota, réseau : la sélection du serveur reste, nouvel essai dans une heure.
    });
    return () => {
      alive = false;
    };
    // deno-lint-ignore react-hooks/exhaustive-deps
  }, [ready, db, user.id, lang, week, blocked]);
  return rows;
}

function DiscoverPane({ blocked }: { blocked: Set<string> }) {
  const { t } = useText();
  const { db } = useSession();
  const [feed, setFeed] = useState<DiscoverFeed | null>(null);
  const ai = useAiRows(blocked);
  const [profile, setProfile] = useState<CommunityMe | null>(null);
  const [error, setError] = useState<CommunityError | null>(null);
  const [tick, setTick] = useState(0);

  useEffect(() => {
    let alive = true;
    setError(null);
    discover(db).then((f) => alive && setFeed(f), (e) => alive && setError(failure(e)));
    loadMe(db).then((m) => alive && setProfile(m), () => undefined);
    return () => {
      alive = false;
    };
  }, [db, tick]);

  if (error) return <ErrorNotice error={error} onRetry={() => setTick((n) => n + 1)} />;
  if (!feed) return <Loading />;
  const visible = feedWithoutBlocked(feed, blocked);
  const plain = (cards: CommunityCard[]) => cards.map((card): { card: CommunityCard; reason?: string } => ({ card }));
  // Choisies par l'IA, sinon la sélection du serveur.
  const sections = [
    ai?.forYou.length
      ? { title: t("cm.forYou"), detail: t("cm.forYouAi"), ideas: ai.forYou }
      : { title: t("cm.forYou"), detail: null, ideas: plain(visible.forYou) },
    ai?.thisWeek.length
      ? { title: t("cm.thisWeek"), detail: t("cm.thisWeekAi"), ideas: ai.thisWeek }
      : { title: t("cm.thisWeek"), detail: null, ideas: plain(visible.popularWeek) },
    { title: t("cm.popularToday"), detail: null, ideas: plain(visible.popularToday) },
    { title: t("cm.newest"), detail: null, ideas: plain(visible.newest) },
  ].filter((s) => s.ideas.length > 0);
  const any = sections.length > 0;
  return (
    <>
      {profile?.can_review && profile.pending_reviews > 0 && (
        <Link className="notice review-invite" to="/app/community/review">
          <strong>{t("cm.review")}</strong> · {t("cm.reviewBanner", { n: profile.pending_reviews })} →
        </Link>
      )}
      {!any && <Empty title={t("cm.discoverEmpty")} detail={t("cm.discoverEmptyDetail")} />}
      {sections.map(({ title, detail, ideas }) => (
        <section key={title} className="cm-section">
          <h2>{title}</h2>
          {detail && <p className="muted small">{detail}</p>}
          <ul className="recipe-grid">
            {ideas.map(({ card, reason }) => <li key={card.variant_id}><PublicCard card={card} reason={reason} /></li>)}
          </ul>
        </section>
      ))}
    </>
  );
}

function CardGrid({ cards }: { cards: CommunityCard[] }) {
  return (
    <ul className="recipe-grid">
      {cards.map((c) => <li key={c.variant_id}><PublicCard card={c} /></li>)}
    </ul>
  );
}

export function PublicCard({ card, reason }: { card: CommunityCard; reason?: string }) {
  const { t, tn, lang } = useText();
  const { db } = useSession();
  const path = card.thumb_path ?? card.image_path;
  const time = minutes(t, card.total_time);
  return (
    <Link to={`/app/community/${card.variant_id}`} className="recipe-card">
      <div className="thumb">{path ? <img src={publicImageUrl(db, path)} alt="" loading="lazy" /> : <span aria-hidden="true">🍲</span>}</div>
      <div className="body">
        <strong>{card.title}</strong>
        {reason && <span className="small">{reason}</span>}
        <span className="muted small">{card.author_pseudo ? t("community.by", { name: `@${card.author_pseudo}` }) : t("cm.authorDeleted")}</span>
        <span className="muted small meta">
          {card.rating_count > 0 && card.rating_avg !== null && (
            <span>★ {card.rating_avg.toLocaleString(lang, { maximumFractionDigits: 1, minimumFractionDigits: 1 })} ({card.rating_count})</span>
          )}
          {time && <span>⏱ {time}</span>}
          {card.variant_count > 1 && <span>{tn("community.variantCount", card.variant_count)}</span>}
        </span>
        <span className="badges">
          {card.official && <span className="tag">{t("community.official")}</span>}
          {!card.verified && <span className="tag">{t("community.unverifiedBadge")}</span>}
        </span>
      </div>
    </Link>
  );
}

function Empty({ title, detail }: { title: string; detail: string }) {
  return (
    <div className="empty-state">
      <h2>{title}</h2>
      <p className="muted">{detail}</p>
    </div>
  );
}

export function ErrorNotice({ error, onRetry }: { error: CommunityError; onRetry?: () => void }) {
  const { t } = useText();
  return (
    <p className="notice">
      {t(`cm.err.${error}`)}{" "}
      {onRetry && <button className="link-btn" type="button" onClick={onRetry}>{t("common.retry")}</button>}
    </p>
  );
}
