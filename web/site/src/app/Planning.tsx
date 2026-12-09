// Planning de la semaine (celui de la famille si l'utilisateur en a une) : ajouter ou retirer.
import { useCallback, useState } from "react";
import { Link } from "react-router-dom";
import { addPlanEntry, familyId, removePlanEntry, weekEntries, type PlanEntry } from "./data.ts";
import { useSession } from "./session.tsx";
import { useRefreshOnFocus } from "./Shopping.tsx";
import { useText } from "./text.ts";
import { Loaded, RecipePicker, useLoad, useShared } from "./ui.tsx";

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

export function Planning() {
  const { t, lang } = useText();
  const { db } = useSession();
  const [offset, setOffset] = useState(0);
  const monday = mondayOf(new Date(), offset);
  const days = Array.from({ length: 7 }, (_, i) => new Date(monday.getFullYear(), monday.getMonth(), monday.getDate() + i));
  const first = isoDay(days[0]);
  const last = isoDay(days[6]);
  const [load, retry, set] = useLoad(async () => {
    const family = await familyId(db);
    return { family, entries: await weekEntries(db, first, last, family) };
  }, [db, first]);
  const reload = useCallback(() => retry(), [retry]);
  useRefreshOnFocus(reload);

  return (
    <>
      <div className="app-head">
        <h1>{t("plan.title")}</h1>
        <div className="btn-row">
          <button className="btn ghost small" type="button" aria-label={t("plan.previous")} onClick={() => setOffset((o) => o - 1)}>←</button>
          <button className="btn ghost small" type="button" disabled={offset === 0} onClick={() => setOffset(0)}>{t("plan.thisWeek")}</button>
          <button className="btn ghost small" type="button" aria-label={t("plan.next")} onClick={() => setOffset((o) => o + 1)}>→</button>
        </div>
      </div>
      <p className="muted">{t("plan.week", { date: monday.toLocaleDateString(lang, { day: "numeric", month: "long", year: "numeric" }) })}</p>
      <Loaded load={load} retry={retry}>
        {({ family, entries }) => (
          <>
            {family && <p className="muted">{t("plan.family")}</p>}
            <ol className="week">
              {days.map((d) => (
                <Day key={isoDay(d)} day={d} family={family} entries={entries.filter((e) => e.day === isoDay(d))}
                  onChange={(next) => set({ family, entries: [...entries.filter((e) => e.day !== isoDay(d)), ...next] })}
                  onAdded={retry} />
              ))}
            </ol>
          </>
        )}
      </Loaded>
    </>
  );
}

function Day({ day, family, entries, onChange, onAdded }: {
  day: Date;
  family: string | null;
  entries: PlanEntry[];
  onChange: (entries: PlanEntry[]) => void;
  onAdded: () => void;
}) {
  const { t, lang } = useText();
  const { db, user } = useSession();
  const { prefs, recipes } = useShared();
  // Recette d'un autre membre de la famille : titre seul (sa fiche ne m'est pas accessible).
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
      window.alert(t("common.saveFailed"));
    }
  };

  const add = async (recipe: { id: string; title: string }) => {
    try {
      await addPlanEntry(db, user.id, family, isoDay(day), recipe, servings);
      setAdding(false);
      onAdded();
    } catch {
      window.alert(t("common.saveFailed"));
    }
  };

  return (
    <li className={isToday ? "day today" : "day"}>
      <h2>{day.toLocaleDateString(lang, { weekday: "long", day: "numeric", month: "short" })}</h2>
      {entries.length === 0 && !adding && <p className="muted small">{t("plan.nothing")}</p>}
      <ul className="plain-list">
        {entries.map((e) => (
          <li key={e.id}>
            {mine.has(e.recipe_id) ? <Link to={`/app/recipes/${e.recipe_id}`}>{e.recipe_title}</Link> : <span>{e.recipe_title}</span>}
            <span className="muted small"> · {t("common.servings", { n: e.servings })}</span>
            <button className="icon" type="button" aria-label={t("common.remove")} title={t("common.remove")} onClick={() => remove(e)}>×</button>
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
