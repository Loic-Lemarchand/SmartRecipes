// Liste de courses côté écran, reprise de l'application : saisie à la main (ManualEntry), texte
// proposé pour modifier un article (EditShoppingItem.editText), ordre des rayons de « mon magasin »
// (AisleOrder) et texte partagé (PlainTextShare.shopping). Tests : listing_test.ts (mêmes cas).
import { AISLES, type Aisle, formatQuantity, type Lang, normalizeIngredientName, type UnitCode } from "./ingredients.ts";
import { parseQuantity } from "./quantity.ts";

/** Longueur maximale du nom d'un article (AddManualShoppingItem.MAX_NAME). */
export const MAX_ITEM_NAME = 120;

export interface ManualEntry {
  name: string;
  normalizedName: string;
  quantity: number | null;
  unit: UnitCode | null;
}

/**
 * « 2 citrons », « 500 g de farine » : quantité et unité séparées du nom. Une unité hors catalogue
 * (« 2 pots de yaourt ») garde la saisie entière. Null si la saisie est vide.
 */
export function manualEntry(text: string): ManualEntry | null {
  const clean = text.trim().slice(0, MAX_ITEM_NAME);
  if (!clean) return null;
  const parsed = parseQuantity(clean);
  const split = parsed.quantity !== null && parsed.customUnit === null && parsed.name.trim() !== "";
  const name = split ? parsed.name.trim() : clean;
  return {
    name,
    normalizedName: normalizeIngredientName(name),
    quantity: split ? parsed.quantity : null,
    unit: split ? parsed.unit : null,
  };
}

/** Texte proposé dans le champ « Modifier » : « 200 g farine », « 3 citrons », « sel ». */
export function editText(item: { name: string; quantity: number | null; unit: UnitCode | null }, lang: Lang = "fr"): string {
  return [formatQuantity(item.quantity, item.unit, { system: "METRIC", lang }), item.name]
    .filter((s) => s.trim() !== "")
    .join(" ");
}

/** Tous les rayons, une fois chacun : ceux de `order` d'abord, les autres dans l'ordre par défaut. */
export function completeOrder(order: readonly string[]): Aisle[] {
  const known = order.filter((a): a is Aisle => (AISLES as readonly string[]).includes(a));
  return [...new Set<Aisle>([...known, ...AISLES])];
}

/** `aisle` déplacé d'une place vers le haut (`by` = -1) ou vers le bas (+1). */
export function moveAisle(order: Aisle[], aisle: Aisle, by: number): Aisle[] {
  const from = order.indexOf(aisle);
  const to = from + by;
  if (from < 0 || to < 0 || to >= order.length) return order;
  const next = [...order];
  next.splice(to, 0, ...next.splice(from, 1));
  return next;
}

/** Texte brut de la liste (rayons vides omis) ; null s'il n'y a rien à acheter. */
export function shoppingText(title: string, sections: [string, string[]][]): string | null {
  const filled = sections.filter(([, lines]) => lines.length > 0);
  if (filled.length === 0) return null;
  const out = [title];
  for (const [aisle, lines] of filled) {
    out.push("", aisle, ...lines.map((l) => `- ${l}`));
  }
  return out.join("\n");
}

/** Ligne d'un article partagé : « 2 citrons », « 500 g farine bio ». */
export function itemLine(quantity: string, name: string, note: string | null): string {
  return [quantity, name.trim(), note?.trim() ?? ""].filter((s) => s !== "").join(" ");
}

// ---------------------------------------------------------------------------------------------
// « Ranger avec l'IA » (TidyShoppingList.apply) : dans chaque groupe rendu par `tidy-shopping-list`,
// le premier article est gardé et mis à jour, les autres sont supprimés. Seuls les articles à
// acheter issus de recettes sont envoyés (les cochés et les saisis à la main restent tels quels).

/** Un article de la liste rangée et les articles qu'il remplace (le premier est conservé). */
export interface TidyGroup {
  ids: string[];
  name: string;
  quantity: number | null;
  unit: string | null;
  aisle: Aisle;
  note: string | null;
}

export interface TidyItem {
  id: string;
  name: string;
  normalized_key: string;
  quantity: number | null;
  unit: string | null;
  aisle: Aisle;
  note: string | null;
  source_recipe_ids: string[];
}

/** Au plus ce nombre d'articles par appel (MAX_ITEMS de la fonction). */
export const TIDY_MAX_ITEMS = 150;

/** Articles à réécrire et articles à supprimer pour appliquer les groupes. */
export function applyTidy(items: TidyItem[], groups: TidyGroup[]): { save: TidyItem[]; remove: string[] } {
  const byId = new Map(items.map((i) => [i.id, i]));
  const save: TidyItem[] = [];
  const remove: string[] = [];
  for (const group of groups) {
    const members = group.ids.map((id) => byId.get(id)).filter((i): i is TidyItem => i !== undefined);
    const keep = members[0];
    if (!keep) continue;
    const updated: TidyItem = {
      ...keep,
      name: group.name,
      normalized_key: normalizeIngredientName(group.name),
      quantity: group.quantity,
      unit: group.unit,
      aisle: AISLES.includes(group.aisle) ? group.aisle : keep.aisle,
      note: group.note,
      source_recipe_ids: [...new Set(members.flatMap((m) => m.source_recipe_ids))],
    };
    if (JSON.stringify(updated) !== JSON.stringify(keep)) save.push(updated);
    remove.push(...members.slice(1).map((m) => m.id));
  }
  return { save, remove };
}
