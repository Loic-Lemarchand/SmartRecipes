// Liste de courses : LA liste (celle de la famille si l'utilisateur en a une), par rayon, dans
// l'ordre de « mon magasin ». Comme l'application (W11) : saisie « 500 g de farine », modifier un
// article, ajouter des recettes, ordre des rayons, coût estimé, partager la liste.
import { useEffect, useMemo, useState, type FormEvent } from "react";
import priceFile from "../../../../shared/src/main/resources/ingredient_prices_fr.json";
import { type Aisle, formatQuantity, normalizeIngredientName, readUnit } from "@shared/ingredients.ts";
import { completeOrder, editText, itemLine, MAX_ITEM_NAME, moveAisle, shoppingText } from "@shared/listing.ts";
import { CostEstimator, PriceCatalog, type PriceFile } from "@shared/pricing.ts";
import { recipeSelection, type Selection } from "@shared/shopping.ts";
import {
  addManualItem, editItem, FunctionError, listItems, mainList, removeItems, setChecked, type ShoppingItem, type ShoppingList, tidyList,
} from "./data.ts";
import { addToShopping, recipesIngredients } from "./detail.ts";
import { useFridge } from "./fridgeStore.ts";
import { readAisleOrder, readPriceAdjust, readUserPrices, writeAisleOrder, writeUserPrice } from "./local.ts";
import { CostDialog, costLine } from "./RecipeParts.tsx";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, Loading, matches, Modal, Toast, type ToastMessage, useLoad, useShared } from "./ui.tsx";

export const DEFAULT_NAME = { fr: "Ma liste", en: "My list" };
const catalog = new PriceCatalog(priceFile as PriceFile);

/** Recharge quand l'onglet revient au premier plan (la famille a pu cocher entre-temps). */
export function useRefreshOnFocus(reload: () => void) {
  useEffect(() => {
    const onVisible = () => document.visibilityState === "visible" && reload();
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [reload]);
}

export function Shopping() {
  const { t, lang } = useText();
  const { db, user } = useSession();
  const [load, retry, set] = useLoad(async () => {
    const list = await mainList(db, user.id, DEFAULT_NAME[lang]);
    return { list, items: await listItems(db, list.id) };
  }, [db, user.id]);
  useRefreshOnFocus(retry);

  return (
    <>
      <h1>{t("list.title")}</h1>
      <Loaded load={load} retry={retry}>
        {({ list, items }) => (
          <ListBody list={list} items={items} reload={retry} onChange={(next) => set({ list, items: next })} />
        )}
      </Loaded>
    </>
  );
}

function ListBody({ list, items, onChange, reload }: {
  list: ShoppingList;
  items: ShoppingItem[];
  onChange: (items: ShoppingItem[]) => void;
  reload: () => void;
}) {
  const text = useText();
  const { t, tn, lang } = text;
  const { db, user } = useSession();
  const { prefs } = useShared();
  const [name, setName] = useState("");
  const [editing, setEditing] = useState<ShoppingItem | null>(null);
  const [picking, setPicking] = useState(false);
  const [ordering, setOrdering] = useState(false);
  const [costOpen, setCostOpen] = useState(false);
  const [order, setOrder] = useState(() => completeOrder(readAisleOrder()));
  const [userPrices, setUserPrices] = useState(readUserPrices);
  const [toast, setToast] = useState<ToastMessage | null>(null);
  const [tidying, setTidying] = useState(false);
  const fridge = useFridge();

  // « Ranger avec l'IA » : doublons regroupés, noms nettoyés, rayons ; la liste reste telle quelle si l'IA échoue.
  const tidy = async () => {
    setTidying(true);
    try {
      const result = await tidyList(db, list.id, lang);
      setToast({
        text: result.merged > 0
          ? t("list.tidiedMerged", { what: tn("list.duplicates", result.merged) })
          : t(result.updated > 0 ? "list.tidiedUpdated" : "list.alreadyTidy"),
      });
      reload();
    } catch (e) {
      const code = e instanceof FunctionError ? e.code : "";
      setToast({ text: t(code === "QUOTA_EXCEEDED" ? "import.err.QUOTA_EXCEEDED" : "list.tidyUnavailable") });
    } finally {
      setTidying(false);
    }
  };

  const guard = async (previous: ShoppingItem[], action: () => Promise<unknown>) => {
    try {
      await action();
    } catch {
      onChange(previous);
      setToast({ text: t("common.saveFailed") });
    }
  };

  const add = async (e: FormEvent) => {
    e.preventDefault();
    const typed = name;
    if (!typed.trim()) return;
    setName("");
    try {
      const item = await addManualItem(db, user.id, list.id, typed);
      if (item) onChange([...items, item]);
    } catch {
      setName(typed);
      setToast({ text: t("common.saveFailed") });
    }
  };

  const toggle = (item: ShoppingItem) => {
    const next = items.map((i) => (i.id === item.id ? { ...i, is_checked: !i.is_checked } : i));
    onChange(next);
    void guard(items, () => setChecked(db, item.id, !item.is_checked));
  };

  const remove = (ids: string[]) => {
    onChange(items.filter((i) => !ids.includes(i.id)));
    void guard(items, () => removeItems(db, ids));
  };

  /** Retirer (ou vider) : les articles cochés, achetés, vont dans Mon frigo si le réglage est actif. */
  const removeAndStore = async (ids: string[]) => {
    const bought = items.filter((i) => ids.includes(i.id) && i.is_checked).map((i) => i.name);
    remove(ids);
    try {
      const stored = await fridge.store(bought);
      if (stored > 0) setToast({ text: tn("pantry.stored", stored), action: { label: t("fridge.title"), to: "/app/fridge" } });
    } catch {
      // Mon frigo n'a pas pu être mis à jour : la liste, elle, l'est.
    }
  };

  const saveEdit = async (item: ShoppingItem, typed: string) => {
    const updated = await editItem(db, item, typed);
    if (updated) onChange(items.map((i) => (i.id === item.id ? updated : i)));
  };

  const quantity = (i: ShoppingItem) => {
    const { unit, custom } = readUnit(i.unit);
    return formatQuantity(i.quantity, unit, { system: prefs.unit_system, lang, customUnit: custom });
  };

  const open = items.filter((i) => !i.is_checked);
  const checked = items.filter((i) => i.is_checked);
  const sections = order.map((aisle) => [aisle, open.filter((i) => i.aisle === aisle)] as const).filter(([, l]) => l.length > 0);

  const estimator = useMemo(() => new CostEstimator(catalog, userPrices, readPriceAdjust()), [userPrices]);
  const cost = useMemo(() => estimator.shopping(open.map((i) => ({
    id: i.id, name: i.name, normalizedName: normalizeIngredientName(i.name),
    quantity: i.quantity === null ? null : Number(i.quantity), unit: readUnit(i.unit).unit, isChecked: false,
  }))), [estimator, open]);

  const share = async () => {
    const body = shoppingText(t("list.shareTitle"), sections.map(([aisle, inAisle]) => [
      t(`aisle.${aisle}`), inAisle.map((i) => itemLine(quantity(i), i.name, i.note)),
    ]));
    if (!body) return;
    if (navigator.share) {
      try {
        await navigator.share({ title: t("list.shareTitle"), text: body });
        return;
      } catch (e) {
        if (e instanceof DOMException && e.name === "AbortError") return;
      }
    }
    try {
      await navigator.clipboard.writeText(body);
      setToast({ text: t("list.copied") });
    } catch {
      setToast({ text: t("list.copyFailed") });
    }
  };

  const changeOrder = (next: Aisle[] | null) => {
    writeAisleOrder(next);
    setOrder(next ?? completeOrder([]));
  };

  const row = (i: ShoppingItem) => (
    <li key={i.id} className={i.is_checked ? "item done" : "item"}>
      <label>
        <input type="checkbox" checked={i.is_checked} onChange={() => toggle(i)} aria-label={t("list.check", { name: i.name })} />
        <span>
          {quantity(i) && <strong>{quantity(i)} </strong>}
          {i.name}
          {i.note && <span className="muted">, {i.note}</span>}
          {i.in_pantry && <span className="tag">{t("list.pantry")}</span>}
        </span>
      </label>
      <button className="icon" type="button" aria-label={t("list.editItem", { name: i.name })} title={t("common.edit")}
        onClick={() => setEditing(i)}>✎</button>
      <button className="icon" type="button" aria-label={t("common.remove")} title={t("common.remove")} onClick={() => remove([i.id])}>×</button>
    </li>
  );

  return (
    <>
      {list.household_id && <p className="muted">{t("list.family")}</p>}
      <div className="btn-row list-actions">
        <button className="btn small" type="button" onClick={() => setPicking(true)}>{t("list.addRecipes")}</button>
        <button className="btn ghost small" type="button" onClick={() => setOrdering(true)}>{t("list.order")}</button>
        {open.length > 0 && <button className="btn ghost small" type="button" onClick={share}>{t("list.share")}</button>}
        {open.length > 1 && (
          <button className="btn ghost small" type="button" disabled={tidying} onClick={tidy}>
            {t(tidying ? "list.tidying" : "list.tidy")}
          </button>
        )}
      </div>
      <form className="inline-form" onSubmit={add}>
        <input aria-label={t("list.add")} placeholder={t("list.addPlaceholder")} value={name} maxLength={MAX_ITEM_NAME}
          onChange={(e) => setName(e.target.value)} />
        <button className="btn primary small" type="submit" disabled={!name.trim()}>{t("common.add")}</button>
      </form>
      {items.length === 0 && <p className="notice">{t("list.empty")}</p>}
      {open.length > 0 && (
        <p className="list-summary muted small">
          {tn("list.toBuy", open.length)}
          {cost.estimated > 0 && (
            <>
              {" · "}
              <button className="link-btn small" type="button" onClick={() => setCostOpen(true)}>{costLine(cost, text)}</button>
            </>
          )}
        </p>
      )}
      {sections.map(([aisle, inAisle]) => (
        <section key={aisle} className="aisle">
          <h2>{t(`aisle.${aisle}`)}</h2>
          <ul className="items">{inAisle.map(row)}</ul>
        </section>
      ))}
      {checked.length > 0 && (
        <section className="aisle">
          <h2>{t("list.inCart")}</h2>
          <ul className="items">{checked.map(row)}</ul>
        </section>
      )}
      {items.length > 0 && (
        <div className="btn-row">
          {checked.length > 0 && (
            <button className="btn ghost small" type="button" onClick={() => void removeAndStore(checked.map((i) => i.id))}>{t("list.removeChecked")}</button>
          )}
          <button className="btn ghost small danger" type="button"
            onClick={() => window.confirm(t("list.clearConfirm")) && void removeAndStore(items.map((i) => i.id))}>
            {t("list.clear")}
          </button>
        </div>
      )}

      {editing && <EditItem item={editing} onClose={() => setEditing(null)} onSave={saveEdit} />}
      {picking && (
        <AddRecipes
          onClose={() => setPicking(false)}
          onAdded={(message) => {
            setPicking(false);
            setToast({ text: message });
            reload();
          }}
        />
      )}
      {ordering && <AisleOrderDialog order={order} onChange={changeOrder} onClose={() => setOrdering(false)} />}
      {costOpen && (
        <CostDialog estimate={cost} userPrices={userPrices} onClose={() => setCostOpen(false)}
          onSetPrice={(key, value) => setUserPrices(writeUserPrice(key, value))} />
      )}
      <Toast message={toast} onDone={() => setToast(null)} />
    </>
  );
}

/** « Modifier l'article » : une seule saisie, relue comme un ajout à la main. */
function EditItem({ item, onSave, onClose }: {
  item: ShoppingItem;
  onSave: (item: ShoppingItem, text: string) => Promise<void>;
  onClose: () => void;
}) {
  const { t, lang } = useText();
  const [value, setValue] = useState(() => editText({ name: item.name, quantity: item.quantity === null ? null : Number(item.quantity), unit: readUnit(item.unit).unit }, lang));
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!value.trim()) {
      setError(t("list.editEmpty"));
      return;
    }
    setBusy(true);
    try {
      await onSave(item, value);
      onClose();
    } catch {
      setError(t("common.saveFailed"));
      setBusy(false);
    }
  };

  return (
    <Modal title={t("list.editTitle")} onClose={onClose}>
      <form className="form" onSubmit={submit}>
        <label>
          <span className="muted small">{t("list.editHint")}</span>
          <input autoFocus value={value} maxLength={MAX_ITEM_NAME} onChange={(e) => setValue(e.target.value)} />
        </label>
        {error && <p className="error" role="alert">{error}</p>}
        <div className="btn-row">
          <button className="btn ghost" type="button" onClick={onClose}>{t("common.cancel")}</button>
          <button className="btn primary" type="submit" disabled={busy}>{t("common.edit")}</button>
        </div>
      </form>
    </Modal>
  );
}

/** « Ajouter des recettes » : leurs ingrédients, à leurs portions, fusionnés dans LA liste. */
function AddRecipes({ onClose, onAdded }: { onClose: () => void; onAdded: (message: string) => void }) {
  const { t, tn } = useText();
  const { db, user } = useSession();
  const { recipes } = useShared();
  const fridge = useFridge();
  const [query, setQuery] = useState("");
  const [chosen, setChosen] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const all = recipes.status === "ready" ? recipes.data.filter((r) => r.hasContent) : [];
  const found = all.filter((r) => matches(r.title, query)).sort((a, b) => a.title.localeCompare(b.title));

  const toggle = (id: string) => setChosen((s) => {
    const next = new Set(s);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    return next;
  });

  const add = async () => {
    setBusy(true);
    setError(null);
    try {
      const picked = all.filter((r) => chosen.has(r.id));
      const ingredients = await recipesIngredients(db, picked.map((r) => r.id));
      const selections = picked.flatMap((r): Selection[] => {
        const s = recipeSelection({ id: r.id, servings: r.servings, ingredients: ingredients.get(r.id) ?? [] }, new Set(), r.servings ?? 1);
        return s ? [s] : [];
      });
      if (selections.length === 0) {
        setError(t("list.noIngredients"));
        setBusy(false);
        return;
      }
      const skipped = fridge.skipped(selections);
      const { list, count } = await addToShopping(db, user.id, selections, t("detail.defaultList"), skipped);
      const text = count === 0 ? t("detail.shoppingNothing", { list }) : tn("detail.shoppingAdded", count, { list });
      onAdded(skipped.size > 0 ? `${text} ${tn("pantry.skipped", skipped.size)}` : text);
    } catch {
      setError(t("common.saveFailed"));
      setBusy(false);
    }
  };

  return (
    <Modal title={t("list.pickRecipes")} onClose={onClose} wide>
      <input type="search" value={query} placeholder={t("picker.placeholder")} aria-label={t("picker.placeholder")}
        onChange={(e) => setQuery(e.target.value)} />
      {recipes.status === "loading" && <Loading />}
      {recipes.status === "ready" && (found.length === 0
        ? <p className="muted">{t("picker.none")}</p>
        : (
          <ul className="checklist pick-recipes">
            {found.map((r) => (
              <li key={r.id}>
                <label>
                  <input type="checkbox" checked={chosen.has(r.id)} onChange={() => toggle(r.id)} />
                  <span>{r.title}</span>
                  {r.servings && <span className="muted small">{tn("list.servings", r.servings)}</span>}
                </label>
              </li>
            ))}
          </ul>
        ))}
      {error && <p className="error" role="alert">{error}</p>}
      <div className="btn-row">
        <button className="btn ghost" type="button" onClick={onClose}>{t("common.cancel")}</button>
        <button className="btn primary" type="button" disabled={chosen.size === 0 || busy} onClick={add}>
          {chosen.size === 0 ? t("list.addRecipes") : tn("list.addN", chosen.size)}
        </button>
      </div>
    </Modal>
  );
}

/** Ordre des rayons de « mon magasin », gardé dans ce navigateur. */
function AisleOrderDialog({ order, onChange, onClose }: {
  order: Aisle[];
  onChange: (order: Aisle[] | null) => void;
  onClose: () => void;
}) {
  const { t } = useText();
  return (
    <Modal title={t("list.order")} onClose={onClose}>
      <p className="muted">{t("list.orderDetail")}</p>
      <ol className="aisle-order">
        {order.map((aisle, index) => {
          const label = t(`aisle.${aisle}`);
          return (
            <li key={aisle}>
              <span>{label}</span>
              <button className="icon" type="button" disabled={index === 0} aria-label={t("list.orderUp", { aisle: label })}
                title={t("list.orderUp", { aisle: label })} onClick={() => onChange(moveAisle(order, aisle, -1))}>↑</button>
              <button className="icon" type="button" disabled={index === order.length - 1} aria-label={t("list.orderDown", { aisle: label })}
                title={t("list.orderDown", { aisle: label })} onClick={() => onChange(moveAisle(order, aisle, 1))}>↓</button>
            </li>
          );
        })}
      </ol>
      <div className="btn-row">
        <button className="btn ghost" type="button" onClick={() => onChange(null)}>{t("list.orderReset")}</button>
        <button className="btn primary" type="button" onClick={onClose}>{t("common.close")}</button>
      </div>
    </Modal>
  );
}
