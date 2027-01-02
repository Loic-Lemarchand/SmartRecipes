// Onglet Communauté (W15), comme l'application : « Rechercher » (catégories, recherche avec filtres,
// « Non vérifiées ») et « Découvrir » (pour vous, populaires, nouvelles), avec l'invitation à vérifier.
// Les auteurs masqués sur ce navigateur sont retirés des listes.
import { useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import {
  type CategoryRow, type CommunityCard, type CommunityError, type DiscoverFeed, feedWithoutBlocked, rowsWithoutBlocked, withoutBlocked,
} from "@shared/community.ts";
import {
  browse, CommunityFailure, type CommunityMe, discover, filtersEmpty, me as loadMe, NO_FILTERS, publicImageUrl, search, type SearchFilters,
} from "./communityData.ts";
import { readBlocked, writeBlocked } from "./local.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loading, minutes } from "./ui.tsx";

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

function DiscoverPane({ blocked }: { blocked: Set<string> }) {
  const { t } = useText();
  const { db } = useSession();
  const [feed, setFeed] = useState<DiscoverFeed | null>(null);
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
  const sections: [string, CommunityCard[]][] = [
    [t("cm.forYou"), visible.forYou], [t("cm.popularToday"), visible.popularToday],
    [t("cm.thisWeek"), visible.popularWeek], [t("cm.newest"), visible.newest],
  ];
  const any = sections.some(([, cards]) => cards.length > 0);
  return (
    <>
      {profile?.can_review && profile.pending_reviews > 0 && (
        <Link className="notice review-invite" to="/app/community/review">
          <strong>{t("cm.review")}</strong> · {t("cm.reviewBanner", { n: profile.pending_reviews })} →
        </Link>
      )}
      {!any && <Empty title={t("cm.discoverEmpty")} detail={t("cm.discoverEmptyDetail")} />}
      {sections.filter(([, cards]) => cards.length > 0).map(([title, cards]) => (
        <section key={title} className="cm-section">
          <h2>{title}</h2>
          <CardGrid cards={cards} />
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

export function PublicCard({ card }: { card: CommunityCard }) {
  const { t, tn, lang } = useText();
  const { db } = useSession();
  const path = card.thumb_path ?? card.image_path;
  const time = minutes(t, card.total_time);
  return (
    <Link to={`/app/community/${card.variant_id}`} className="recipe-card">
      <div className="thumb">{path ? <img src={publicImageUrl(db, path)} alt="" loading="lazy" /> : <span aria-hidden="true">🍲</span>}</div>
      <div className="body">
        <strong>{card.title}</strong>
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
