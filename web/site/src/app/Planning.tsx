// Planning de la semaine (celui de la famille si l'utilisateur en a une), comme l'application (W12) :
// ajouter, retirer, portions de chaque repas, « Proposer la semaine », liste de courses qui suit le
// planning, nutrition de la semaine et séance de batch cooking.
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { formatClock } from "@shared/kitchen.ts";
import { type DietFlag, DIET_FLAGS, totalMinutes } from "@shared/library.ts";
import {
  addDays, BATCH_PHASES, batchPlan, type BatchRecipe, nutrientStatus, NUTRIENT_RANGES, proposeWeek, weekCandidates, weekNutrition,
} from "@shared/planning.ts";
import { type Pick, recentTitles, weekChoice, weekRequest } from "@shared/tonight.ts";
import { addPlanEntry, callFunction, familyId, FunctionError, getRecipe, removePlanEntry, weekEntries, type PlanEntry } from "./data.ts";
import { cachedNutrition, estimateNutrition, keepNutrition } from "./detail.ts";
import { useFridge } from "./fridgeStore.ts";
import { useKitchen } from "./kitchen.tsx";
import { readDevice } from "./local.ts";
import { batchRecipes, planWeek, type PlanWeek, setPlanServings, syncPlanShopping } from "./planData.ts";
import { aiError } from "./RecipeParts.tsx";
import { useSession } from "./session.tsx";
import { useRefreshOnFocus } from "./Shopping.tsx";
import { useText } from "./text.ts";
import { Loaded, Loading, Modal, RecipePicker, Toast, type ToastMessage, useLoad, useShared } from "./ui.tsx";

/** Date locale AAAA-MM-JJ (pas toISOString : décalage UTC). */
export function isoDay(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

/** Lundi de la semaine de `d`, décalé de `weeks` semaines. */
export function mondayOf(d: Date, weeks = 0): Date {
  const m = new Date(d.getFullYear(), d.getMonth(), d.getDate() + weeks * 7);
  m.setDate(m.getDate() - ((m.getDay() + 6) % 7));
  return m;
}

/** Délai avant de reporter un changement du planning sur la liste (+/- répétés). */
const SYNC_DELAY_MS = 800;
/** « Proposer la semaine » : au-delà, les règles remplissent sans l'IA. */
const AI_TIMEOUT_MS = 25_000;

interface WeekData {
  family: string | null;
  entries: PlanEntry[];
  week: PlanWeek | null;
}

export function Planning() {
  const { t, tn, lang } = useText();
  const { db } = useSession();
  const [offset, setOffset] = useState(0);
  const monday = mondayOf(new Date(), offset);
  const days = Array.from({ length: 7 }, (_, i) => new Date(monday.getFullYear(), monday.getMonth(), monday.getDate() + i));
  const first = isoDay(days[0]);
  const last = isoDay(days[6]);
  const [load, retry, set] = useLoad(async (): Promise<WeekData> => {
    const family = await familyId(db);
    const [entries, week] = await Promise.all([weekEntries(db, first, last, family), planWeek(db, first, family)]);
    return { family, entries, week };
  }, [db, first]);
  const reload = useCallback(() => retry(), [retry]);
  useRefreshOnFocus(reload);

  return (
    <>
      <div className="app-head">
        <h1>{t("plan.title")}</h1>
        <div className="btn-row">
          <button className="btn ghost small" type="button" aria-label={t("plan.previous")} title={t("plan.previous")} onClick={() => setOffset((o) => o - 1)}>←</button>
          <button className="btn ghost small" type="button" disabled={offset === 0} onClick={() => setOffset(0)}>{t("plan.thisWeek")}</button>
          <button className="btn ghost small" type="button" aria-label={t("plan.next")} title={t("plan.next")} onClick={() => setOffset((o) => o + 1)}>→</button>
        </div>
      </div>
      <p className="muted">{t("plan.week", { date: monday.toLocaleDateString(lang, { day: "numeric", month: "long", year: "numeric" }) })}</p>
      <Loaded load={load} retry={retry}>
        {(data) => <Week key={first} monday={first} days={days} data={data} set={set} reload={retry} t={t} tn={tn} />}
      </Loaded>
    </>
  );
}

type T = ReturnType<typeof useText>;

function Week({ monday, days, data, set, reload, t, tn }: {
  monday: string;
  days: Date[];
  data: WeekData;
  set: (d: WeekData) => void;
  reload: () => void;
  t: T["t"];
  tn: T["tn"];
}) {
  const { db, user } = useSession();
  const { lang } = useText();
  const { prefs, recipes, states } = useShared();
  const { family, entries, week } = data;
  const [toast, setToast] = useState<ToastMessage | null>(null);
  const [undo, setUndo] = useState<string[] | null>(null);
  const [proposing, setProposing] = useState(false);
  const [creating, setCreating] = useState(false);
  const [batchOpen, setBatchOpen] = useState(false);
  const pending = useRef<ReturnType<typeof setTimeout> | null>(null);
  const latest = useRef(data);
  latest.current = data;
  const fridge = useFridge();
  const fridgeRef = useRef<string[]>([]);
  fridgeRef.current = fridge.enabled ? fridge.items : [];
  const following = week?.list_id != null;
  const recipeCount = new Set(entries.map((e) => e.recipe_id)).size;

  // La liste suit le planning : mise à jour peu après le dernier changement.
  const sync = useCallback(async (quiet: boolean) => {
    const current = latest.current;
    try {
      const { list, week: saved } = await syncPlanShopping(
        db, user.id, current.family, monday, current.entries, t("detail.defaultList"), fridgeRef.current,
      );
      set({ ...latest.current, week: saved });
      setToast(quiet
        ? { text: t("plan.listUpdated") }
        : { text: t("plan.listCreated", { list }), action: { label: t("detail.shoppingOpen"), to: "/app/list" } });
    } catch {
      setToast({ text: t("common.saveFailed") });
    }
  }, [db, user.id, monday, set, t]);

  const changed = (next: PlanEntry[]) => {
    set({ ...latest.current, entries: next });
    latest.current = { ...latest.current, entries: next };
    if (!following) return;
    if (pending.current) clearTimeout(pending.current);
    pending.current = setTimeout(() => void sync(true), SYNC_DELAY_MS);
  };
  useEffect(() => () => {
    if (pending.current) clearTimeout(pending.current);
  }, []);

  const createList = async () => {
    if (creating || entries.length === 0) return;
    if (pending.current) clearTimeout(pending.current);
    setCreating(true);
    await sync(false);
    setCreating(false);
  };

  // --- Proposer la semaine ---
  const propose = async () => {
    const today = isoDay(new Date());
    const empty = days.map(isoDay).filter((d) => d >= today && !entries.some((e) => e.day === d));
    if (empty.length === 0) {
      setToast({ text: t("plan.weekFull") });
      return;
    }
    if (recipes.status !== "ready" || proposing) return;
    const all = recipes.data;
    const titles = new Map(all.map((r) => [r.id, r.title]));
    const planned = entries.map((e) => ({ day: e.day, title: titles.get(e.recipe_id) ?? "" })).filter((m) => m.title !== "");
    const options = {
      library: recipes.data.map((r) => ({
        id: r.id, title: r.title, tags: r.tags, hasSteps: r.hasSteps, minutes: totalMinutes(r), ingredients: r.ingredientNames.map((name, i) => ({ id: `${r.id}:${i}`, name })),
      })),
      states,
      fridge: prefs.fridge_items,
      household: prefs.diet_flags.filter((f): f is DietFlag => (DIET_FLAGS as readonly string[]).includes(f)),
      emptyDays: empty,
      now: new Date(),
      today,
      planned: planned.map((m) => m.title),
    };
    // L'IA choisit d'abord (IA avancée) ; sans réponse, les règles remplissent tous les jours.
    let chosen = new Map<string, string>();
    const candidates = weekCandidates(options);
    if (readDevice().heavyAi && candidates.length >= 2) {
      setProposing(true);
      try {
        const request = weekRequest({
          today, days: empty, planned, fridge: options.fridge, candidates, states, cookedCounts: new Map(all.map((r) => [r.id, r.cooked_count])),
          recent: recentTitles(all, states, Date.now()), locale: lang, now: Date.now(),
        });
        const late = new Promise<null>((done) => setTimeout(() => done(null), AI_TIMEOUT_MS));
        const result = await Promise.race([callFunction<{ picks?: Pick[] }>(db, "suggest", request), late]);
        chosen = weekChoice(result?.picks ?? [], candidates, empty);
      } catch {
        // IA indisponible, quota, réseau : les règles suffisent.
      } finally {
        setProposing(false);
      }
    }
    // Un repas ajouté pendant la réponse de l'IA garde son jour.
    const free = empty.filter((d) => !latest.current.entries.some((e) => e.day === d));
    const proposal = proposeWeek({
      ...options,
      emptyDays: free,
      chosen,
      previousDay: (day) => entries.find((e) => e.day === addDays(day, -1))?.recipe_id ?? null,
    });
    if (proposal.size === 0) {
      setToast({ text: t("plan.proposeNone") });
      return;
    }
    try {
      const added: string[] = [];
      for (const [day, recipe] of proposal) {
        added.push(await addPlanEntry(db, user.id, family, day, recipe, prefs.default_servings > 0 ? prefs.default_servings : 4));
      }
      setUndo(added);
      setToast({ text: tn(chosen.size > 0 ? "plan.proposedAi" : "plan.proposed", proposal.size) });
      const next = await weekEntries(db, monday, addDays(monday, 6), family);
      changed(next);
    } catch {
      setToast({ text: t("common.saveFailed") });
      reload();
    }
  };

  const undoProposal = async () => {
    const ids = undo;
    if (!ids) return;
    setUndo(null);
    try {
      for (const id of ids) await removePlanEntry(db, id);
      changed(latest.current.entries.filter((e) => !ids.includes(e.id)));
    } catch {
      setToast({ text: t("common.saveFailed") });
    }
  };

  return (
    <>
      {family && <p className="muted">{t("plan.family")}</p>}
      <div className="btn-row plan-actions">
        <button className="btn small" type="button" disabled={recipes.status !== "ready" || proposing} onClick={propose}>✨ {t(proposing ? "plan.proposing" : "plan.propose")}</button>
        {undo && <button className="btn ghost small" type="button" onClick={undoProposal}>{t("plan.undo")}</button>}
        {entries.length > 0 && (following
          ? <Link className="btn ghost small" to="/app/list">🛒 {tn("plan.openList", recipeCount)}</Link>
          : (
            <button className="btn primary small" type="button" disabled={creating} onClick={createList}>
              🛒 {tn("plan.createList", recipeCount)}
            </button>
          ))}
        {entries.length > 0 && <button className="btn ghost small" type="button" onClick={() => setBatchOpen(true)}>{t("plan.batch")}</button>}
      </div>
      {following && <p className="muted small">{t("plan.followHint")}</p>}
      <ol className="week">
        {days.map((d) => (
          <Day key={isoDay(d)} day={d} family={family} entries={entries.filter((e) => e.day === isoDay(d))}
            onChange={(dayEntries) => changed([...latest.current.entries.filter((e) => e.day !== isoDay(d)), ...dayEntries])}
            onAdded={async () => changed(await weekEntries(db, monday, addDays(monday, 6), family))}
            onError={() => setToast({ text: t("common.saveFailed") })} />
        ))}
      </ol>
      {entries.length > 0 && <WeekNutritionCard entries={entries} />}
      {batchOpen && <BatchCooking entries={entries} onClose={() => setBatchOpen(false)} />}
      <Toast message={toast} onDone={() => setToast(null)} />
    </>
  );
}

function Day({ day, family, entries, onChange, onAdded, onError }: {
  day: Date;
  family: string | null;
  entries: PlanEntry[];
  onChange: (entries: PlanEntry[]) => void;
  onAdded: () => Promise<void>;
  onError: () => void;
}) {
  const { t, tn, lang } = useText();
  const { db, user } = useSession();
  const { prefs, recipes } = useShared();
  // Recette d'un autre membre de la famille : ouverte en lecture seule (household_recipe).
  const mine = new Set(recipes.status === "ready" ? recipes.data.map((r) => r.id) : []);
  const [adding, setAdding] = useState(false);
  const [servings, setServings] = useState(prefs.default_servings);
  const isToday = isoDay(day) === isoDay(new Date());

  const remove = async (entry: PlanEntry) => {
    onChange(entries.filter((e) => e.id !== entry.id));
    try {
      await removePlanEntry(db, entry.id);
    } catch {
      onChange(entries);
      onError();
    }
  };

  const changeServings = async (entry: PlanEntry, by: number) => {
    const next = Math.min(100, Math.max(1, entry.servings + by));
    if (next === entry.servings) return;
    onChange(entries.map((e) => (e.id === entry.id ? { ...e, servings: next } : e)));
    try {
      await setPlanServings(db, entry.id, next);
    } catch {
      onChange(entries);
      onError();
    }
  };

  const add = async (recipe: { id: string; title: string }) => {
    try {
      await addPlanEntry(db, user.id, family, isoDay(day), recipe, servings);
      setAdding(false);
      await onAdded();
    } catch {
      onError();
    }
  };

  return (
    <li className={isToday ? "day today" : "day"}>
      <h2>{day.toLocaleDateString(lang, { weekday: "long", day: "numeric", month: "short" })}</h2>
      {entries.length === 0 && !adding && <p className="muted small">{t("plan.nothing")}</p>}
      <ul className="plain-list meals">
        {entries.map((e) => (
          <li key={e.id}>
            <div className="meal-title">
              <Link to={mine.has(e.recipe_id) ? `/app/recipes/${e.recipe_id}` : `/app/shared/${e.recipe_id}`}>{e.recipe_title}</Link>
              <button className="icon" type="button" aria-label={t("common.remove")} title={t("common.remove")} onClick={() => remove(e)}>×</button>
            </div>
            <div className="stepper small">
              <button type="button" aria-label={t("plan.fewer")} title={t("plan.fewer")} disabled={e.servings <= 1} onClick={() => changeServings(e, -1)}>−</button>
              <span>{tn("plan.people", e.servings)}</span>
              <button type="button" aria-label={t("plan.more")} title={t("plan.more")} disabled={e.servings >= 100} onClick={() => changeServings(e, 1)}>+</button>
            </div>
          </li>
        ))}
      </ul>
      {adding
        ? (
          <div className="card">
            <label className="inline-label">
              {t("plan.servings")}
              <input type="number" min={1} max={100} value={servings} onChange={(e) => setServings(Math.min(100, Math.max(1, Number(e.target.value) || 1)))} />
            </label>
            <RecipePicker onPick={(r) => void add(r)} />
            <button className="btn ghost small" type="button" onClick={() => setAdding(false)}>{t("common.cancel")}</button>
          </div>
        )
        : <button className="linklike small" type="button" onClick={() => setAdding(true)}>+ {t("plan.add")}</button>}
    </li>
  );
}

/** Nutrition de la semaine, par personne : chaque repas compte une part de sa recette. */
function WeekNutritionCard({ entries }: { entries: PlanEntry[] }) {
  const { t, tn, lang } = useText();
  const { db } = useSession();
  const { recipes } = useShared();
  const heavyAi = readDevice().heavyAi;
  const [tick, setTick] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const byId = useMemo(() => new Map(recipes.status === "ready" ? recipes.data.map((r) => [r.id, r]) : []), [recipes]);
  const meals = entries.map((e) => byId.get(e.recipe_id)).filter((r) => r !== undefined);
  // `tick` : relire le cache après chaque estimation.
  const known = meals.map((r) => (tick >= 0 ? cachedNutrition(r) : null));
  const summary = weekNutrition(known);
  const todo = [...new Map(meals.filter((_, i) => known[i] === null).map((r) => [r.id, r])).values()];

  const estimate = async () => {
    setBusy(true);
    setError(null);
    try {
      for (const summaryRecipe of todo) {
        const recipe = await getRecipe(db, summaryRecipe.id);
        if (!recipe) continue;
        keepNutrition(recipe, await estimateNutrition(db, recipe, lang));
        setTick((n) => n + 1);
      }
    } catch (e) {
      setError(aiError(e instanceof FunctionError ? e.code : "other", t));
    }
    setBusy(false);
  };

  if (meals.length === 0) return null;
  const row = (label: string, pct: number, range: readonly [number, number]) => (
    <li>
      <strong>{label} : {pct} %</strong>
      <span className="muted small"> · {t("nutrition.reference", { status: t(`nutrition.${nutrientStatus(pct, range)}`), range: `${range[0]}–${range[1]} %` })}</span>
    </li>
  );
  return (
    <section className="card week-nutrition">
      <h2>{t("nutrition.weekTitle")}</h2>
      {summary && (
        <>
          <p>{t("nutrition.weekTotal", { kcal: summary.kcal, counted: summary.counted, planned: summary.planned })}</p>
          <ul className="plain-list">
            {row(t("nutrition.protein"), summary.proteinPct, NUTRIENT_RANGES.protein)}
            {row(t("nutrition.carbs"), summary.carbsPct, NUTRIENT_RANGES.carbs)}
            {row(t("nutrition.fat"), summary.fatPct, NUTRIENT_RANGES.fat)}
          </ul>
          <p className="muted small">{t("nutrition.weekNote", { fiber: summary.fiberG })}</p>
        </>
      )}
      {todo.length > 0 && (heavyAi
        ? (
          <button className="btn ghost small" type="button" disabled={busy} onClick={estimate}>
            {busy ? t("nutrition.estimating") : tn("nutrition.estimate", todo.length)}
          </button>
        )
        : <p className="muted small">{t("nutrition.needsAi")}</p>)}
      {error && <p className="error" role="alert">{error}</p>}
    </section>
  );
}

/** Séance de batch cooking : les étapes des recettes de la semaine en un seul ordre, par phase. */
function BatchCooking({ entries, onClose }: { entries: PlanEntry[]; onClose: () => void }) {
  const { t, tn } = useText();
  const { db } = useSession();
  const kitchen = useKitchen();
  const [recipes, setRecipes] = useState<BatchRecipe[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [done, setDone] = useState<Set<string>>(new Set());
  const [toast, setToast] = useState<ToastMessage | null>(null);

  useEffect(() => {
    let alive = true;
    batchRecipes(db, entries).then((r) => alive && setRecipes(r), () => alive && setFailed(true));
    return () => {
      alive = false;
    };
  }, [db, entries]);

  const steps = useMemo(() => (recipes ? batchPlan(recipes) : []), [recipes]);
  const toggle = (key: string) => setDone((s) => {
    const next = new Set(s);
    if (next.has(key)) next.delete(key);
    else next.add(key);
    return next;
  });

  return (
    <Modal title={t("batch.title")} onClose={onClose} wide>
      {failed && <p className="error">{t("common.error")}</p>}
      {!recipes && !failed && <Loading />}
      {recipes && recipes.length === 0 && <p className="muted">{t("batch.empty")}</p>}
      {recipes && recipes.length > 0 && <p className="muted">{tn("batch.recipes", recipes.length)}</p>}
      {BATCH_PHASES.map((phase) => {
        const inPhase = steps.filter((s) => s.phase === phase);
        if (inPhase.length === 0) return null;
        return (
          <section key={phase} className="batch-phase">
            <h3>{t(`batch.${phase}`)}</h3>
            <ul className="plain-list">
              {inPhase.map((s) => {
                const key = `${s.recipe.id}:${s.stepIndex}`;
                return (
                  <li key={key} className={done.has(key) ? "batch-step done" : "batch-step"}>
                    <label>
                      <input type="checkbox" checked={done.has(key)} onChange={() => toggle(key)} />
                      <span>
                        <span className="muted small">{s.recipe.title}</span>
                        <span>{s.text}</span>
                      </span>
                    </label>
                    {s.timerSeconds && (
                      <button className="btn ghost small" type="button" onClick={() => {
                        kitchen.startTimer(s.recipe.id, s.recipe.title, s.stepIndex, s.timerSeconds!);
                        setToast({ text: t("batch.timerStarted") });
                      }}>
                        ⏱ {t("batch.timer", { time: formatClock(s.timerSeconds) })}
                      </button>
                    )}
                  </li>
                );
              })}
            </ul>
          </section>
        );
      })}
      <div className="btn-row">
        <button className="btn primary" type="button" onClick={onClose}>{t("common.close")}</button>
      </div>
      <Toast message={toast} onDone={() => setToast(null)} />
    </Modal>
  );
}
