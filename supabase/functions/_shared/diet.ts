// functions/_shared/diet.ts
// Garde-fou des régimes (2026-11-09) : l'essai automatique a montré une quiche aux lardons marquée
// « sans porc » (PORK_FREE) par l'IA. Un régime contredit par un ingrédient est retiré, quel que soit
// le modèle. Retirer un régime n'est jamais dangereux (au pire, un régime vrai n'est pas affiché) ;
// en afficher un faux peut l'être (allergie, religion). Les listes privilégient donc le retrait.

const fold = (text: string) => text.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase();
const words = (list: string) => list.split("|").map(fold);

const PORK = words(
  "porc|lardon|lard|jambon|bacon|saucisse|saucisson|chorizo|pancetta|guanciale|coppa|rillettes|andouille|boudin|" +
    "mortadelle|prosciutto|speck|chipolata|pork|ham|sausage|pepperoni|salami",
);
const MEAT_FISH = [
  ...PORK,
  ...words(
    "poulet|volaille|boeuf|veau|agneau|mouton|canard|dinde|lapin|viande|steak|escalope|magret|foie|gibier|" +
      "merguez|poisson|saumon|thon|cabillaud|colin|merlu|truite|sardine|anchois|maquereau|crevette|gambas|moule|" +
      "calamar|seiche|poulpe|crabe|homard|langoustine|saint-jacques|huitre|surimi|gelatine|fond de veau|nuoc mam|" +
      "sauce poisson|chicken|beef|veal|lamb|duck|turkey|meat|fish|salmon|tuna|cod|shrimp|prawn|anchovy|gelatin|" +
      "oyster|squid",
  ),
];
const LACTOSE = words(
  "lait|creme|beurre|fromage|yaourt|yogourt|gruyere|parmesan|mozzarella|feta|mascarpone|ricotta|emmental|comte|" +
    "chevre|roquefort|camembert|brie|raclette|reblochon|lactose|milk|cream|butter|cheese|yogurt",
);
const ANIMAL = [...MEAT_FISH, ...LACTOSE, ...words("oeuf|œuf|jaune d'oeuf|miel|egg|honey")];
const GLUTEN = words(
  "farine|pate brisee|pate feuilletee|pate sablee|pate a pizza|pates|spaghetti|tagliatelle|penne|lasagne|pain|" +
    "brioche|semoule|boulgour|couscous|ble|orge|seigle|epeautre|biscuit|chapelure|croissant|nouilles|sauce soja|" +
    "biere|flour|pasta|bread|noodle|wheat|barley|rye|breadcrumb",
);
const NUTS = words(
  "noix|amande|noisette|cajou|pistache|arachide|cacahuete|pecan|macadamia|praline|nut|almond|peanut|hazelnut|" +
    "cashew|walnut|pistachio",
);

/** Formes qui contiennent un mot listé sans en être, par régime (lait de coco, noix de muscade…). */
const NOT_DAIRY = words(
  "lait de coco|lait d'amande|lait de soja|lait d'avoine|lait de riz|lait vegetal|creme de coco|creme vegetale|" +
    "creme de soja|beurre de cacahuete|beurre d'arachide|beurre vegetal|fromage vegetal|yaourt vegetal|" +
    "yaourt de soja|coconut milk|almond milk|oat milk|soy milk|peanut butter|coconut cream",
);
const NOT_NUT = words("noix de muscade|noix de coco|noix de beurre|nutmeg|coconut|butternut|doughnut");
const NOT_GLUTEN = words(
  "farine de riz|farine de mais|farine de sarrasin|farine de chataigne|farine de pois chiche|farine de coco|" +
    "farine d'amande|rice flour|corn flour",
);

const escape = (w: string) => w.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

function mentions(ingredient: string, list: readonly string[], except: readonly string[]): boolean {
  let text = ` ${fold(ingredient)} `;
  for (const e of except) text = text.split(e).join(" ");
  // Mot entier, pluriel en « s » ou « x » toléré (« lardons », « noix »).
  return list.some((w) => new RegExp(`(^|[^\\p{L}])${escape(w)}[sx]?(?=[^\\p{L}]|$)`, "u").test(text));
}

const CONTRADICTED_BY: Record<string, { list: readonly string[]; except: readonly string[] }> = {
  PORK_FREE: { list: PORK, except: [] },
  VEGETARIAN: { list: MEAT_FISH, except: [] },
  VEGAN: { list: ANIMAL, except: NOT_DAIRY },
  LACTOSE_FREE: { list: LACTOSE, except: NOT_DAIRY },
  GLUTEN_FREE: { list: GLUTEN, except: NOT_GLUTEN },
  NUT_FREE: { list: NUTS, except: NOT_NUT },
};

/** Régimes de [flags] qu'aucun ingrédient ne contredit. */
export function safeDietFlags<T extends string>(flags: readonly T[], ingredients: readonly string[]): T[] {
  return flags.filter((flag) => {
    const rule = CONTRADICTED_BY[flag];
    return !rule || !ingredients.some((i) => mentions(i, rule.list, rule.except));
  });
}

/** Étiquettes de régime (« sans porc », « végétarien »…) retirées quand le régime est contredit. */
const DIET_TAG_FLAG: Record<string, string> = {
  "vegetarien": "VEGETARIAN",
  "vegan": "VEGAN",
  "sans gluten": "GLUTEN_FREE",
  "sans lactose": "LACTOSE_FREE",
  "sans porc": "PORK_FREE",
  "sans noix": "NUT_FREE",
  "vegetarian": "VEGETARIAN",
  "gluten free": "GLUTEN_FREE",
  "gluten-free": "GLUTEN_FREE",
  "lactose free": "LACTOSE_FREE",
  "dairy free": "LACTOSE_FREE",
};

export function safeDietTags(tags: readonly string[], ingredients: readonly string[]): string[] {
  return tags.filter((tag) => {
    const flag = DIET_TAG_FLAG[fold(tag)];
    return !flag || safeDietFlags([flag], ingredients).length === 1;
  });
}
