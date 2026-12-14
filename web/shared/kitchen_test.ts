// Mêmes cas que TimerDetectorTest, StepIngredientsTest, VoiceCommandsTest et CookingClockTest (application).
import { deepStrictEqual, strictEqual as assertEquals, ok as assertTrue } from "node:assert";
import {
  addMinute, detectTimer, finished, formatClock, ingredientsInStep, mostUrgent, parseVoice, progress,
  remainingSeconds, running, startTimer, toggleTimer,
} from "./kitchen.ts";

Deno.test("TimerDetector : durées simples, composées, plages, bornes", () => {
  const cases: [string, number | null][] = [
    ["Cuire 10 min au four", 600],
    ["Laisser reposer 2 h", 7200],
    ["Mélanger 30 s", 30],
    ["Cuire 10 à 12 minutes", 720],
    ["Cuire 2-3 heures", 10800],
    ["Bake for 25 minutes", 1500],
    ["Rest 1 h 30", 5400],
    ["Cuisson 1h30", 5400],
    ["Laisser 1 heure et demie", 5400],
    ["Mélanger quelques instants", null],
    ["Préchauffer le four", null],
    ["Attendre 30 heures", null],
    ["Première durée retenue : 5 min puis 10 min", 300],
  ];
  for (const [text, expected] of cases) assertEquals(detectTimer(text), expected, text);
});

const found = (step: string, ...names: string[]) => ingredientsInStep(step, names.map((name) => ({ name }))).map((i) => i.name);

Deno.test("StepIngredients : gratin (crème entière, gousses d'ail, sel poivre muscade)", () => {
  const all = ["pommes de terre", "crème entière", "lait", "gousses d'ail", "beurre", "sel, poivre, muscade"];
  deepStrictEqual(found("Frotter le plat avec l'ail puis le beurrer.", ...all), ["gousses d'ail", "beurre"]);
  deepStrictEqual(found("Chauffer le lait et la crème avec sel, poivre et muscade.", ...all), ["crème entière", "lait", "sel, poivre, muscade"]);
  deepStrictEqual(found("Éplucher et couper les pommes de terre en fines rondelles.", ...all), ["pommes de terre"]);
});

Deno.test("StepIngredients : quiche (pluriels, œ lié, adjectifs)", () => {
  const all = ["pâte brisée", "lardons fumés", "oeufs", "crème fraîche", "gruyère râpé"];
  deepStrictEqual(found("Foncer un moule avec la pâte.", ...all), ["pâte brisée"]);
  deepStrictEqual(found("Faire revenir les lardons 5 minutes.", ...all), ["lardons fumés"]);
  deepStrictEqual(found("Battre les œufs avec la crème.", ...all), ["oeufs", "crème fraîche"]);
  deepStrictEqual(found("Parsemer de gruyère.", ...all), ["gruyère râpé"]);
});

Deno.test("StepIngredients : un ingrédient contenu dans un plus précis est écarté, sauf cité seul", () => {
  deepStrictEqual(found("Verser le lait de coco.", "lait", "lait de coco"), ["lait de coco"]);
  deepStrictEqual(found("Verser le lait de coco puis le lait.", "lait", "lait de coco"), ["lait", "lait de coco"]);
  deepStrictEqual(found("Cuire les pommes de terre.", "pommes", "pommes de terre"), ["pommes de terre"]);
});

Deno.test("StepIngredients : contenants et unités, le contenu compte", () => {
  deepStrictEqual(found("Ajouter le sel.", "1 pincée de sel"), ["1 pincée de sel"]);
  deepStrictEqual(found("Ajouter un filet d'huile.", "huile d'olive"), ["huile d'olive"]);
  deepStrictEqual(found("Fouetter les jaunes avec le sucre.", "jaunes d'oeufs"), ["jaunes d'oeufs"]);
  deepStrictEqual(found("Add the garlic.", "cloves of garlic"), ["cloves of garlic"]);
});

Deno.test("StepIngredients : pas de faux positif sur un mot partiel ou court", () => {
  deepStrictEqual(found("Saler et poivrer.", "sel"), []);
  deepStrictEqual(found("Ajouter le sucre.", "sel"), []);
  deepStrictEqual(found("Remuer.", "petits pois"), []);
  deepStrictEqual(found("", "farine"), []);
});

Deno.test("VoiceCommands : mots simples, accents et majuscules ignorés", () => {
  assertEquals(parseVoice("Suivant"), "NEXT");
  assertEquals(parseVoice("étape suivante s'il te plaît"), "NEXT");
  assertEquals(parseVoice("Précédent"), "PREVIOUS");
  assertEquals(parseVoice("retour"), "PREVIOUS");
  assertEquals(parseVoice("Répète"), "REPEAT");
  assertEquals(parseVoice("lance le minuteur"), "TIMER");
  assertEquals(parseVoice("next step"), "NEXT");
});

Deno.test("VoiceCommands : mot entier seulement, première hypothèse utile", () => {
  assertEquals(parseVoice("on mélange la pâte"), null);
  assertEquals(parseVoice("aprèsmidi"), null);
  assertEquals(parseVoice(["bonjour", "relis", "suivant"]), "REPEAT");
  assertEquals(parseVoice([]), null);
});

const t0 = 1_000_000;
const timer = (step = 0, seconds = 600, at = t0) => startTimer("r1", "Sauce", step, seconds, at);

Deno.test("Minuteurs : format, temps absolu", () => {
  assertEquals(formatClock(14 * 60 + 32), "14:32");
  assertEquals(formatClock(0), "00:00");
  assertEquals(formatClock(65 * 60), "1:05:00");
  const t = timer(0, 600);
  assertEquals(remainingSeconds(t, t0), 600);
  assertEquals(remainingSeconds(t, t0 + 300_000), 300);
  assertEquals(remainingSeconds(t, t0 + 599_001), 1, "seconde entamée arrondie au-dessus");
  assertTrue(finished(t, t0 + 600_000));
  assertEquals(remainingSeconds(t, t0 + 900_000), 0);
  assertEquals(progress(t, t0 + 300_000), 0.5);
});

Deno.test("Minuteurs : pause, reprise, +1 min", () => {
  const paused = toggleTimer(timer(0, 600), t0 + 100_000);
  assertTrue(!running(paused));
  assertEquals(remainingSeconds(paused, t0 + 999_999), 500, "le temps ne passe pas en pause");
  const resumed = toggleTimer(paused, t0 + 200_000);
  assertEquals(remainingSeconds(resumed, t0 + 200_000), 500);
  assertEquals(remainingSeconds(resumed, t0 + 300_000), 400);

  const done = timer(0, 60);
  const end = t0 + 60_000;
  deepStrictEqual(toggleTimer(done, end), done);
  const extended = addMinute(done, end);
  assertTrue(running(extended));
  assertEquals(remainingSeconds(extended, end), 60);
  assertTrue(!finished(extended, end));

  const pausedShort = toggleTimer(timer(0, 120), t0 + 20_000);
  const longer = addMinute(pausedShort, t0 + 30_000);
  assertTrue(!running(longer));
  assertEquals(remainingSeconds(longer, t0 + 90_000), 160);
});

Deno.test("Minuteurs : le plus urgent est le terminé, puis le plus proche de la fin", () => {
  const long = timer(0, 900);
  const short = timer(1, 120);
  const now = t0 + 60_000;
  assertEquals(mostUrgent([long, short], now)?.id, short.id);
  const done = timer(2, 30);
  assertEquals(mostUrgent([long, short, done], now)?.id, done.id);
  assertEquals(mostUrgent([], now), null);
});
