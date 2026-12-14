// functions/admin/community.test.ts — publication par lot depuis la console.

import { assertEquals, assertRejects } from "std/assert";
import { AppError } from "../_shared/errors.ts";
import { type AdminDeps, handleAdmin } from "./index.ts";
import { type ImportArgs, NS_LOT_IMPORT, uuidV5 } from "./community.ts";

const ADMIN = "aaaaaaaa-0000-4000-8000-000000000001";
const FAMILY = "dddddddd-0000-4000-8000-000000000004";

function fakeDeps(opts: { isAdmin?: boolean } = {}) {
  const calls: string[] = [];
  const submitted: ImportArgs[] = [];
  const deps: AdminDeps = {
    requireAdmin: (jwt) =>
      jwt === "ok" && opts.isAdmin !== false ? Promise.resolve(ADMIN) : Promise.reject(new AppError("FORBIDDEN")),
    target: () => Promise.resolve(null),
    setBan: () => Promise.resolve(),
    sendReset: () => Promise.resolve(),
    deleteUser: () => Promise.resolve(),
    log: (_a, action, target, details) => {
      calls.push(`log:${action}:${target}:${details.source_key ?? ""}`);
      return Promise.resolve();
    },
    familyCandidates: (title) => {
      calls.push(`candidates:${title}`);
      return Promise.resolve([{ id: FAMILY, title: "Crêpes", similarity: 0.8, variant_count: 2 }]);
    },
    submit: (args) => {
      submitted.push(args);
      return Promise.resolve({ variant_id: "v1", version_id: "w1", status: "VERIFIED" });
    },
  };
  return { deps, calls, submitted };
}

const content = () => ({
  format: 1, title: " Crêpes de froment ", description: "", servings: 4, prep_time: 10, cook_time: 20,
  total_time: 30, difficulty: "EASY", cuisine: "française", tags: ["Dessert", "rapide", "végétarien"],
  diet_flags: ["VEGETARIAN", "VEGAN"], language: "fr", origin: "CREATED",
  source_url: "https://exemple.fr/crepes", source_name: "L'Académie du Goût",
  ingredients: [
    { group_name: null, quantity: 250, quantity_max: null, unit: "G", name: "farine", note: null },
    { group_name: null, quantity: 4, quantity_max: null, unit: null, name: "œufs", note: null },
    { group_name: null, quantity: 50, quantity_max: null, unit: "CL", name: "lait", note: null },
  ],
  steps: [{ text: "Mélangez.", timer_seconds: null }, { text: "Cuisez.", timer_seconds: 120 }],
  thumb_path: "quelqu-un/photo.webp", image_credit: { author: "x", license: null, url: null },
  source_updated_at: "2026-12-12T10:00:00Z",
});

const importBody = (over: Record<string, unknown> = {}) => ({
  action: "community_import", source_key: "l-academie-du-gout:10061_2", family_id: null, family_title: null,
  ai_score: 0.9, content: content(), ...over,
});

async function code(p: Promise<unknown>): Promise<string> {
  const e = await assertRejects(() => p);
  return (e as AppError).code;
}

Deno.test("publier : verrou administrateur d'abord, rien n'est écrit sans lui", async () => {
  const { deps, calls, submitted } = fakeDeps({ isAdmin: false });
  assertEquals(await code(handleAdmin("ok", importBody(), deps)), "FORBIDDEN");
  assertEquals(calls, []);
  assertEquals(submitted, []);
});

Deno.test("publier : contenu nettoyé, champs serveur imposés, journalisé", async () => {
  const { deps, calls, submitted } = fakeDeps();
  const res = await handleAdmin("ok", importBody(), deps);
  assertEquals(submitted.length, 1);
  const args = submitted[0];
  assertEquals(args.author, ADMIN);
  assertEquals(args.familyId, null);
  assertEquals(args.familyTitle, "Crêpes de froment");
  assertEquals(args.aiScore, 0.9);
  assertEquals(args.content.title, "Crêpes de froment");
  assertEquals(args.content.description, null);
  assertEquals(args.content.origin, "IMPORTED");
  assertEquals(args.content.thumb_path, null);
  assertEquals(args.content.image_credit, null);
  // Des œufs et du lait : végan retiré (l'étiquette aussi), végétarien gardé.
  assertEquals(args.content.diet_flags, ["VEGETARIAN"]);
  assertEquals(args.content.tags.includes("végan"), false);
  assertEquals(res.status, "VERIFIED");
  assertEquals(calls, [`log:community.import:null:l-academie-du-gout:10061_2`]);
});

Deno.test("publier deux fois la même source : même identifiant de recette source", async () => {
  const { deps, submitted } = fakeDeps();
  await handleAdmin("ok", importBody(), deps);
  await handleAdmin("ok", importBody({ family_id: FAMILY, family_title: "Crêpes" }), deps);
  assertEquals(submitted[0].sourceRecipeId, submitted[1].sourceRecipeId);
  assertEquals(submitted[0].sourceRecipeId, await uuidV5(NS_LOT_IMPORT, "l-academie-du-gout:10061_2"));
  assertEquals(submitted[1].familyId, FAMILY);
  const other = fakeDeps();
  await handleAdmin("ok", importBody({ source_key: "l-academie-du-gout:10181_2" }), other.deps);
  assertEquals(other.submitted[0].sourceRecipeId === submitted[0].sourceRecipeId, false);
});

Deno.test("publier : contenu hors bornes ou incomplet refusé", async () => {
  const { deps, submitted } = fakeDeps();
  const twoIngredients = { ...content(), ingredients: content().ingredients.slice(0, 2) };
  assertEquals(await code(handleAdmin("ok", importBody({ content: twoIngredients }), deps)), "INVALID_INPUT");
  assertEquals(await code(handleAdmin("ok", importBody({ content: { ...content(), servings: 0 } }), deps)), "INVALID_INPUT");
  assertEquals(await code(handleAdmin("ok", importBody({ content: { ...content(), difficulty: "FACILE" } }), deps)),
    "INVALID_INPUT");
  const unitAlone = { ...content(), ingredients: [...content().ingredients,
    { group_name: null, quantity: null, quantity_max: null, unit: "G", name: "sel", note: null }] };
  assertEquals(await code(handleAdmin("ok", importBody({ content: unitAlone }), deps)), "INVALID_INPUT");
  assertEquals(await code(handleAdmin("ok", importBody({ source_key: "../autre" }), deps)), "INVALID_INPUT");
  assertEquals(await code(handleAdmin("ok", importBody({ ai_score: 2 }), deps)), "INVALID_INPUT");
  assertEquals(submitted, []);
});

Deno.test("plats proches : titre transmis, aucune écriture", async () => {
  const { deps, calls, submitted } = fakeDeps();
  const res = await handleAdmin("ok", { action: "community_candidates", title: "Crêpes" }, deps);
  assertEquals((res.candidates as unknown[]).length, 1);
  assertEquals(calls, ["candidates:Crêpes"]);
  assertEquals(submitted, []);
  assertEquals(await code(handleAdmin("ok", { action: "community_candidates", title: "" }, deps)), "INVALID_INPUT");
});
