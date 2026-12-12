// Aller-retour texte ↔ contenu sur un vrai lot (si LOT_DIR est fourni) : la console ne doit rien perdre.
import { assertEquals } from "jsr:@std/assert@1";
import { ingredientsFromText, ingredientsToText, stepsFromText, stepsToText } from "../../web/shared/lot.ts";

// Sans --allow-env ni LOT_DIR, le test est ignoré.
const dir = (() => { try { return Deno.env.get("LOT_DIR"); } catch { return undefined; } })();
Deno.test({ name: "aller-retour sur le lot", ignore: !dir, fn: async () => {
  let n = 0;
  for await (const e of Deno.readDir(`${dir}/recettes`)) {
    const f = JSON.parse(await Deno.readTextFile(`${dir}/recettes/${e.name}`));
    assertEquals(ingredientsFromText(ingredientsToText(f.content.ingredients)), f.content.ingredients, e.name);
    assertEquals(stepsFromText(stepsToText(f.content.steps)), f.content.steps, e.name);
    n++;
  }
  console.log(`${n} recettes relues`);
} });
