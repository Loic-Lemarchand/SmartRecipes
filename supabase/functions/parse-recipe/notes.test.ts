// functions/parse-recipe/notes.test.ts — notes d'une recette, séparées des étapes (2027-01-01).

import { assertEquals } from "std/assert";
import { isNotesTitle, joinNotes, pageNotes, splitNotes } from "./notes.ts";
import { sanitizeRecipe } from "./sanitize.ts";

Deno.test("intitulés de notes reconnus, pas ceux d'autres rubriques", () => {
  for (const t of ["Notes", "Conseils :", "Astuce du chef", "L’astuce du chef", "Trucs et astuces", "Conservation", "Recipe Notes", "Chef's tips"]) {
    assertEquals(isNotesTitle(t), true, t);
  }
  for (const t of ["Préparation", "Ingrédients", "Nos astuces pour voyager léger en train", "Notes des lecteurs : 4,5", "Pour la pâte"]) {
    assertEquals(isNotesTitle(t), false, t);
  }
});

Deno.test("notes jointes : puces, intitulés, doublons et étoiles retirés ; « Conservation » gardé", () => {
  assertEquals(
    joinNotes(["Notes", "• Servir tiède.", "Astuce : ajoutez du zeste.", "Servir tiède.", "Note : 4,5/5", "Conservation", "3 jours au frais."]),
    "Servir tiède.\nAjoutez du zeste.\nConservation : 3 jours au frais.",
  );
  assertEquals(joinNotes(["Notes :", " "]), null);
});

Deno.test("conseil parmi les étapes : rendu à part, mais une recette garde au moins une étape", () => {
  assertEquals(splitNotes(["Mélanger.", "NB : tamiser.", "Cuire."], (t) => t), { steps: ["Mélanger.", "Cuire."], notes: ["NB : tamiser."] });
  assertEquals(splitNotes(["Astuce : tout mixer."], (t) => t), { steps: ["Astuce : tout mixer."], notes: [] });
  assertEquals(splitNotes(["Noter la cuisson : 10 min."], (t) => t).notes, []);
});

Deno.test("réponse de l'IA : notes en liste ou en texte, étapes renumérotées", () => {
  const r = sanitizeRecipe({
    title: "Gaufres", ingredients: [{ name: "farine" }], notes: ["Servir tiède.", "Se congèle."],
    steps: [{ order: 1, text: "Mélanger." }, { order: 2, text: "Astuce : pâte au frais." }, { order: 3, text: "Cuire." }],
  });
  assertEquals(r?.notes, "Servir tiède.\nSe congèle.\nPâte au frais.");
  assertEquals(r?.steps.map((s) => [s.order, s.text]), [[1, "Mélanger."], [2, "Cuire."]]);
  assertEquals(sanitizeRecipe({ title: "Gaufres", ingredients: [{ name: "farine" }] })?.notes, null);
});

Deno.test("rubrique de la page : ni commentaires, ni colonne, ni liste d'articles", () => {
  const html = `<body class="comments-open"><h2>Conseils</h2><p>Servir frais.</p><h2>Autre</h2><p>Non.</p>
<h3>Nos astuces</h3><ul><li><a href="/a">Bien choisir son melon</a></li></ul>
<aside><h3>Astuces</h3><p>Abonnez-vous.</p></aside><div id="comments"><h3>Notes</h3><p>Trop bon !</p></div></body>`;
  assertEquals(joinNotes(pageNotes(html)), "Servir frais.");
});
