// Mêmes cas que WikiMatchTest (application), plus la fusion Wikipédia + Openverse.
import { deepStrictEqual, strictEqual as assertEquals, ok as assertTrue } from "node:assert";
import { isDish, license, matches, plainText, resized, searchExact, wikiQueries, words } from "./freephotos.ts";

Deno.test("requêtes du plus précis au plus général, mots-clés anglais avant le premier mot seul", () => {
  deepStrictEqual(wikiQueries("Cookies moelleux aux pépites de chocolat", "fr", ["chocolate chip cookies"]), [
    { text: "Cookies moelleux aux pépites", language: "fr", generic: false },
    { text: "Cookies moelleux", language: "fr", generic: false },
    { text: "chocolate chip cookies", language: "en", generic: false },
    { text: "Cookies", language: "fr", generic: true },
  ]);
});

Deno.test("mots de présentation en tête et après la virgule ignorés", () => {
  deepStrictEqual(wikiQueries("Les vraies crêpes faciles", "fr"), [{ text: "crêpes", language: "fr", generic: false }]);
  deepStrictEqual(wikiQueries("Tori Katsudon, le donburi au poulet pané", "fr"), [
    { text: "Tori Katsudon", language: "fr", generic: false },
    { text: "Tori", language: "fr", generic: true },
  ]);
  deepStrictEqual(wikiQueries("Risotto simple", "fr"), [{ text: "Risotto", language: "fr", generic: false }]);
});

Deno.test("description d'un plat reconnue, pas celle d'une ville ou d'un album", () => {
  assertTrue(isDish("type de biscuit"));
  assertTrue(isDish("plat à base de pommes de terre"));
  assertTrue(isDish("mets composé d'une couche fine de pâte"));
  assertTrue(isDish("spécialité culinaire basque"));
  assertTrue(isDish("cookie including pieces of chocolate"));
  assertTrue(!isDish("chef-lieu de la région du Piémont, Italie"));
  assertTrue(!isDish("album de 1990s"));
  assertTrue(!isDish(null));
});

Deno.test("le nom trouvé ne contient que des mots de la requête ou du titre", () => {
  const title = new Set(words("Tori Katsudon, le donburi au poulet pané"));
  assertTrue(!matches("Torino", title));
  const risotto = new Set(words("Risotto au safran et citron caviar"));
  assertTrue(matches("risotto", risotto));
  assertTrue(!matches("Risotto à la milanaise", risotto));
  assertTrue(matches("cookies", new Set(words("Cookies moelleux"))));
});

Deno.test("licences libres acceptées, les autres refusées", () => {
  assertEquals(license("CC BY-SA 4.0"), "CC BY-SA 4.0");
  assertEquals(license("CC BY 2.0"), "CC BY 2.0");
  assertEquals(license("CC0"), "cc0");
  assertEquals(license("Public domain"), "pdm");
  assertEquals(license("GFDL"), null);
  assertEquals(license("FAL"), null);
  assertEquals(license(null), null);
});

Deno.test("auteur en texte simple et miniature à une largeur standard", () => {
  assertEquals(plainText("<a href=\"//commons.wikimedia.org/wiki/User:Ludo\" title=\"User:Ludo\">Ludovic Péron</a>"), "Ludovic Péron");
  assertEquals(plainText("  "), null);
  assertEquals(
    resized("https://upload.wikimedia.org/wikipedia/commons/thumb/2/2a/G.jpg/1280px-G.jpg?utm_source=x", 330),
    "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2a/G.jpg/330px-G.jpg",
  );
  assertEquals(
    resized("https://upload.wikimedia.org/wikipedia/commons/8/8c/K.jpg?utm_source=x", 330),
    "https://upload.wikimedia.org/wikipedia/commons/8/8c/K.jpg",
  );
});

const respond = (body: unknown) => new Response(JSON.stringify(body), { status: 200 });

Deno.test("recherche : photo du plat sur Wikipédia en tête, puis Openverse", async () => {
  const get = (async (input: string | URL | Request) => {
    const url = String(input);
    if (url.includes("wbsearchentities")) {
      return respond({ search: [{ id: "Q1", label: "Crêpe", description: "mets composé d'une couche fine de pâte", match: { text: "crêpe" } }] });
    }
    if (url.includes("wbgetclaims")) return respond({ claims: { P18: [{ mainsnak: { datavalue: { value: "Crepe.jpg" } } }] } });
    if (url.includes("commons.wikimedia.org")) {
      return respond({
        query: {
          pages: [{
            title: "File:Crepe.jpg",
            imageinfo: [{
              mime: "image/jpeg", thumburl: "https://upload.wikimedia.org/x/1280px-Crepe.jpg", descriptionurl: "https://commons/Crepe",
              extmetadata: { LicenseShortName: { value: "CC BY-SA 4.0" }, Artist: { value: "<b>Ana</b>" } },
            }],
          }],
        },
      });
    }
    if (url.includes("openverse")) return respond({ results: [{ id: "ov1", url: "https://flickr/x.jpg", license: "cc0", creator: "Bob" }] });
    return new Response("", { status: 404 });
  }) as typeof fetch;
  const images = await searchExact(get, "crêpes", "fr");
  deepStrictEqual(images.map((i) => i.id), ["wikimedia:Crepe.jpg", "ov1"]);
  assertEquals(images[0].creator, "Ana");
  assertEquals(images[0].thumbnail, "https://upload.wikimedia.org/x/330px-Crepe.jpg");
  assertEquals(images[1].url, "https://api.openverse.org/v1/images/ov1/thumb/?full_size=true");
});

Deno.test("recherche : tout en panne, l'erreur remonte", async () => {
  const get = (async () => new Response("", { status: 503 })) as typeof fetch;
  let failed = false;
  await searchExact(get, "crêpes", "fr").catch(() => (failed = true));
  assertTrue(failed);
});
