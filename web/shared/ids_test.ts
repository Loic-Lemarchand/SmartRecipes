// Mêmes vecteurs que DeterministicIdsTest.
import { strictEqual as assertEquals } from "node:assert";
import { collectionRecipeId, userRecipeStateId, uuidV5 } from "./ids.ts";

Deno.test("vecteur public RFC : python.org dans NAMESPACE_DNS", async () => {
  assertEquals(await uuidV5("6ba7b810-9dad-11d1-80b4-00c04fd430c8", "python.org"), "886313e1-3b8a-5372-9b90-0c9aee199e5d");
});

Deno.test("états et liens de collection : vecteurs de l'application", async () => {
  const recipe = "22222222-2222-4222-8222-222222222222";
  assertEquals(await userRecipeStateId("11111111-1111-4111-8111-111111111111", recipe), "4724a2df-7760-581e-b82e-a6c0f464e7ac");
  assertEquals(await collectionRecipeId("33333333-3333-4333-8333-333333333333", recipe), "3689fe6f-e069-5fb3-8716-3acda2734787");
});
