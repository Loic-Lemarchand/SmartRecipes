// Mêmes cas que AssistantReplyTest et RecipeSubstitutionTest (application).
import { deepStrictEqual, strictEqual as assertEquals } from "node:assert";
import { historyFor, replyActions, rewrittenNumbers, substitutedLines } from "./assistant.ts";
import type { SourceIngredient, SourceStep } from "./editor.ts";

Deno.test("Assistant : chaque type converti, numéros en index, inconnus et incomplets ignorés", () => {
  const actions = replyActions("", [
    { type: "timer", seconds: 90, label: "  Repos  " },
    {
      type: "substitute", ingredient: 2, replacement: " 80 g d'huile ",
      steps: [{ step: 3, text: " Chauffer l'huile " }, { step: 0, text: "hors recette" }],
    },
    { type: "shopping", item: "20 cl de crème" },
    { type: "teleport" },
    { type: "timer", label: "Sans durée" },
  ]);
  deepStrictEqual(actions, [
    { type: "timer", seconds: 90, label: "Repos" },
    { type: "substitute", ingredientIndex: 1, replacement: "80 g d'huile", steps: new Map([[2, "Chauffer l'huile"]]) },
    { type: "shopping", item: "20 cl de crème" },
  ]);
  deepStrictEqual(replyActions("", [{ type: "step", step: 3 }, { type: "servings", servings: 6 }, { type: "oven", temperature_c: 180 }]), [
    { type: "step", stepIndex: 2 },
    { type: "servings", servings: 6 },
    { type: "oven", temperatureC: 180, preheatSeconds: 600 },
  ]);
});

Deno.test("Assistant : serveur sans actions = minuteur deviné ; liste vide = rien ; doublons et 3 au plus", () => {
  deepStrictEqual(replyActions("Laissez cuire 12 minutes.", undefined), [{ type: "timer", seconds: 720, label: "" }]);
  deepStrictEqual(replyActions("Laissez cuire 12 minutes.", []), []);
  const many = replyActions("", [
    { type: "timer", seconds: 60, label: "a" },
    { type: "timer", seconds: 60, label: "b" },
    { type: "shopping", item: "x" },
    { type: "step", step: 1 },
    { type: "step", step: 2 },
  ]);
  deepStrictEqual(many.map((a) => a.type), ["timer", "shopping", "step"]);
});

Deno.test("Assistant : historique limité aux 4 derniers échanges complets", () => {
  const h = [1, 2, 3, 4, 5].map((n) => ({ question: `q${n}`, answer: `r${n}` }));
  deepStrictEqual(historyFor([...h, { question: "q6", answer: "" }]).map((e) => e.question), ["q2", "q3", "q4", "q5"]);
});

const ing = (id: string, position: number, name: string): SourceIngredient => ({
  id, position, group_name: null, quantity: null, quantity_max: null, unit: null, name, note: null, original_text: name,
});
const step = (id: string, position: number, text: string): SourceStep => ({ id, position, text, timer_seconds: null });
const recipe = {
  ingredients: [ing("i2", 1, "beurre"), ing("i1", 0, "farine")],
  steps: [step("s2", 1, "Verser le beurre fondu"), step("s1", 0, "Fondre le beurre")],
};

Deno.test("Remplacement : ingrédient et étapes réécrites, identifiants gardés", () => {
  const out = substitutedLines(recipe, 1, " 80 g d'huile neutre ", new Map([[0, "Chauffer l'huile"], [7, "x"]]), false, "fr")!;
  deepStrictEqual(out.ingredients.map((l) => [l.text, l.sourceId]), [["farine", "i1"], ["80 g d'huile neutre", "i2"]]);
  deepStrictEqual(out.steps.map((l) => [l.text, l.sourceId]), [["Chauffer l'huile", "s1"], ["Verser le beurre fondu", "s2"]]);
  assertEquals(substitutedLines(recipe, 5, "huile", new Map(), false, "fr"), null);
  assertEquals(substitutedLines(recipe, 0, "  ", new Map(), false, "fr"), null);
});

Deno.test("Remplacement dans une copie : aucune ligne ne garde l'identifiant de l'originale", () => {
  const out = substitutedLines(recipe, 0, "farine de riz", new Map(), true, "fr")!;
  deepStrictEqual([...out.ingredients, ...out.steps].map((l) => l.sourceId), [null, null, null, null]);
  assertEquals(out.ingredients[0].text, "farine de riz");
});

Deno.test("Remplacement : numéros des étapes réécrites existantes", () => {
  deepStrictEqual(rewrittenNumbers(new Map([[3, "a"], [0, "b"], [9, "c"]]), 4), [1, 4]);
});
