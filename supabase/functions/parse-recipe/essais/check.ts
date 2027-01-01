// Notation des essais d'import : ce que l'utilisateur verrait après l'import, comparé à l'attendu.
// Les quantités sont relues comme le fait l'application (QuantityParser, porté dans web/shared).

import { resolveUnit } from "../../../../web/shared/ingredients.ts";
import { parseQuantity } from "../../../../web/shared/quantity.ts";
import type { ParsedRecipe } from "../schema.ts";
import type { Expected, PageCase, RecipeCheck } from "./pages.ts";

interface Line {
  quantity: number | null;
  unit: string | null;
  name: string;
  /** Unité sans quantité, gardée en note par l'import (« poignée »). */
  note: string;
}

/** Codes d'unité de l'application, tels qu'affichés (français, anglais). */
const LABELS: Record<string, string[]> = {
  TSP: ["c. à c.", "tsp"], TBSP: ["c. à s.", "tbsp"], CLOVE: ["gousse", "clove"], PACKET: ["sachet", "packet"],
  PINCH: ["pincée", "pinch"], CAN: ["boîte", "can"], SLICE: ["tranche", "slice"], BUNCH: ["botte", "bunch"],
};

type RecipeLike = Pick<ParsedRecipe, "title" | "servings" | "prep_time" | "cook_time" | "total_time" | "ingredients" | "steps" | "notes">;

function shown(i: { quantity: number | null; unit: string | null; name: string; note: string | null }): Line {
  const note = (i.note ?? "").split(",")[0];
  if (i.quantity !== null) return { quantity: i.quantity, unit: i.unit ? resolveUnit(i.unit) ?? i.unit : null, name: i.name, note };
  const p = parseQuantity(i.name);
  return { quantity: p.quantity, unit: p.unit ?? p.customUnit, name: p.name || i.name, note };
}

const near = (a: number | null, b: number | null) => a === b || (a !== null && b !== null && Math.abs(a - b) < 0.011);

/**
 * Écarts entre une recette importée et l'attendu ; vide si tout est juste. [loose] : lecture par
 * l'IA, qui peut couper « sel et poivre » en deux ou déduire un temps absent de la source.
 */
export function recipeProblems(expected: RecipeCheck, r: RecipeLike, loose = false): string[] {
  const out: string[] = [];
  const same = (label: string, got: unknown, want: unknown) => {
    if (want !== undefined && got !== want) out.push(`${label} : ${got} au lieu de ${want}`);
  };
  if (!expected.title.test(r.title ?? "")) out.push(`titre : « ${r.title} »`);
  same("personnes", r.servings, expected.servings);
  same("préparation", r.prep_time, expected.prep);
  same("cuisson", r.cook_time, expected.cook);
  same("total", r.total_time, expected.total);
  if (r.steps.length < expected.steps[0] || r.steps.length > expected.steps[1]) {
    out.push(`${r.steps.length} étapes au lieu de ${expected.steps.join(" à ")}`);
  }
  const lines = r.ingredients.map(shown);
  const extra = loose ? 1 : 0;
  const count = expected.count ?? expected.ing.length;
  if (lines.length > count + extra) out.push(`${lines.length} ingrédients au lieu de ${count}`);
  for (const [quantity, unit, name] of expected.ing) {
    const wrong = (line: Line): string[] => {
      const labels = LABELS[line.unit ?? ""] ?? [(line.unit ?? "").toLowerCase()];
      return [
        ...(quantity === "any" || near(line.quantity, quantity) ? [] : [`${line.name} : ${line.quantity} au lieu de ${quantity}`]),
        // « 3 | gousses d'ail » s'affiche comme « 3 gousses | ail ».
        ...(!unit || labels.some((l) => unit.test(l)) || unit.test(line.name.split(" ")[0]) || unit.test(line.note) ? [] : [`${line.name} : unité ${line.unit}`]),
      ];
    };
    // Un même ingrédient peut servir deux fois (sucre de la pâte, sucre du glaçage) : la ligne la plus proche.
    const named = lines.filter((l) => name.test(l.name));
    // « sel et poivre » lu en deux ingrédients.
    if (named.length === 0 && loose && quantity === null) named.push(...lines.filter((l) => /sel|poivre/i.test(l.name)));
    // « oignon piqué de 2 clous de girofle » : le girofle, sans quantité attendue, peut rester dans la note de l'oignon.
    if (named.length === 0 && loose && quantity === "any" && r.ingredients.some((i) => name.test(i.note ?? ""))) continue;
    if (named.length === 0) out.push(`ingrédient absent : ${name.source}`);
    else out.push(...named.map(wrong).sort((x, y) => x.length - y.length)[0]);
  }
  for (const note of expected.notes ?? []) {
    if (!note.test(r.notes ?? "")) out.push(`note absente : ${note.source}`);
    if (r.steps.some((s) => note.test(s.text))) out.push(`note parmi les étapes : ${note.source}`);
  }
  const texts = [r.title ?? "", ...r.ingredients.map((i) => i.name), ...r.steps.map((s) => s.text), r.notes ?? ""];
  const dirty = texts.find((t) => /&#?\w+;|<\/?[a-z]+[^>]*>|\uFFFD/i.test(t));
  if (dirty !== undefined) out.push(`texte mal nettoyé : « ${dirty.slice(0, 80)} »`);
  return out;
}

/**
 * Écarts dans le texte donné à l'IA : chaque quantité doit être sur la même ligne que SON
 * ingrédient, et sur aucune ligne partagée avec un autre. Sans IA, c'est ce qui dépend de notre code.
 */
export function sourceProblems(expected: readonly Expected[], source: string): string[] {
  const lines = source.split("\n");
  const out: string[] = [];
  for (const [quantity, , name, written] of expected) {
    const own = lines.filter((l) => name.test(l) && !expected.some((e) => e[2] !== name && e[2].test(l)));
    const amount = written === undefined ? null : new RegExp(`(?<![\\d,./])${written.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")}(?![\\d,/])`);
    const ok = quantity === null || amount === null ? own.some((l) => !/\d/.test(l)) : own.some((l) => amount.test(l));
    if (!ok) out.push(`« ${name.source} » sans sa quantité (${written ?? "aucune"}) sur sa ligne : ${JSON.stringify(own.slice(0, 3))}`);
  }
  if (/&#?\w+;|\uFFFD/.test(source)) out.push(`texte mal décodé : ${source.match(/.{0,30}(?:&#?\w+;|\uFFFD).{0,20}/)?.[0]}`);
  return out;
}

/** Réseau simulé d'une page d'essai : la page, et ses adresses annexes. */
export const pageHttp = (page: PageCase) => (url: string): Promise<Response> => {
  const extra = page.extra?.[url];
  if (extra !== undefined) return Promise.resolve(new Response(extra));
  return Promise.resolve(new Response(page.html, { headers: { "Content-Type": page.contentType ?? "text/html; charset=utf-8" } }));
};

/** Base simulée : quota accordé, aucun enregistrement. */
export function fakeAdmin(calls: string[] = []) {
  return {
    from: () => ({ insert: () => Promise.resolve({ error: null }) }),
    rpc: (name: string) => {
      calls.push(name);
      return Promise.resolve({ data: [{ allowed: true, used: 1 }], error: null });
    },
    // deno-lint-ignore no-explicit-any
  } as any;
}

/** Attendu d'un cas de supabase/selftest/cases/local-import.json, dont les expressions sont du texte. */
// deno-lint-ignore no-explicit-any
export function textExpectation(e: any): RecipeCheck {
  const re = (v: { re: string; flags: string } | null) => v && new RegExp(v.re, v.flags.includes("i") ? v.flags : `${v.flags}i`);
  return {
    title: e.title ? re(e.title)! : e.titleNot ? new RegExp(`^(?!.*(?:${e.titleNot.re}))`, "i") : /./,
    servings: e.servings,
    prep: e.prep,
    cook: e.cook,
    total: e.total,
    steps: e.steps,
    count: e.count,
    notes: e.notes?.map((n: { re: string; flags: string }) => re(n)!),
    // Dans ces cas, une quantité nulle veut dire « non vérifiée ».
    ing: e.ing.map(([q, u, n]: [number | null, never, never]) => [q ?? "any", re(u), re(n)!] as const),
  };
}
