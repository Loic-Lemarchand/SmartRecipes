// Liste de courses : LA liste (celle de la famille si l'utilisateur en a une), par rayon.
import { useEffect, useState, type FormEvent } from "react";
import { AISLES, formatQuantity, readUnit } from "@shared/ingredients.ts";
import { addManualItem, listItems, mainList, removeItems, setChecked, type ShoppingItem, type ShoppingList } from "./data.ts";
import { useSession } from "./session.tsx";
import { useText } from "./text.ts";
import { Loaded, useLoad, useShared } from "./ui.tsx";

const DEFAULT_NAME = { fr: "Ma liste", en: "My list" };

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
        {({ list, items }) => <ListBody list={list} items={items} onChange={(next) => set({ list, items: next })} />}
      </Loaded>
    </>
  );
}

function ListBody({ list, items, onChange }: { list: ShoppingList; items: ShoppingItem[]; onChange: (items: ShoppingItem[]) => void }) {
  const { t, lang } = useText();
  const { db, user } = useSession();
  const { prefs } = useShared();
  const [name, setName] = useState("");

  const guard = async (previous: ShoppingItem[], action: () => Promise<unknown>) => {
    try {
      await action();
    } catch {
      onChange(previous);
      window.alert(t("common.saveFailed"));
    }
  };

  const add = async (e: FormEvent) => {
    e.preventDefault();
    const clean = name.trim();
    if (!clean) return;
    setName("");
    try {
      const item = await addManualItem(db, user.id, list.id, clean);
      onChange([...items, item]);
    } catch {
      setName(clean);
      window.alert(t("common.saveFailed"));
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

  const quantity = (i: ShoppingItem) => {
    const { unit, custom } = readUnit(i.unit);
    return formatQuantity(i.quantity, unit, { system: prefs.unit_system, lang, customUnit: custom });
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
      <button className="icon" type="button" aria-label={t("common.remove")} title={t("common.remove")} onClick={() => remove([i.id])}>×</button>
    </li>
  );

  const open = items.filter((i) => !i.is_checked);
  const checked = items.filter((i) => i.is_checked);
  return (
    <>
      {list.household_id && <p className="muted">{t("list.family")}</p>}
      <form className="inline-form" onSubmit={add}>
        <input aria-label={t("list.add")} placeholder={t("list.addPlaceholder")} value={name} maxLength={120} onChange={(e) => setName(e.target.value)} />
        <button className="btn primary small" type="submit" disabled={!name.trim()}>{t("common.add")}</button>
      </form>
      {items.length === 0 && <p className="notice">{t("list.empty")}</p>}
      {AISLES.map((aisle) => {
        const inAisle = open.filter((i) => i.aisle === aisle);
        if (inAisle.length === 0) return null;
        return (
          <section key={aisle} className="aisle">
            <h2>{t(`aisle.${aisle}`)}</h2>
            <ul className="items">{inAisle.map(row)}</ul>
          </section>
        );
      })}
      {checked.length > 0 && (
        <section className="aisle">
          <h2>{t("list.inCart")}</h2>
          <ul className="items">{checked.map(row)}</ul>
        </section>
      )}
      {items.length > 0 && (
        <div className="btn-row">
          {checked.length > 0 && (
            <button className="btn ghost small" type="button" onClick={() => remove(checked.map((i) => i.id))}>{t("list.removeChecked")}</button>
          )}
          <button className="btn ghost small danger" type="button"
            onClick={() => window.confirm(t("list.clearConfirm")) && remove(items.map((i) => i.id))}>
            {t("list.clear")}
          </button>
        </div>
      )}
    </>
  );
}
