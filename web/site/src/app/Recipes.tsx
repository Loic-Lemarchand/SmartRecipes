// Mes recettes : liste (recherche, étiquettes) et fiche (portions ajustables, collections, planning).
import { useEffect, useMemo, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { formatQuantity, readUnit } from "@shared/ingredients.ts";
import {
  addPlanEntry, deleteRecipe, familyId, getRecipe, listCollections, setInCollection, signedUrls,
  type Collection, type Ingredient, type Recipe,
} from "./data.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, matches, minutes, useLoad, useShared } from "./ui.tsx";

const PAGE_SIZE = 48;
const TAG_CHIPS = 16;

export function RecipeList() {
  const { t } = useText();
  const { db } = useSession();
  const { recipes, reloadRecipes } = useShared();
  const [query, setQuery] = useState("");
  const [tag, setTag] = useState<string | null>(null);
  const [shown, setShown] = useState(PAGE_SIZE);
  const [photos, setPhotos] = useState<Record<string, string>>({});

  const all = recipes.status === "ready" ? recipes.data : [];
  const tags = useMemo(() => {
    const count = new Map<string, number>();
    for (const r of all) for (const x of r.tags) count.set(x, (count.get(x) ?? 0) + 1);
    return [...count.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).slice(0, TAG_CHIPS).map(([x]) => x);
  }, [all]);
  const found = useMemo(
    () => all.filter((r) => (!tag || r.tags.includes(tag)) && (!query.trim() || matches(r.title, query) || r.tags.some((x) => matches(x, query)))),
    [all, tag, query],
  );
  const visible = found.slice(0, shown);
  const paths = visible.map((r) => r.thumb_path ?? r.image_path).filter((p): p is string => !!p && !photos[p]);
  const pathKey = paths.join("|");

  useEffect(() => {
    if (!pathKey) return;
    let alive = true;
    signedUrls(db, pathKey.split("|")).then((urls) => alive && setPhotos((p) => ({ ...p, ...urls })));
    return () => {
      alive = false;
    };
  }, [db, pathKey]);

  return (
    <>
      <div className="app-head">
        <div>
          <h1>{t("recipes.title")}</h1>
          {recipes.status === "ready" && <p className="muted">{t("recipes.count", { n: all.length })}</p>}
        </div>
        <div className="btn-row">
          <Link className="btn ghost" to="/app/recipes/import">{t("recipes.import")}</Link>
          <Link className="btn primary" to="/app/recipes/new">{t("recipes.new")}</Link>
        </div>
      </div>
      <Loaded load={recipes} retry={reloadRecipes}>
        {() => all.length === 0 ? <p className="notice">{t("recipes.empty")}</p> : (
          <>
            <input
              className="search"
              type="search"
              placeholder={t("recipes.search")}
              aria-label={t("common.search")}
              value={query}
              onChange={(e) => {
                setQuery(e.target.value);
                setShown(PAGE_SIZE);
              }}
            />
            {tags.length > 0 && (
              <div className="chips" role="group">
                <button type="button" className={tag === null ? "chip on" : "chip"} onClick={() => setTag(null)}>
                  {t("recipes.allTags")}
                </button>
                {tags.map((x) => (
                  <button key={x} type="button" className={tag === x ? "chip on" : "chip"} onClick={() => setTag(tag === x ? null : x)}>
                    {x}
                  </button>
                ))}
              </div>
            )}
            {found.length === 0 ? <p className="muted">{t("recipes.noMatch")}</p> : (
              <ul className="recipe-grid">
                {visible.map((r) => {
                  const photo = photos[r.thumb_path ?? r.image_path ?? ""];
                  const time = minutes(t, r.total_time ?? (((r.prep_time ?? 0) + (r.cook_time ?? 0)) || null));
                  return (
                    <li key={r.id}>
                      <Link to={`/app/recipes/${r.id}`} className="recipe-card">
                        <div className="thumb">{photo ? <img src={photo} alt="" loading="lazy" /> : <span aria-hidden="true">🍲</span>}</div>
                        <div className="body">
                          <strong>{r.title}</strong>
                          {time && <span className="muted small">{time}</span>}
                        </div>
                      </Link>
                    </li>
                  );
                })}
              </ul>
            )}
            {found.length > shown && (
              <button className="btn ghost" type="button" onClick={() => setShown((n) => n + PAGE_SIZE)}>{t("recipes.more")}</button>
            )}
          </>
        )}
      </Loaded>
    </>
  );
}

/** « 2 – 3 gousses » : l'unité n'est écrite qu'une fois. */
function quantityText(i: Ingredient, o: Parameters<typeof formatQuantity>[2]): string {
  const { unit, custom } = readUnit(i.unit);
  const options = { ...o, customUnit: custom };
  const low = formatQuantity(i.quantity, unit, options);
  if (i.quantity_max === null || i.quantity === null) return low;
  const high = formatQuantity(i.quantity_max, unit, options);
  const unitPart = high.replace(/^[\d.,¼½¾⅛⅜⅝⅞ ]+/, "");
  const lowNumber = unitPart && low.endsWith(" " + unitPart) ? low.slice(0, -unitPart.length - 1) : low;
  return `${lowNumber} – ${high}`;
}

function groups(ingredients: Ingredient[]): [string | null, Ingredient[]][] {
  const out: [string | null, Ingredient[]][] = [];
  for (const i of ingredients) {
    const last = out[out.length - 1];
    if (last && last[0] === i.group_name) last[1].push(i);
    else out.push([i.group_name, [i]]);
  }
  return out;
}

export function RecipeView() {
  const { id = "" } = useParams();
  const { t, lang } = useText();
  const { db } = useSession();
  const { prefs, reloadRecipes } = useShared();
  const navigate = useNavigate();
  const [load, retry] = useLoad(async () => {
    const recipe = await getRecipe(db, id);
    const path = recipe?.image_path ?? recipe?.thumb_path;
    const photo = path ? (await signedUrls(db, [path]))[path] ?? null : null;
    return { recipe, photo };
  }, [db, id]);
  const [servings, setServings] = useState<number | null>(null);

  const remove = async (recipe: Recipe) => {
    if (!window.confirm(t("recipe.deleteConfirm", { title: recipe.title }))) return;
    try {
      await deleteRecipe(db, recipe.id);
      reloadRecipes();
      navigate("/app/recipes");
    } catch {
      window.alert(t("common.saveFailed"));
    }
  };

  return (
    <Loaded load={load} retry={retry}>
      {({ recipe, photo }) => {
        if (!recipe) return <p className="notice">{t("recipe.notFound")}</p>;
        const base = recipe.servings;
        const wanted = servings ?? base;
        const options = { system: prefs.unit_system, lang, recipeServings: base, requestedServings: wanted };
        const times = [
          ["recipe.prep", recipe.prep_time], ["recipe.cook", recipe.cook_time], ["recipe.total", recipe.total_time],
        ] as const;
        return (
          <article className="recipe">
            <p><Link to="/app/recipes">← {t("nav.recipes")}</Link></p>
            <div className="recipe-top">
              {photo && <img className="recipe-photo" src={photo} alt="" />}
              <div>
                <h1>{recipe.title}</h1>
                {recipe.description && <p className="lead">{recipe.description}</p>}
                <dl className="facts">
                  {times.filter(([, v]) => v).map(([k, v]) => (
                    <div key={k}><dt>{t(k)}</dt><dd>{minutes(t, v)}</dd></div>
                  ))}
                </dl>
                {recipe.tags.length > 0 && <p className="chips">{recipe.tags.map((x) => <span key={x} className="chip">{x}</span>)}</p>}
                <div className="btn-row">
                  <Link className="btn ghost small" to={`/app/recipes/${recipe.id}/edit`}>{t("common.edit")}</Link>
                  <button className="btn ghost small danger" type="button" onClick={() => remove(recipe)}>{t("common.delete")}</button>
                </div>
              </div>
            </div>

            <div className="recipe-body">
              <section>
                <div className="section-head">
                  <h2>{t("recipe.ingredients")}</h2>
                  {wanted && (
                    <div className="stepper" role="group" aria-label={t("recipe.servings")}>
                      <button type="button" aria-label={t("recipe.less")} disabled={wanted <= 1} onClick={() => setServings(wanted - 1)}>−</button>
                      <span>{t("common.servings", { n: wanted })}</span>
                      <button type="button" aria-label={t("recipe.more")} disabled={wanted >= 100} onClick={() => setServings(wanted + 1)}>+</button>
                    </div>
                  )}
                </div>
                {groups(recipe.ingredients).map(([group, items], index) => (
                  <div key={index}>
                    {group && <h3 className="group">{group}</h3>}
                    <ul className="ingredients">
                      {items.map((i) => {
                        const q = quantityText(i, options);
                        return (
                          <li key={i.id}>
                            {q && <strong>{q}</strong>} {i.name}
                            {i.note && <span className="muted">, {i.note}</span>}
                          </li>
                        );
                      })}
                    </ul>
                  </div>
                ))}
              </section>
              <section>
                <h2>{t("recipe.steps")}</h2>
                <ol className="steps-list">
                  {recipe.steps.map((s) => (
                    <li key={s.id}>
                      <p>{s.text}</p>
                      {s.timer_seconds && <p className="muted small">⏱ {t("recipe.timer", { t: timer(s.timer_seconds) })}</p>}
                    </li>
                  ))}
                </ol>
                {recipe.source_url && (
                  <p className="muted small">
                    {t("recipe.source")} :{" "}
                    <a href={recipe.source_url} target="_blank" rel="noopener noreferrer nofollow">
                      {recipe.source_name || hostOf(recipe.source_url)}
                    </a>
                  </p>
                )}
              </section>
            </div>
            <RecipeExtras recipe={recipe} servings={wanted ?? prefs.default_servings} />
          </article>
        );
      }}
    </Loaded>
  );
}

function timer(seconds: number): string {
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  if (m >= 60) return `${Math.floor(m / 60)} h ${String(m % 60).padStart(2, "0")}`;
  return s ? `${m} min ${String(s).padStart(2, "0")} s` : `${m} min`;
}

function hostOf(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\./, "");
  } catch {
    return url;
  }
}

function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

/** Collections de la recette et ajout au planning. */
function RecipeExtras({ recipe, servings }: { recipe: Recipe; servings: number }) {
  const { t, lang } = useText();
  const { db, user } = useSession();
  const [collections, retry, setCollections] = useLoad(() => listCollections(db), [db]);
  const [day, setDay] = useState(today);
  const [planned, setPlanned] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const toggle = async (all: Collection[], c: Collection, inside: boolean) => {
    const previous = all;
    setCollections(all.map((x) => x.id === c.id
      ? { ...x, recipeIds: inside ? [...x.recipeIds, recipe.id] : x.recipeIds.filter((r) => r !== recipe.id) }
      : x));
    try {
      await setInCollection(db, user.id, c.id, recipe.id, inside);
    } catch {
      setCollections(previous);
      window.alert(t("common.saveFailed"));
    }
  };

  const plan = async () => {
    setBusy(true);
    setPlanned(null);
    try {
      await addPlanEntry(db, user.id, await familyId(db), day, recipe, servings);
      setPlanned(new Date(day + "T12:00:00").toLocaleDateString(lang, { weekday: "long", day: "numeric", month: "long" }));
    } catch {
      window.alert(t("common.saveFailed"));
    }
    setBusy(false);
  };

  return (
    <div className="recipe-extras">
      <section className="card">
        <h2>{t("recipe.collections")}</h2>
        <Loaded load={collections} retry={retry}>
          {(all) => all.length === 0 ? <p className="muted">{t("recipe.noCollections")}</p> : (
            <ul className="checks">
              {all.map((c) => (
                <li key={c.id}>
                  <label>
                    <input type="checkbox" checked={c.recipeIds.includes(recipe.id)} onChange={(e) => toggle(all, c, e.target.checked)} />
                    {c.emoji ? `${c.emoji} ` : ""}{c.name}
                  </label>
                </li>
              ))}
            </ul>
          )}
        </Loaded>
      </section>
      <section className="card">
        <h2>{t("recipe.plan")}</h2>
        <div className="inline-form">
          <label>
            {t("recipe.planDay")}
            <input type="date" value={day} onChange={(e) => setDay(e.target.value)} required />
          </label>
          <button className="btn primary small" type="button" disabled={busy || !day} onClick={plan}>{t("common.add")}</button>
        </div>
        {planned && <p className="muted" role="status">{t("recipe.planned", { day: planned })}</p>}
      </section>
    </div>
  );
}
