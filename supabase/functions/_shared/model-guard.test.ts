// Garde-fou de coût : seuls des modèles bon marché, listés, peuvent être appelés.
import { assert, assertEquals } from "std/assert";
import {
  ALLOWED_MODELS,
  allowedOnly,
  isAllowedModel,
  MAX_INPUT_PER_M,
  MAX_OUTPUT_PER_M,
  MAX_PER_IMAGE,
} from "./model-guard.ts";
import { FALLBACK_MODELS, LIGHT_MODELS, modelChain } from "./gemini.ts";
import { IMAGE_FALLBACK_MODELS, imageModelChain } from "./gemini-image.ts";
import { DEFAULT_DEEPSEEK_MODEL } from "./deepseek.ts";
import { DEFAULT_MAMMOUTH_LIGHT_MODEL, DEFAULT_MAMMOUTH_MODEL } from "./mammouth.ts";
import { DEFAULT_WORKERS_AI_MODEL } from "./workersai.ts";

Deno.test("aucun modèle autorisé ne dépasse les plafonds de prix", () => {
  for (const [model, price] of Object.entries(ALLOWED_MODELS)) {
    assert(price.input <= MAX_INPUT_PER_M, `${model} entrée`);
    assert(price.output <= MAX_OUTPUT_PER_M, `${model} sortie`);
    assert((price.perImage ?? 0) <= MAX_PER_IMAGE, `${model} image`);
  }
});

Deno.test("les modèles chers, alias et versions pro sont refusés", () => {
  for (const model of ["gemini-flash-latest", "gemini-3-flash", "gemini-3.8-flash", "gemini-2.5-pro", "gemini-3-pro-image-preview", "deepseek-reasoner"]) {
    assert(!isAllowedModel(model), model);
  }
  assertEquals(allowedOnly(["gemini-2.5-flash", "gemini-3-flash"]), { allowed: ["gemini-2.5-flash"], blocked: ["gemini-3-flash"] });
});

Deno.test("toutes les chaînes par défaut ne contiennent que des modèles autorisés", () => {
  for (const model of [...FALLBACK_MODELS, ...LIGHT_MODELS, ...IMAGE_FALLBACK_MODELS, DEFAULT_DEEPSEEK_MODEL, DEFAULT_MAMMOUTH_MODEL, DEFAULT_MAMMOUTH_LIGHT_MODEL, DEFAULT_WORKERS_AI_MODEL]) {
    assert(isAllowedModel(model), model);
  }
  assert(imageModelChain("gemini-3-pro-image-preview").every(isAllowedModel));
  assert(modelChain("gemini-flash-latest").every(isAllowedModel));
});

Deno.test("chaque gamme a son modèle adapté en tête", () => {
  assertEquals(modelChain(undefined, "standard", undefined)[0], "gemini-2.5-flash");
  assertEquals(modelChain(undefined, "light", undefined)[0], "gemini-2.5-flash-lite");
  assertEquals(imageModelChain(undefined)[0], "gemini-2.5-flash-image");
});
