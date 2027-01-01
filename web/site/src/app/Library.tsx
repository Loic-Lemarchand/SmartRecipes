// Mes recettes : même bibliothèque que l'application (LibraryScreen) — recherche dans le titre, les
// étiquettes et les ingrédients, étiquettes combinées, « Pour mon foyer », tri, grille ou liste,
// « Ce soir ? », collection depuis le filtre, sélection (supprimer, exporter), étiquetage par l'IA.
import { useCallback, useEffect, useMemo, useState, type FormEvent } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { MAX_RECIPES } from "@shared/archive.ts";
import {
  cookAgain, DIET_FLAGS, dietConflicts, haystack, matchesTags, matchesWords, pinnedBoard, searchWords, sortRecipes, tagCounts,
  tagKey, tagsByFrequency, tonightCandidates, totalMinutes, type CookAgainSuggestion, type DietFlag, type SortOrder,
} from "@shared/library.ts";
import { withoutBlocked } from "@shared/community.ts";
import {
  communityCandidates, MIN_IDEAS, needsPick, savedIdeas, type SavedTonight, type TonightIdea, tonightIdeas, tonightRequest,
} from "@shared/tonight.ts";
import { NO_FILTERS, publicImageUrl, search } from "./communityData.ts";
import {
  callFunction, createCollectionWithRecipes, deleteRecipes, enrichRecipe, exportRecipes, signedUrls, type LibraryRecipe, type RecipeState,
} from "./data.ts";
import { patchRecipeState } from "./detail.ts";
import { readBlocked, readDevice, readTonight, writeDevice, writeTonight } from "./local.ts";
import { PinnedBoard } from "./Pinned.tsx";
import { useSession } from "./session.tsx";
import { CuissonList } from "./cuissons.tsx";
import { useText } from "./text.ts";
import { Loaded, minutes, Modal, Toast, useProgressive, useShared, type ToastMessage } from "./ui.tsx";

const QUICK_TAGS = 12;
/** Plats récents signalés à l'IA, pour varier. */
const RECENT_MS = 7 * 86_400_000;
const SORTS: SortOrder[] = ["RECENT", "ALPHABETICAL", "MOST_COOKED", "FASTEST"];

function localDay(d = new Date()): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

/** Adresses signées des vignettes affichées, demandées par lots. */
function usePhotos(paths: (string | null)[]) {
  const { db } = useSession();
  const [photos, setPhotos] = useState<Record<string, string>>({});
  const missing = paths.filter((p): p is string => !!p && !(p in photos));
  const key = [...new Set(missing)].join("|");
  useEffect(() => {
    if (!key) return;
    let alive = true;
    const wanted = key.split("|");
    signedUrls(db, wanted).then((urls) => {
      if (!alive) return;
      // Chemin sans adresse : noté vide pour ne pas le redemander.
      setPhotos((p) => ({ ...p, ...Object.fromEntries(wanted.map((w) => [w, urls[w] ?? ""])) }));
    });
    return () => {
      alive = false;
    };
  }, [db, key]);
  return photos;
}

function Thumb({ url }: { url: string | undefined }) {
  return <div className="thumb">{url ? <img src={url} alt="" loading="lazy" /> : <span aria-hidden="true">🍲</span>}</div>;
}

/**
 * « Ce soir ? » (TonightIdeas de l'application) : ce que l'IA a choisi aujourd'hui dans la bibliothèque et la
 * Communauté, sinon les règles seules. L'IA est demandée une fois par jour, si l'IA avancée est activée.
 */
function useTonight(ready: boolean, all: LibraryRecipe[], others: LibraryRecipe[], states: RecipeState[], household: DietFlag[]) {
  const { db, user } = useSession();
  const { lang } = useText();
  const [saved, setSaved] = useState<SavedTonight | null>(readTonight);
  const day = localDay();
  const diets = household.join();
  const { candidates, rules } = useMemo(() => ({
    candidates: tonightCandidates(others, states, Date.now(), day, household),
    rules: cookAgain(others, states, Date.now(), day, 6, household),
  }), [others, states, day, diets]);

  useEffect(() => {
    if (!ready || all.length === 0 || !readDevice().heavyAi || !needsPick(readTonight(), day, user.id, lang, Date.now())) return;
    const keep = (ideas: SavedTonight["ideas"]) => writeTonight({ day, user: user.id, locale: lang, at: Date.now(), ideas });
    // Noté avant l'appel : un autre onglet ou un nouveau rendu ne redemande pas.
    keep([]);
    (async () => {
      const blocked = readBlocked();
      const cards = await search(db, NO_FILTERS, 100).then((c) => withoutBlocked(c, blocked)).catch(() => []);
      const community = communityCandidates(cards, all.map((r) => r.title), household, day);
      if (candidates.length + community.length < MIN_IDEAS) return;
      const cooked = new Map(states.map((s) => [s.recipe_id, s.last_cooked_at]));
      const recent = all.filter((r) => Date.now() - Date.parse(cooked.get(r.id) ?? "") < RECENT_MS).map((r) => r.title);
      const ratings = new Map(states.map((s) => [s.recipe_id, s.personal_rating]));
      const result = await callFunction<{ picks?: { ref: string; reason: string }[] }>(
        db, "tonight", tonightRequest(day, candidates, ratings, community, recent, lang, totalMinutes),
      );
      setSaved(keep(savedIdeas(result?.picks ?? [], candidates, community)));
    })().catch(() => {
      // IA indisponible, quota, réseau : les règles suffisent, nouvel essai dans une heure.
    });
    // deno-lint-ignore react-hooks/exhaustive-deps
  }, [ready, day, user.id, lang]);

  return useMemo(
    () => tonightIdeas(saved, day, user.id, candidates, rules, all.map((r) => r.title), household),
    [saved, day, user.id, candidates, rules, all, diets],
  );
}

export function RecipeList() {
  const { t, tn, lang } = useText();
  const { db, user } = useSession();
  const { library, reloadRecipes, prefs } = useShared();
  const [params, setParams] = useSearchParams();
  const [device, setDevice] = useState(readDevice);
  const [query, setQuery] = useState("");
  const [selectedTags, setSelectedTags] = useState<Set<string>>(() => {
    const tag = params.get("tag");
    return tag ? new Set([tagKey(tag)]) : new Set();
  });
  const [selecting, setSelecting] = useState(false);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [filtersOpen, setFiltersOpen] = useState(false);
  const [naming, setNaming] = useState(false);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [busy, setBusy] = useState<"delete" | "export" | null>(null);
  const [tagging, setTagging] = useState<{ done: number; total: number } | null>(null);
  const [toast, setToast] = useState<ToastMessage | null>(null);
  const clearToast = useCallback(() => setToast(null), []);

  // Lien « recette › étiquette » : /app/recipes?tag=… filtre sur cette étiquette.
  useEffect(() => {
    const tag = params.get("tag");
    if (!tag) return;
    setSelectedTags(new Set([tagKey(tag)]));
    setParams({}, { replace: true });
  }, [params, setParams]);

  const settings = (patch: Partial<typeof device>) => setDevice(writeDevice(patch));
  const all = library.status === "ready" ? library.data.recipes : [];
  const states = library.status === "ready" ? library.data.states : [];
  const householdDiets = prefs.diet_flags.filter((f): f is DietFlag => (DIET_FLAGS as readonly string[]).includes(f));

  // Préparé une fois par changement de bibliothèque : texte de recherche et régimes contredits.
  const prepared = useMemo(() => {
    const haystacks = new Map(all.map((r) => [r.id, haystack(r)]));
    const contradicted = new Map(all.map((r) => [r.id, dietConflicts(r.ingredientNames, [...DIET_FLAGS])]));
    return { haystacks, contradicted, tags: tagCounts(all), untagged: all.filter((r) => r.tags.length === 0) };
  }, [all]);

  const householdOnly = device.householdOnly && householdDiets.length > 0;
  const fits = (r: LibraryRecipe) =>
    !householdOnly || !(prepared.contradicted.get(r.id) ?? []).some((f) => householdDiets.includes(f));
  const words = searchWords(query);
  const visible = useMemo(
    () => sortRecipes(
      all.filter((r) => matchesTags(r.tags, selectedTags) && matchesWords(prepared.haystacks.get(r.id) ?? "", words) && fits(r)),
      device.sort,
    ),
    // deno-lint-ignore react-hooks/exhaustive-deps
    [all, prepared, selectedTags, query, device.sort, householdOnly, householdDiets.join()],
  );
  const hiddenForHousehold = householdOnly ? all.filter((r) => !fits(r)).length : 0;
  const browsing = !selecting && !query.trim() && selectedTags.size === 0;
  const board = useMemo(() => pinnedBoard(all, states), [all, states]);
  // Épinglées : déjà dans « À faire », juste au-dessus (copies du même plat comprises).
  const others = useMemo(() => {
    const pinned = new Set(board.map((r) => tagKey(r.title)));
    return all.filter((r) => !pinned.has(tagKey(r.title)));
  }, [all, board]);
  const tonight = useTonight(library.status === "ready", all, others, states, householdDiets);
  const ideas = browsing ? tonight : [];

  /** Épingle (date) ou désépingle (null) ; renvoie faux si l'écriture a échoué. */
  async function setPinned(ids: string[], at: string | null): Promise<boolean> {
    try {
      await Promise.all(ids.map((id) => patchRecipeState(db, user.id, id, { pinned_at: at })));
      return true;
    } catch {
      setToast({ text: t("common.saveFailed") });
      return false;
    } finally {
      reloadRecipes();
    }
  }

  async function unpin(recipe: LibraryRecipe) {
    const before = states.find((s) => s.recipe_id === recipe.id)?.pinned_at ?? new Date().toISOString();
    if (!await setPinned([recipe.id], null)) return;
    setToast({
      text: t("pinned.unpinned", { title: recipe.title }),
      action: {
        label: t("pinned.undo"),
        run: () => {
          setToast(null);
          void setPinned([recipe.id], before);
        },
      },
    });
  }

  async function pinSelected() {
    const ids = [...selected];
    const missing = ids.filter((id) => !board.some((r) => r.id === id));
    exitSelection();
    if (await setPinned(missing, new Date().toISOString())) setToast({ text: tn("pinned.added", ids.length) });
  }

  const [shown, sentinel] = useProgressive(visible.length);
  const rendered = visible.slice(0, shown);
  const photos = usePhotos([
    ...rendered.map((r) => r.thumb_path ?? r.image_path),
    ...ideas.map((i) => i.suggestion ? i.suggestion.recipe.thumb_path ?? i.suggestion.recipe.image_path : null),
    ...board.map((r) => r.thumb_path ?? r.image_path),
  ]);

  const isSelected = (tag: string) => selectedTags.has(tagKey(tag));
  const toggleTag = (tag: string) => setSelectedTags((s) => {
    const next = new Set(s);
    const k = tagKey(tag);
    if (next.has(k)) next.delete(k);
    else next.add(k);
    return next;
  });
  const quickTags = [...prepared.tags].sort((a, b) => Number(isSelected(b.tag)) - Number(isSelected(a.tag))).slice(0, QUICK_TAGS);
  const visibleIds = visible.map((r) => r.id);
  const allSelected = visibleIds.length > 0 && visibleIds.every((id) => selected.has(id));

  const exitSelection = () => {
    setSelecting(false);
    setSelected(new Set());
  };
  useEffect(() => {
    if (!selecting) return;
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && !confirmDelete && exitSelection();
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [selecting, confirmDelete]);

  const toggle = (id: string) => setSelected((s) => {
    const next = new Set(s);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    return next;
  });

  async function removeSelected() {
    const ids = visibleIds.filter((id) => selected.has(id));
    setBusy("delete");
    try {
      await deleteRecipes(db, ids);
      setToast({ text: tn("select.deleted", ids.length) });
      exitSelection();
      reloadRecipes();
    } catch {
      setToast({ text: t("common.saveFailed") });
    } finally {
      setBusy(null);
      setConfirmDelete(false);
    }
  }

  async function exportSelected() {
    // Dans l'ordre d'affichage, comme l'application.
    const ids = visibleIds.filter((id) => selected.has(id));
    if (ids.length > MAX_RECIPES) {
      setToast({ text: t("select.exportMax", { n: MAX_RECIPES }) });
      return;
    }
    setBusy("export");
    try {
      const file = await exportRecipes(db, ids, lang);
      const url = URL.createObjectURL(file.blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = file.name;
      document.body.append(a);
      a.click();
      a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 60_000);
      setToast({ text: file.missingPhotos > 0 ? t("select.missingPhotos", { n: file.missingPhotos }) : t("select.exported") });
      exitSelection();
    } catch {
      setToast({ text: t("select.exportFailed") });
    } finally {
      setBusy(null);
    }
  }

  async function tagUntagged() {
    if (tagging) return;
    const untagged = prepared.untagged;
    if (untagged.length === 0) return;
    const tagLists = all.map((r) => r.tags);
    setTagging({ done: 0, total: untagged.length });
    for (const [index, recipe] of untagged.entries()) {
      try {
        const tags = (await enrichRecipe(db, recipe.id, tagsByFrequency(tagLists), lang))?.after.tags ?? [];
        tagLists.push(tags);
      } catch {
        // Quota ou IA indisponible : on s'arrête, les recettes restantes gardent leur état.
        setToast({ text: t("recipes.tagStopped") });
        break;
      }
      setTagging({ done: index + 1, total: untagged.length });
    }
    setTagging(null);
    reloadRecipes();
  }

  async function createFromFilter(name: string) {
    setNaming(false);
    try {
      const done = await createCollectionWithRecipes(db, user.id, name, visibleIds);
      if (!done) return;
      setToast({
        text: tn("recipes.fromTagsDone", done.count, { name: done.name }),
        action: { label: t("recipes.open"), to: `/app/collections/${done.id}` },
      });
    } catch {
      setToast({ text: t("common.saveFailed") });
    }
  }

  const collectionName = prepared.tags.filter((x) => isSelected(x.tag)).map((x) => x.tag).join(" · ");

  return (
    <div className={selecting ? "library selecting" : "library"}>
      {selecting
        ? (
          <div className="app-head selection-head">
            <div>
              <p className="muted">{selected.size === 0 ? t("select.hint") : tn("select.count", selected.size)}</p>
              <h1>{t("recipes.title")}</h1>
            </div>
            <div className="btn-row">
              <button className="btn ghost small" type="button" onClick={() => setSelected(allSelected ? new Set() : new Set(visibleIds))}>
                {allSelected ? t("select.none") : t("select.all")}
              </button>
              <button className="btn ghost small" type="button" onClick={exitSelection}>{t("select.exit")}</button>
            </div>
          </div>
        )
        : (
          <div className="app-head">
            <div>
              {library.status === "ready" && (
                <p className="muted">
                  {tn("recipes.count", all.length)}
                  {all.length > 0 && (
                    <>
                      {" · "}
                      <button className="link-btn" type="button" onClick={() => setSelecting(true)}>{t("select.start")}</button>
                    </>
                  )}
                </p>
              )}
              <h1>{t("recipes.title")}</h1>
            </div>
            <div className="btn-row">
              {all.length > 0 && (
                <button
                  className="btn ghost small"
                  type="button"
                  onClick={() => settings({ layout: device.layout === "GRID" ? "LIST" : "GRID" })}
                >
                  {device.layout === "GRID" ? t("recipes.layoutList") : t("recipes.layoutGrid")}
                </button>
              )}
              <Link className="btn ghost small" to="/app/recipes/new">{t("recipes.new")}</Link>
              <Link className="btn primary small" to="/app/recipes/import">{t("recipes.import")}</Link>
            </div>
          </div>
        )}

      {!selecting && <CuissonList />}

      <Loaded load={library} retry={reloadRecipes}>
        {() => all.length === 0
          ? (
            <div className="empty-state">
              <h2>{t("recipes.empty")}</h2>
              <p className="muted">{t("recipes.emptyDetail")}</p>
              <div className="btn-row">
                <Link className="btn primary" to="/app/recipes/import">{t("recipes.importRecipe")}</Link>
                <Link className="btn ghost" to="/app/recipes/new">{t("recipes.new")}</Link>
              </div>
            </div>
          )
          : (
            <>
              <div className="search-field">
                <input
                  className="search"
                  type="search"
                  placeholder={t("recipes.search")}
                  aria-label={t("recipes.search")}
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                />
                {query && (
                  <button className="link-btn" type="button" onClick={() => setQuery("")} aria-label={t("recipes.searchClear")}>✕</button>
                )}
              </div>

              <div className="chips" role="group" aria-label={t("recipes.tags")}>
                <button type="button" className={selectedTags.size === 0 ? "chip on" : "chip"} aria-pressed={selectedTags.size === 0}
                  onClick={() => setSelectedTags(new Set())}>
                  {t("recipes.allTags")}
                </button>
                {householdDiets.length > 0 && (
                  <button type="button" className={householdOnly ? "chip on" : "chip"} aria-pressed={householdOnly}
                    onClick={() => settings({ householdOnly: !device.householdOnly })}>
                    {t("recipes.household")}
                  </button>
                )}
                {quickTags.map(({ tag }) => (
                  <button key={tag} type="button" className={isSelected(tag) ? "chip on" : "chip"} aria-pressed={isSelected(tag)}
                    onClick={() => toggleTag(tag)}>
                    {tag}
                  </button>
                ))}
                <button type="button" className={device.sort !== "RECENT" ? "chip on" : "chip"} onClick={() => setFiltersOpen(true)}>
                  ⚙ {device.sort !== "RECENT" ? t(`sort.${device.sort}`) : t("recipes.tagsAndSort")}
                </button>
              </div>

              {hiddenForHousehold > 0 && <p className="muted small">{tn("recipes.householdHidden", hiddenForHousehold)}</p>}

              {!selecting && selectedTags.size > 0 && visible.length > 0 && (
                <div className="from-tags">
                  <button className="link-btn" type="button" onClick={() => setNaming(true)}>
                    ＋ {tn("recipes.fromTags", visible.length)}
                  </button>
                  <p className="muted small">{t("recipes.fromTagsNote")}</p>
                </div>
              )}

              {browsing && board.length > 0 && <PinnedBoard recipes={board} photos={photos} onUnpin={unpin} />}
              {ideas.length > 0 && <Tonight ideas={ideas} photos={photos} />}

              {visible.length === 0
                ? (
                  <div className="empty-state">
                    <h2>{t("recipes.noMatch")}</h2>
                    <p className="muted">{t("recipes.noMatchDetail")}</p>
                  </div>
                )
                : (
                  <ul className={device.layout === "LIST" ? "recipe-rows" : "recipe-grid"}>
                    {rendered.map((r) => {
                      const time = minutes(t, totalMinutes(r));
                      const photo = photos[r.thumb_path ?? r.image_path ?? ""];
                      const on = selected.has(r.id);
                      const content = (
                        <>
                          <Thumb url={photo || undefined} />
                          <div className="body">
                            <strong>{r.title}</strong>
                            <span className="muted small meta">
                              {time && <span>⏱ {time}</span>}
                              {r.servings !== null && <span>👥 {device.layout === "LIST" ? tn("recipes.servingsShort", r.servings) : r.servings}</span>}
                            </span>
                            {device.layout === "LIST" && r.tags.length > 0 && (
                              <span className="muted small">{r.tags.slice(0, 3).join(" · ")}</span>
                            )}
                          </div>
                          {selecting && <span className={on ? "check on" : "check"} aria-hidden="true">{on ? "✓" : ""}</span>}
                        </>
                      );
                      return (
                        <li key={r.id}>
                          {selecting
                            ? (
                              <button type="button" className={on ? "recipe-card picked" : "recipe-card"} aria-pressed={on}
                                onClick={() => toggle(r.id)}>
                                {content}
                              </button>
                            )
                            : <Link to={`/app/recipes/${r.id}`} className="recipe-card">{content}</Link>}
                        </li>
                      );
                    })}
                  </ul>
                )}
              {shown < visible.length && <div ref={sentinel} className="sentinel" aria-hidden="true" />}
            </>
          )}
      </Loaded>

      {selecting && (
        <div className="selection-bar">
          <button className="btn ghost danger" type="button" disabled={selected.size === 0 || busy !== null}
            onClick={() => setConfirmDelete(true)}>
            {t("common.delete")}
          </button>
          <button className="btn ghost" type="button" disabled={selected.size === 0 || busy !== null} onClick={pinSelected}>
            {t("pinned.pin")}
          </button>
          <button className="btn primary" type="button" disabled={selected.size === 0 || busy !== null} onClick={exportSelected}>
            {busy === "export" ? t("select.exportBusy") : t("select.export")}
          </button>
        </div>
      )}

      {confirmDelete && (
        <Modal title={tn("select.deleteTitle", selected.size)} onClose={() => busy === null && setConfirmDelete(false)}>
          <p>{t("select.deleteDetail")}</p>
          <div className="btn-row end">
            <button className="btn ghost" type="button" disabled={busy !== null} onClick={() => setConfirmDelete(false)}>
              {t("common.cancel")}
            </button>
            <button className="btn danger-fill" type="button" disabled={busy !== null} onClick={removeSelected}>
              {t("common.delete")}
            </button>
          </div>
        </Modal>
      )}

      {naming && (
        <NameDialog
          initial={(collectionName.charAt(0).toUpperCase() + collectionName.slice(1)).slice(0, 60)}
          onCancel={() => setNaming(false)}
          onConfirm={createFromFilter}
        />
      )}

      {filtersOpen && (
        <Modal title={t("recipes.tagsAndSort")} onClose={() => setFiltersOpen(false)} wide>
          {selectedTags.size > 0 && (
            <button className="link-btn" type="button" onClick={() => setSelectedTags(new Set())}>{t("recipes.clearAll")}</button>
          )}
          <h3>{t("recipes.tags")}</h3>
          {prepared.tags.length === 0
            ? <p className="muted">{t("recipes.tagsNone")}</p>
            : (
              <div className="chips">
                {prepared.tags.map(({ tag, count }) => (
                  <button key={tag} type="button" className={isSelected(tag) ? "chip on" : "chip"} aria-pressed={isSelected(tag)}
                    onClick={() => toggleTag(tag)}>
                    {tag} · {count}
                  </button>
                ))}
              </div>
            )}
          {prepared.untagged.length > 0 && device.heavyAi && (
            <div className="untagged">
              <span aria-hidden="true">✨</span>
              <span>{tn("recipes.untagged", prepared.untagged.length)}</span>
              {tagging
                ? <span className="muted" role="status">{tagging.done}/{tagging.total}</span>
                : <button className="btn ghost small" type="button" onClick={tagUntagged}>{t("recipes.tagAction")}</button>}
            </div>
          )}
          <h3>{t("recipes.sortBy")}</h3>
          <div className="chips">
            {SORTS.map((s) => (
              <button key={s} type="button" className={device.sort === s ? "chip on" : "chip"} aria-pressed={device.sort === s}
                onClick={() => settings({ sort: s })}>
                {t(`sort.${s}`)}
              </button>
            ))}
          </div>
          <button className="btn primary" type="button" onClick={() => setFiltersOpen(false)}>
            {tn("recipes.show", visible.length)}
          </button>
        </Modal>
      )}

      <Toast message={toast} onDone={clearToast} />
      {tagging && !filtersOpen && (
        <p className="toast" role="status">✨ {tagging.done}/{tagging.total}</p>
      )}
    </div>
  );
}

function Tonight({ ideas, photos }: { ideas: TonightIdea<LibraryRecipe>[]; photos: Record<string, string> }) {
  const { t, tn } = useText();
  const { db } = useSession();
  const habit = (s: CookAgainSuggestion<LibraryRecipe>) => {
    const days = s.daysSinceCooked;
    const since = days === null ? null : days < 30 ? tn("tonight.weeks", Math.floor(days / 7)) : tn("tonight.months", Math.floor(days / 30));
    switch (s.reason) {
      case "NEVER_COOKED":
        return t("tonight.never");
      case "FAVORITE":
        return since ? t("tonight.favoriteSince", { since }) : t("tonight.favorite");
      default:
        return since ?? t("tonight.already");
    }
  };
  return (
    <section className="tonight" aria-label={t("tonight.title")}>
      <h2>{t("tonight.title")}</h2>
      {ideas.some((i) => i.reason !== null) && <p className="muted small">{t("tonight.byAi")}</p>}
      <ul>
        {ideas.map(({ suggestion, card, reason }) => {
          const path = card?.thumb_path ?? card?.image_path;
          const recipe = suggestion?.recipe;
          const url = recipe ? photos[recipe.thumb_path ?? recipe.image_path ?? ""] : path ? publicImageUrl(db, path) : undefined;
          const origin = suggestion ? habit(suggestion) : t("nav.community");
          return (
            <li key={recipe?.id ?? card?.variant_id}>
              <Link to={recipe ? `/app/recipes/${recipe.id}` : `/app/community/${card?.variant_id}`} className="recipe-card">
                <Thumb url={url || undefined} />
                <div className="body">
                  <strong>{recipe?.title ?? card?.title}</strong>
                  {reason && <span className="small">{reason}</span>}
                  <span className="muted small">{origin}</span>
                </div>
              </Link>
            </li>
          );
        })}
      </ul>
    </section>
  );
}

function NameDialog({ initial, onCancel, onConfirm }: { initial: string; onCancel: () => void; onConfirm: (name: string) => void }) {
  const { t } = useText();
  const [name, setName] = useState(initial);
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (name.trim()) onConfirm(name);
  };
  return (
    <Modal title={t("recipes.newCollection")} onClose={onCancel}>
      <form onSubmit={submit} className="stack">
        <label>
          {t("recipes.collectionName")}
          <input value={name} maxLength={60} autoFocus onChange={(e) => setName(e.target.value)} />
        </label>
        <div className="btn-row end">
          <button className="btn ghost" type="button" onClick={onCancel}>{t("common.cancel")}</button>
          <button className="btn primary" type="submit" disabled={!name.trim()}>{t("recipes.create")}</button>
        </div>
      </form>
    </Modal>
  );
}
