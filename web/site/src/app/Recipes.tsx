// Fiche d'une recette, au niveau de l'application (W7, site-web.md §3 bis) : favori, note et notes,
// ingrédients à cocher puis « Ajouter aux courses », coût estimé, régimes, photo (image, photo libre,
// illustration par l'IA), IA avancée, partage en texte, export, Communauté, collections et planning.
// La liste est dans Library.tsx ; les morceaux de la fiche dans RecipeParts.tsx.
import { useCallback, useEffect, useMemo, useState } from "react";
import { Link, useLocation, useNavigate, useParams } from "react-router-dom";
import priceFile from "../../../../shared/src/main/resources/ingredient_prices_fr.json";
import type { FreeImage } from "@shared/freephotos.ts";
import { formatQuantity, readIngredient, readUnit } from "@shared/ingredients.ts";
import { stepWithQuantities } from "@shared/stepQuantities.ts";
import { DIET_FLAGS, dietConflicts, tagChips, tagKey, tagsByFrequency, type DietFlag } from "@shared/library.ts";
import { CostEstimator, formatEuro, PriceCatalog, type PriceFile } from "@shared/pricing.ts";
import { recipeSelection } from "@shared/shopping.ts";
import { recipeText } from "@shared/share.ts";
import {
  addPlanEntry, deleteRecipe, enrichRecipe, exportRecipes, familyId, FunctionError, getRecipe, listCollections,
  setInCollection, signedUrls, type Collection, type Ingredient, type Recipe, type RecipeState, type TagsChange, undoEnrichment,
} from "./data.ts";
import {
  addToShopping, cachedNutrition, estimateNutrition, getRecipeState, illustrate, keepNutrition, myPublication,
  patchRecipeState, readCredit, removePhoto, storePhoto, type ImageCredit,
} from "./detail.ts";
import { Assistant, CookingPanel } from "./Cooking.tsx";
import { useKitchen } from "./kitchen.tsx";
import { useFridge } from "./fridgeStore.ts";
import { readAfterCooking, readDevice, readPriceAdjust, readUserPrices, writeAfterCooking, writeUserPrice } from "./local.ts";
import { UnpinDialog } from "./Pinned.tsx";
import { canEncodeWebp, fromBase64, fromFile, fromSvg, fromUrl, PhotoError } from "./photos.ts";
import {
  aiError, NutritionCard, RecipeTags, CommunityCard, type CommunityUi, CostDialog, costLine, creditText, FreeImageDialog,
  type NutritionUi, PersonalNotesCard, PhotoDialog, ReportAiButton,
} from "./RecipeParts.tsx";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, minutes, RecipeNotes, Toast, type ToastMessage, useLoad, useShared } from "./ui.tsx";

const catalog = new PriceCatalog(priceFile as PriceFile);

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

/** Ingrédients tels que les règles partagées les lisent (unité codée ou libre). */
function priced(recipe: Recipe) {
  return recipe.ingredients.map((i) => {
    const r = readIngredient(i);
    return { id: i.id, name: i.name, normalized_name: i.normalized_name, quantity: i.quantity, quantity_max: i.quantity_max, unit: r.unit, customUnit: r.customUnit, note: i.note };
  });
}

function download(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = name;
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

export function RecipeView() {
  const { id = "" } = useParams();
  const { db } = useSession();
  const [load, retry] = useLoad(async () => {
    const [recipe, state] = await Promise.all([getRecipe(db, id), getRecipeState(db, id)]);
    const path = recipe?.image_path ?? recipe?.thumb_path;
    const photo = path ? (await signedUrls(db, [path]))[path] ?? null : null;
    return { recipe, photo, state };
  }, [db, id]);
  return (
    <Loaded load={load} retry={retry}>
      {({ recipe, photo, state }) => <RecipeSheet key={recipe?.id ?? "none"} recipe={recipe} photo={photo} initialState={state} reload={retry} />}
    </Loaded>
  );
}

function RecipeSheet({ recipe, photo, initialState, reload }: {
  recipe: Recipe | null;
  photo: string | null;
  initialState: RecipeState | null;
  reload: () => void;
}) {
  const text = useText();
  const { t, tn, lang } = text;
  const { db, user } = useSession();
  const { prefs, reloadRecipes, recipes: library } = useShared();
  const navigate = useNavigate();
  const heavyAi = readDevice().heavyAi;
  const [servings, setServings] = useState<number | null>(null);
  const [state, setState] = useState<RecipeState | null>(initialState);
  const [toast, setToast] = useState<ToastMessage | null>(null);
  const clearToast = useCallback(() => setToast(null), []);
  const [have, setHave] = useState<Set<string>>(() => new Set());
  const [adding, setAdding] = useState(false);
  const [userPrices, setUserPrices] = useState(readUserPrices);
  const fridge = useFridge();
  const [costOpen, setCostOpen] = useState(false);
  const [askUnpin, setAskUnpin] = useState(false);
  const [photoOpen, setPhotoOpen] = useState(false);
  const [freeOpen, setFreeOpen] = useState(false);
  const [photoBusy, setPhotoBusy] = useState<null | "photo" | "drawing">(null);
  const [nutrition, setNutrition] = useState<NutritionUi>(() => {
    const cached = recipe ? cachedNutrition(recipe) : null;
    return cached ? { status: "ready", value: cached } : { status: "idle" };
  });
  const [enriching, setEnriching] = useState(false);
  const [community, setCommunity] = useState<CommunityUi>({ status: "loading" });
  const [communityTick, setCommunityTick] = useState(0);
  const kitchen = useKitchen();
  const location = useLocation();
  const cookingHere = !!recipe && kitchen.session?.recipeId === recipe.id;

  // Arrivée depuis la mini-barre : panneau ouvert ; en quittant la fiche, il se replie.
  useEffect(() => {
    if (cookingHere && (location.state as { cook?: boolean } | null)?.cook) kitchen.open();
    return () => kitchen.minimize();
  }, [recipe?.id]);

  useEffect(() => {
    if (!recipe) return;
    let alive = true;
    setCommunity({ status: "loading" });
    myPublication(db, recipe.id).then(
      (r) => alive && setCommunity({ status: "ready", ...r }),
      () => alive && setCommunity({ status: "unavailable" }),
    );
    return () => {
      alive = false;
    };
  }, [db, recipe?.id, communityTick]);

  const base = recipe?.servings ?? null;
  const wanted = servings ?? base;
  const ingredients = useMemo(() => (recipe ? priced(recipe) : []), [recipe]);
  const estimator = useMemo(() => new CostEstimator(catalog, userPrices, readPriceAdjust()), [userPrices]);
  const cost = useMemo(() => estimator.recipe(base, ingredients, wanted), [estimator, base, ingredients, wanted]);
  const linePrices = useMemo(() => estimator.recipeLines(base, ingredients, wanted), [estimator, base, ingredients, wanted]);

  if (!recipe) return <p className="notice">{t("recipe.notFound")}</p>;
  const r = recipe;
  const options = { system: prefs.unit_system, lang, recipeServings: base, requestedServings: wanted };
  const credit: ImageCredit | null = readCredit(r.image_credit);
  const hasPhoto = !!(r.image_path || r.thumb_path);
  const names = r.ingredients.map((i) => i.name);
  const householdDiets = prefs.diet_flags.filter((f): f is DietFlag => (DIET_FLAGS as readonly string[]).includes(f));
  const conflicts = dietConflicts(names, householdDiets);
  const invented = /invented|inventée/i.test(r.source_name ?? "");
  const times = [
    ["recipe.prep", r.prep_time], ["recipe.cook", r.cook_time],
    ["recipe.total", r.prep_time === null && r.cook_time === null ? r.total_time : null],
  ] as const;
  const origin = [r.source_name, r.cooked_count > 0 ? tn("detail.cooked", r.cooked_count) : null,
    nutrition.status === "ready" ? t("detail.kcal", { n: nutrition.value.kcal }) : null].filter(Boolean).join(" · ");

  // --- État personnel ---
  const patch = async (columns: Partial<Pick<RecipeState, "is_favorite" | "personal_rating" | "personal_notes" | "pinned_at">>) => {
    const previous = state;
    setState((s) => ({ ...(s ?? emptyState(r.id)), ...columns }));
    try {
      await patchRecipeState(db, user.id, r.id, columns);
      reloadRecipes();
    } catch {
      setState(previous);
      setToast({ text: t("common.saveFailed") });
    }
  };

  // --- Courses ---
  const toggleHave = (ingredientId: string) =>
    setHave((s) => {
      const next = new Set(s);
      if (next.has(ingredientId)) next.delete(ingredientId);
      else next.add(ingredientId);
      return next;
    });
  const addShopping = async () => {
    if (adding) return;
    const selection = recipeSelection({ id: r.id, servings: r.servings, ingredients }, have, wanted ?? 0);
    /** Ingrédients cochés (déjà chez soi) rangés dans Mon frigo ; un échec n'annule pas l'ajout aux courses. */
    const storeOwned = async (): Promise<string> => {
      const owned = ingredients.filter((i) => have.has(i.id)).map((i) => i.name);
      const stored = await fridge.store(owned).catch(() => 0);
      return stored > 0 ? ` ${tn("pantry.stored", stored)}` : "";
    };
    setAdding(true);
    if (!selection) {
      setToast({ text: t("detail.shoppingAllChecked") + await storeOwned() });
      setAdding(false);
      return;
    }
    try {
      const skipped = fridge.skipped([selection]);
      const { list, count } = await addToShopping(db, user.id, selection, t("detail.defaultList"), skipped);
      // Après le calcul de `skipped` : « lait » coché ne doit pas écarter « lait de coco ».
      const note = (skipped.size > 0 ? ` ${tn("pantry.skipped", skipped.size)}` : "") + await storeOwned();
      setToast(count === 0
        ? { text: t("detail.shoppingNothing", { list }) + note }
        : { text: tn("detail.shoppingAdded", count, { list }) + note, action: { label: t("detail.shoppingOpen"), to: "/app/list" } });
    } catch {
      setToast({ text: t("common.saveFailed") });
    }
    setAdding(false);
  };

  // --- Photo ---
  const photoError = (e: unknown) => {
    if (e instanceof PhotoError) {
      return e.code === "NO_WEBP" ? t("photo.noWebp") : e.code === "TOO_LARGE" ? t("photo.tooLarge") : t("photo.unreadable");
    }
    if (e instanceof FunctionError) return aiError(e.code, t);
    return t("photo.uploadFailed");
  };
  const runPhoto = async (kind: "photo" | "drawing", make: () => Promise<{ photo: Blob; thumb: Blob }>, credit: ImageCredit, failure?: string) => {
    setPhotoOpen(false);
    setFreeOpen(false);
    if (!canEncodeWebp()) {
      setToast({ text: t("photo.noWebp") });
      return;
    }
    setPhotoBusy(kind);
    try {
      const { photo, thumb } = await make();
      await storePhoto(db, user.id, r.id, photo, thumb, credit);
      reloadRecipes();
      reload();
    } catch (e) {
      setToast({ text: failure && e instanceof PhotoError ? failure : photoError(e) });
    }
    setPhotoBusy(null);
  };
  const pickFile = (file: File) => runPhoto("photo", () => fromFile(file), { source: "OWN" });
  const useFree = (image: FreeImage) => runPhoto("photo", () => fromUrl(image.url), {
    source: "FREE", author: image.creator, license: image.license, url: image.landingUrl ?? image.url,
  }, t("photo.freeUnavailable"));
  const draw = () => runPhoto("drawing", async () => {
    const image = await illustrate(db, r, lang);
    return "svg" in image ? fromSvg(image.svg) : fromBase64(image.mime, image.data);
  }, { source: "AI" }, t("photo.illustrationFailed"));
  const dropPhoto = async () => {
    setPhotoOpen(false);
    setPhotoBusy("photo");
    try {
      await removePhoto(db, r.id);
      reloadRecipes();
      reload();
    } catch {
      setToast({ text: t("common.saveFailed") });
    }
    setPhotoBusy(null);
  };

  // --- IA avancée ---
  const estimate = async () => {
    if (nutrition.status === "loading") return;
    setNutrition({ status: "loading" });
    try {
      const value = await estimateNutrition(db, r, lang);
      keepNutrition(r, value);
      setNutrition({ status: "ready", value });
    } catch (e) {
      setNutrition({ status: "failed", message: aiError(e instanceof FunctionError ? e.code : "other", t) });
    }
  };
  const chipsOf = (x: { tags: string[]; diet_flags: string[] }) =>
    tagChips(x.tags, x.diet_flags.filter((f): f is DietFlag => (DIET_FLAGS as readonly string[]).includes(f)), names, (d) => t(`diet.${d}`));
  const undoTags = async (change: TagsChange) => {
    setToast(null);
    try {
      await undoEnrichment(db, r.id, change);
      reloadRecipes();
      reload();
    } catch {
      setToast({ text: t("common.saveFailed") });
    }
  };
  const suggestTags = async () => {
    if (enriching) return;
    setEnriching(true);
    try {
      const known = tagsByFrequency(library.status === "ready" ? library.data.map((x) => x.tags) : []);
      const change = await enrichRecipe(db, r.id, known, lang);
      const before = new Set(change ? chipsOf(change.before).map((c) => tagKey(c.text)) : []);
      const added = change ? chipsOf(change.after).filter((c) => !before.has(tagKey(c.text))).length : 0;
      setToast(change && added > 0
        ? { text: tn("ai.tagsAdded", added), action: { label: t("plan.undo"), run: () => undoTags(change) } }
        : { text: t("ai.tagsNone") });
      reloadRecipes();
      reload();
    } catch (e) {
      setToast({ text: aiError(e instanceof FunctionError ? e.code : "other", t) });
    }
    setEnriching(false);
  };

  // --- Partage, export, suppression ---
  const share = async () => {
    const body = recipeText(r, wanted, {
      servings: (n) => tn("price.people", n),
      ingredients: t("recipe.ingredients"),
      steps: t("recipe.steps"),
      notes: t("recipe.notes"),
      source: (s) => `${t("recipe.source")} : ${s}`,
    }, lang, prefs.unit_system);
    if (typeof navigator.share === "function" && matchMedia("(pointer: coarse)").matches) {
      try {
        await navigator.share({ title: r.title, text: body });
        return;
      } catch (e) {
        if ((e as Error).name === "AbortError") return;
      }
    }
    try {
      await navigator.clipboard.writeText(body);
      setToast({ text: t("detail.copied") });
    } catch {
      setToast({ text: t("common.saveFailed") });
    }
  };
  const exportOne = async () => {
    try {
      const file = await exportRecipes(db, [r.id], lang);
      download(file.blob, file.name);
      setToast({ text: file.missingPhotos > 0 ? t("select.missingPhotos", { n: file.missingPhotos }) : t("detail.exported") });
    } catch {
      setToast({ text: t("select.exportFailed") });
    }
  };
  const remove = async () => {
    if (!window.confirm(t("recipe.deleteConfirm", { title: r.title }))) return;
    try {
      await deleteRecipe(db, r.id);
      reloadRecipes();
      navigate("/app/recipes");
    } catch {
      setToast({ text: t("common.saveFailed") });
    }
  };

  const favorite = state?.is_favorite === true;
  const pinned = !!state?.pinned_at;
  const sessionServings = cookingHere ? kitchen.session?.servings ?? wanted : wanted;
  const cookLine = (i: Ingredient) => {
    const q = quantityText(i, { ...options, requestedServings: sessionServings });
    return [q, i.name, i.note ? `(${i.note})` : ""].filter(Boolean).join(" ");
  };
  // Reprise : cuisine en cours ici, sinon progression enregistrée (téléphone, autre onglet).
  const savedStep = !cookingHere && state?.cooking_active && state.cooking_step !== null
    ? Math.min(state.cooking_step, Math.max(r.steps.length - 1, 0))
    : null;
  const startCooking = (step: number, servingsAt: number | null) => kitchen.start(r.id, r.title, step, servingsAt);
  const cookFinished = (message: string, cooked: boolean) => {
    setToast({ text: message });
    setState((s) => (s ? { ...s, cooking_active: false, cooking_step: null, cooking_servings: null } : s));
    if (cooked && pinned) {
      const choice = readAfterCooking();
      if (choice === "ASK") setAskUnpin(true);
      else if (choice === "UNPIN") void patch({ pinned_at: null });
    }
    reload();
  };
  return (
    <article className="recipe">
      <p><Link to="/app/recipes">← {t("nav.recipes")}</Link></p>
      <div className="recipe-top">
        <div className="photo-box">
          {photo ? <img className="recipe-photo" src={photo} alt="" /> : <div className="recipe-photo empty" aria-hidden="true">🍲</div>}
          {photoBusy && <div className="photo-busy" role="status">{photoBusy === "drawing" ? t("photo.drawing") : t("photo.busy")}</div>}
          {!photoBusy && !hasPhoto && (
            <button className="btn ghost small photo-shortcut" type="button" onClick={() => setFreeOpen(true)}>{t("photo.free")}</button>
          )}
        </div>
        <div>
          {origin && <p className="muted small">{origin}</p>}
          <h1>{r.title}</h1>
          <RecipeTags chips={chipsOf(r)} suggesting={enriching} onSuggest={heavyAi ? suggestTags : undefined} />
          {conflicts.length > 0 && (
            <p className="notice small">{t("detail.notForHousehold", { diets: conflicts.map((d) => t(`diet.${d}`)).join(", ") })}</p>
          )}
          <dl className="facts">
            {times.filter(([, v]) => v).map(([k, v]) => (
              <div key={k}><dt>{t(k)}</dt><dd>{minutes(t, v)}</dd></div>
            ))}
            {r.difficulty && ["EASY", "MEDIUM", "HARD"].includes(r.difficulty) && (
              <div><dt>{t("detail.difficulty")}</dt><dd>{t(`difficulty.${r.difficulty as "EASY" | "MEDIUM" | "HARD"}`)}</dd></div>
            )}
          </dl>
          {r.description && <p className="lead">{r.description}</p>}
          <div className="btn-row">
            <button className={pinned ? "btn ghost small pin on" : "btn ghost small pin"} type="button" aria-pressed={pinned}
              onClick={() => patch({ pinned_at: pinned ? null : new Date().toISOString() })}>
              📌 {pinned ? t("pinned.on") : t("pinned.pin")}
            </button>
            <button className={favorite ? "btn ghost small fav on" : "btn ghost small fav"} type="button" aria-pressed={favorite}
              onClick={() => patch({ is_favorite: !favorite })}>
              {favorite ? "♥ " + t("detail.favoriteRemove") : "♡ " + t("detail.favoriteAdd")}
            </button>
            <button className="btn ghost small" type="button" onClick={() => setPhotoOpen(true)} disabled={!!photoBusy}>📷 {t("photo.title")}</button>
            <Link className="btn ghost small" to={`/app/recipes/${r.id}/edit`}>{t("common.edit")}</Link>
            {/* Actions rares dans un menu : sur téléphone, six boutons repoussaient les ingrédients (revue 2026-12-14). */}
            <details className="more-menu">
              <summary className="btn ghost small" aria-label={t("detail.more")}>⋯</summary>
              <div className="more-menu-list" onClick={(e) => ((e.currentTarget.parentElement as HTMLDetailsElement).open = false)}>
                <button type="button" onClick={share}>{t("detail.shareText")}</button>
                <button type="button" onClick={exportOne}>{t("detail.export")}</button>
                <button className="danger" type="button" onClick={remove}>{t("common.delete")}</button>
              </div>
            </details>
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
                <span>{tn("common.servings", wanted)}</span>
                <button type="button" aria-label={t("recipe.more")} disabled={wanted >= 100} onClick={() => setServings(wanted + 1)}>+</button>
              </div>
            )}
          </div>
          {r.ingredients.length === 0 && <p className="muted">{t("detail.noIngredients")}</p>}
          {groups(r.ingredients).map(([group, items], index) => (
            <div key={index}>
              {group && <h3 className="group">{group}</h3>}
              <ul className="ingredients">
                {items.map((i) => {
                  const q = quantityText(i, options);
                  const price = linePrices.get(i.id);
                  return (
                    <li key={i.id} className={have.has(i.id) ? "have" : undefined}>
                      <label>
                        <input type="checkbox" checked={have.has(i.id)} onChange={() => toggleHave(i.id)} aria-label={`${t("detail.have")} : ${i.name}`} />
                        <span>
                          {q && <strong>{q}</strong>} {i.name}
                          {i.note && <span className="muted">, {i.note}</span>}
                        </span>
                        {price?.kind === "ESTIMATED" && <span className="muted small line-price">{formatEuro(price.cost, lang)}</span>}
                      </label>
                    </li>
                  );
                })}
              </ul>
            </div>
          ))}
          {r.ingredients.length > 0 && (
            <div className="shopping-add">
              <p className="muted small">{t(
                have.size === 0 ? "detail.shoppingHint" : fridge.enabled ? "detail.shoppingHintFridge" : "detail.shoppingHintChecked",
              )}</p>
              <button className="btn primary small" type="button" disabled={adding} onClick={addShopping}>
                🛒 {t("detail.shoppingAdd")}
              </button>
              {cost.estimated > 0 && (
                <p className="cost-line">
                  <button className="link-btn" type="button" onClick={() => setCostOpen(true)}>{costLine(cost, text)}</button>
                  <span className="muted small"> · {t("price.coverage", { done: cost.estimated, all: cost.considered })}</span>
                </p>
              )}
              <NutritionCard nutrition={nutrition} onEstimate={heavyAi ? estimate : undefined} />
            </div>
          )}
        </section>
        <section>
          <h2>{t("recipe.steps")}</h2>
          {r.steps.length === 0 && <p className="muted">{t("detail.noSteps")}</p>}
          {r.steps.length > 0 && (
            <div className="btn-row cook-start">
              {cookingHere && (
                <button className="btn primary" type="button" onClick={kitchen.open}>
                  🍳 {t("cook.resume", { n: (kitchen.session?.step ?? 0) + 1 })}
                </button>
              )}
              {savedStep !== null && (
                <button className="btn primary" type="button" onClick={() => startCooking(savedStep, state?.cooking_servings ?? wanted)}>
                  🍳 {t("cook.resume", { n: savedStep + 1 })}
                </button>
              )}
              {!cookingHere && (
                <button className={savedStep !== null ? "btn ghost" : "btn primary"} type="button" onClick={() => startCooking(0, wanted)}>
                  {savedStep !== null ? t("cook.start") : `🍳 ${t("cook.start")}`}
                </button>
              )}
            </div>
          )}
          {heavyAi && !(cookingHere && kitchen.panelOpen) && (
            <div className="recipe-assistant">
              <Assistant recipe={r} stepIndex={null} kitchen={kitchen} onRecipeChanged={reload}
                onStep={(step) => startCooking(step, wanted)} onServings={setServings} />
            </div>
          )}
          <ol className="steps-list">
            {r.steps.map((s) => (
              <li key={s.id}>
                <p>{stepWithQuantities(s.text, r.ingredients, options)}</p>
                {s.timer_seconds && <p className="muted small">⏱ {t("recipe.timer", { t: timer(s.timer_seconds) })}</p>}
              </li>
            ))}
          </ol>
          <RecipeNotes notes={r.notes} />
          {(r.source_url || r.source_name) && (
            <p className="muted small">
              {t("recipe.source")} :{" "}
              {r.source_url
                ? <a href={r.source_url} target="_blank" rel="noopener noreferrer nofollow">{r.source_name || hostOf(r.source_url)}</a>
                : r.source_name}
            </p>
          )}
        </section>
      </div>

      <div className="recipe-extras">
        <PersonalNotesCard state={state} onRate={(stars) => patch({ personal_rating: stars })}
          onSaveNotes={(notes) => patch({ personal_notes: notes })} />
        <CommunityCard ui={community} recipe={r} onRetry={() => setCommunityTick((n) => n + 1)} onMessage={(text) => setToast({ text })} />
      </div>

      <div className="provenance muted small">
        {hasPhoto && credit?.source === "FREE" && <p>{creditText(credit, t)}</p>}
        {hasPhoto && credit?.source === "AI" && (
          <p>{t("ai.illustrationLabel")} · <ReportAiButton kind="ILLUSTRATION" recipe={r} onDone={(m) => setToast({ text: m })} /></p>
        )}
        {!invented && r.origin === "IMPORTED" && (
          <p>{t("ai.importLabel")} · <ReportAiButton kind="RECIPE" recipe={r} onDone={(m) => setToast({ text: m })} /></p>
        )}
        {invented && <p>{t("ai.recipeLabel")} · <ReportAiButton kind="RECIPE" recipe={r} onDone={(m) => setToast({ text: m })} /></p>}
      </div>

      <RecipeExtras recipe={r} servings={wanted ?? prefs.default_servings} />

      {costOpen && (
        <CostDialog estimate={cost} userPrices={userPrices} onClose={() => setCostOpen(false)}
          onSetPrice={(key, value) => setUserPrices(writeUserPrice(key, value))} />
      )}
      {photoOpen && (
        <PhotoDialog hasPhoto={hasPhoto} heavyAi={heavyAi} onClose={() => setPhotoOpen(false)} onPick={pickFile}
          onFree={() => {
            setPhotoOpen(false);
            setFreeOpen(true);
          }}
          onIllustrate={draw} onRemove={dropPhoto} />
      )}
      {freeOpen && (
        <FreeImageDialog title={r.title} language={(r.language ?? lang).toLowerCase()} onPick={useFree} onClose={() => setFreeOpen(false)} />
      )}
      {cookingHere && kitchen.panelOpen && r.steps.length > 0 && (
        <CookingPanel recipe={r} kitchen={kitchen} heavyAi={heavyAi} line={cookLine}
          stepText={(s) => stepWithQuantities(s.text, r.ingredients, { ...options, requestedServings: sessionServings })} onFinished={cookFinished}
          onRecipeChanged={reload} />
      )}
      {askUnpin && (
        <UnpinDialog title={r.title} onDismiss={() => setAskUnpin(false)}
          onAnswer={(unpin, remember) => {
            setAskUnpin(false);
            if (remember) writeAfterCooking(unpin ? "UNPIN" : "KEEP");
            if (unpin) void patch({ pinned_at: null });
          }} />
      )}
      <Toast message={toast} onDone={clearToast} />
    </article>
  );
}

function emptyState(recipeId: string): RecipeState {
  return {
    id: "", recipe_id: recipeId, is_favorite: false, personal_rating: null, personal_notes: null, last_cooked_at: null,
    cooking_active: false, cooking_step: null, cooking_servings: null, checked_ingredient_ids: [],
    pinned_at: null,
  };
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
