// Quantités décalées d'une ligne à l'import (retour de Loïc du 2026-12-22) : la page écrit le nom
// puis la quantité (« oranges – 3 »).
import { assert, assertEquals } from "std/assert";
import { handleParse } from "./index.ts";
import { systemPrompt } from "./prompt.ts";
import { plainText } from "./text.ts";

for (const key of ["MAMMOUTH_API_KEY", "DEEPSEEK_API_KEY", "CLOUDFLARE_AI_TOKEN"]) Deno.env.delete(key);
Deno.env.set("GEMINI_API_KEY", "test");

const PAGE = `<html lang="fr"><head><title>Canard</title><style>li { color: red }</style></head><body>
<h1>Cuisses de canard à l'orange</h1><p>Personnes : 4</p>
<h3>Ingrédients:</h3>
<ul>
  <li><span>cuisses de canard</span> – <span>4</span></li>
  <li><span>oranges</span> –
    <span>3</span></li>
  <li><span>porto</span> – <span>2 cuil. à soupe</span></li>
  <li><span>sel et poivre du moulin</span> – <span></span></li>
</ul>
<h3>Explications:</h3><p>Préchauffer le four.</p><p>Enfourner.</p></body></html>`;

const LINES = [
  "Ingrédients:",
  "- cuisses de canard – 4",
  "- oranges – 3",
  "- porto – 2 cuil. à soupe",
  "- sel et poivre du moulin –",
  "Explications:",
];

for (const multi of [false, true]) {
  Deno.test(`nom puis quantité : une ligne par ingrédient dans la demande à l'IA (multi ${multi})`, async () => {
    let sent = "";
    // deno-lint-ignore no-explicit-any
    const geminiHttp = (_url: any, init?: RequestInit) => {
      sent = JSON.parse(String(init?.body)).contents[0].parts[0].text;
      const recipe = { title: "Canard", ingredients: [{ name: "oranges", quantity: 3 }], steps: [{ text: "Cuire" }] };
      return Promise.resolve(
        new Response(JSON.stringify({
          candidates: [{ finishReason: "STOP", content: { parts: [{ text: JSON.stringify(recipe) }] } }],
        })),
      );
    };
    const admin = {
      from: () => ({ insert: () => Promise.resolve({ error: null }) }),
      rpc: () => Promise.resolve({ data: [{ allowed: true, used: 1 }], error: null }),
      // deno-lint-ignore no-explicit-any
    } as any;
    const pageHttp = () => Promise.resolve(new Response(PAGE, { headers: { "Content-Type": "text/html" } }));
    const out = await handleParse(
      { kind: "URL", url: "https://exemple.fr/canard", multi },
      { admin, userId: "u", pageHttp, geminiHttp },
    );
    assertEquals(out.extraction, "READABILITY");
    assert(sent.includes(LINES.join("\n")), sent.slice(-600));
  });
}

Deno.test("nom et quantité dans deux blocs, ou deux cellules : même ligne", () => {
  assertEquals(plainText("<ul><li><div>oranges</div><div>3</div></li><li><p>porto</p></li></ul>"), "- oranges 3\n- porto");
  assertEquals(
    plainText("<table><tr><td>oranges</td> <td>3</td></tr><tr><td>sucre</td><td>40 g</td></tr></table>"),
    "oranges | 3\nsucre | 40 g",
  );
});

Deno.test("puces imbriquées, puces non fermées et retours à la ligne", () => {
  assertEquals(plainText("<ul><li>Sauce<ul><li>sucre</li><li>sel</li></ul></li></ul>"), "Sauce\n- sucre\n- sel");
  assertEquals(plainText("<ul><li>sucre<li>sel</ul>4 œufs<br>1 <b>gousse</b><br/>eau"), "sucre\nsel\n4 œufs\n1 gousse\neau");
  assertEquals(plainText("a<!-- <p>caché</p> --><script>var b;</script><header>c</header>"), "a\nc");
});

Deno.test("consigne : jamais la quantité de la ligne voisine", () => {
  assert(systemPrompt("fr").includes("JAMAIS la quantité de la ligne voisine"));
});
