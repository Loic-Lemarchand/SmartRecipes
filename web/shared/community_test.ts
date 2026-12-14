// Mêmes cas que CommunityBrowseDtosTest et CommunityDtosTest (application).
import { deepStrictEqual, strictEqual as assertEquals } from "node:assert";
import {
  card, categoryRows, copyAttribution, discoverFeed, errorFromDatabase, errorFromFunction, feedWithoutBlocked, publicContent,
  rowsWithoutBlocked,
} from "./community.ts";

const content = JSON.parse(`{"format":1,"title":"Crêpes de Mamie","description":null,"servings":4,"prep_time":10,"cook_time":15,
  "total_time":25,"difficulty":"EASY","cuisine":null,"tags":["dessert","œufs"],"diet_flags":["VEGETARIAN","X"],
  "language":"fr","origin":"IMPORTED","source_url":"https://www.marmiton.org/crepes","source_name":"marmiton.org",
  "ingredients":[{"group_name":null,"quantity":250,"quantity_max":null,"unit":"G","name":"farine","note":null},
                 {"group_name":"Garniture","quantity":3,"quantity_max":4,"unit":"pots","name":"confiture","note":"au choix"},
                 {"name":"  "}],
  "steps":[{"text":"Mélanger.","timer_seconds":null},{"text":"Cuire.","timer_seconds":120},"Servir."],
  "thumb_path":"v/a_thumb.webp","source_updated_at":"2026-11-04T10:00:00Z"}`);

Deno.test("contenu public lu avec tolérance", () => {
  const c = publicContent(content, "Crêpes");
  assertEquals(c.title, "Crêpes de Mamie");
  assertEquals(c.ingredients.length, 2);
  assertEquals(c.ingredients[0].quantity, 250);
  assertEquals(c.ingredients[1].unit, "pots");
  assertEquals(c.ingredients[1].group, "Garniture");
  deepStrictEqual(c.steps.map((s) => s.text), ["Mélanger.", "Cuire.", "Servir."]);
  assertEquals(c.steps[1].timer_seconds, 120);
  assertEquals(c.thumb_path, "v/a_thumb.webp");
  assertEquals(publicContent(null, "Recette").title, "Recette");
});

Deno.test("attribution de la copie privée", () => {
  assertEquals(copyAttribution("marie", "marmiton.org", "fr"), "D’après @marie · marmiton.org");
  assertEquals(copyAttribution(null, null, "fr"), "D’après la communauté");
  assertEquals(copyAttribution("marie", null, "en"), "From @marie");
});

const row = (key: string | null, label: string | null, tag: string | null, section: string | null, title: string) =>
  card({ family_id: "f", family_title: "F", variant_id: title, title, category_key: key, category_label: label, category_tag: tag, section });

Deno.test("catégories et Découvrir regroupés dans l'ordre reçu", () => {
  const categories = categoryRows([row("desserts", "Desserts", "dessert", null, "a"), row("desserts", "Desserts", "dessert", null, "b"),
    row("plats", "Plats", "plat", null, "c")]);
  deepStrictEqual(categories.map((c) => c.key), ["desserts", "plats"]);
  deepStrictEqual(categories[0].cards.map((c) => c.title), ["a", "b"]);
  assertEquals(categories[0].tag, "dessert");
  const feed = discoverFeed([row(null, null, null, "for_you", "x"), row(null, null, null, "new", "y")]);
  deepStrictEqual(feed.forYou.map((c) => c.title), ["x"]);
  deepStrictEqual(feed.newest.map((c) => c.title), ["y"]);
  assertEquals(feed.popularToday.length + feed.popularWeek.length, 0);
  assertEquals(row(null, null, null, null, "z").variant_count, 1);
});

Deno.test("auteurs masqués retirés des listes", () => {
  const a = { ...row("d", "D", "d", "new", "a"), author_pseudo: "Marie" };
  const b = { ...row("d", "D", "d", "new", "b"), author_pseudo: "paul" };
  const blocked = new Set(["marie"]);
  deepStrictEqual(rowsWithoutBlocked(categoryRows([a, b]), blocked)[0].cards.map((c) => c.title), ["b"]);
  deepStrictEqual(rowsWithoutBlocked(categoryRows([a]), blocked), []);
  deepStrictEqual(feedWithoutBlocked(discoverFeed([a, b]), blocked).newest.map((c) => c.title), ["b"]);
});

Deno.test("erreurs de la fonction et des RPC", () => {
  assertEquals(errorFromFunction("PUBLISH_LIMIT", null), "LIMIT");
  assertEquals(errorFromFunction("CONTENT_INCOMPLETE", "steps"), "NEED_STEPS");
  assertEquals(errorFromFunction("AI_TIMEOUT", null), "AI");
  assertEquals(errorFromFunction("PUBLISH_FAILED", "db_submit"), "UNKNOWN");
  assertEquals(errorFromDatabase("pseudo_taken null"), "PSEUDO_TAKEN");
  assertEquals(errorFromDatabase("P0001 pseudo_reserved"), "PSEUDO_RESERVED");
  assertEquals(errorFromDatabase(null), "UNKNOWN");
});
