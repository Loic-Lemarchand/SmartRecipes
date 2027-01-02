// Recettes inventées pour les essais des suggestions (suggest.test.ts et suggest-ia.test.ts).
import { SuggestInputSchema } from "./suggest.ts";

const CANDIDATES = [
  { ref: "m1", title: "Curry de pois chiches", tags: ["plat", "légumineuses", "indienne"], minutes: 35, favorite: true, cooked_count: 4, days_since_cooked: 60 },
  { ref: "m2", title: "Spaghetti carbonara", tags: ["plat", "pâtes", "italienne", "rapide"], minutes: 20, rating: 5, cooked_count: 2, days_since_cooked: 30 },
  { ref: "m3", title: "Linguine à la carbonara", tags: ["plat", "pâtes", "italienne", "rapide"], minutes: 25 },
  { ref: "m4", title: "Velouté de potimarron", tags: ["soupe", "légumes", "hiver"], minutes: 40 },
  { ref: "m5", title: "Poulet rôti aux carottes", tags: ["plat", "poulet", "four"], minutes: 80 },
  { ref: "m6", title: "Chapon farci de réception", tags: [], minutes: 240 },
  { ref: "m7", title: "Fondant aux trois chocolats", tags: [], minutes: 40 },
  { ref: "m8", title: "Dahl de lentilles corail", tags: ["plat", "légumineuses", "indienne"], minutes: 30 },
  { ref: "c1", title: "Gratin de pâtes au chou-fleur", tags: ["plat", "pâtes", "four", "hiver"], minutes: 50, community: true },
  { ref: "c2", title: "Salade de tomates et pastèque", tags: [], minutes: 15, community: true },
];

/** Un vendredi de janvier ; les pièges (fête, dessert) sont ceux que l'appareil aurait laissés passer. */
export const JANUARY = SuggestInputSchema.parse({
  kind: "tonight",
  date: "2027-01-15",
  candidates: CANDIDATES,
  recent: ["Chili sin carne"],
  locale: "fr",
});

/** Ce qu'aucun choix raisonnable ne contient ce soir-là. */
export const ABSURD = ["m6", "m7", "c2"];

/** Une semaine de janvier dont le jeudi est déjà pris ; le bœuf bourguignon est trop long hors du week-end. */
export const WEEK = SuggestInputSchema.parse({
  kind: "week",
  date: "2027-01-11",
  days: ["2027-01-11", "2027-01-12", "2027-01-13", "2027-01-15", "2027-01-16"],
  planned: [{ day: "2027-01-14", title: "Saumon au four et riz" }],
  fridge: ["potimarron", "crème fraîche"],
  candidates: [
    ...CANDIDATES.filter((c) => !c.community),
    { ref: "m9", title: "Bœuf bourguignon", tags: ["plat", "bœuf", "mijoté"], minutes: 210, rating: 5 },
    { ref: "m10", title: "Omelette aux champignons", tags: ["plat", "œufs", "rapide"], minutes: 15 },
  ],
});

/** Communauté, pour quelqu'un qui aime la cuisine indienne et les desserts au chocolat. */
export const COMMUNITY = SuggestInputSchema.parse({
  kind: "community",
  date: "2027-01-11",
  likes: ["Curry de pois chiches", "Dahl de lentilles corail", "Brownie aux noix"],
  candidates: [
    { ref: "c1", title: "Poulet tikka masala", tags: ["plat", "poulet", "indienne"], minutes: 50 },
    { ref: "c2", title: "Palak paneer", tags: ["plat", "légumes", "indienne", "végétarien"], minutes: 40 },
    { ref: "c3", title: "Fondant au chocolat", tags: ["dessert", "chocolat"], minutes: 30 },
    { ref: "c4", title: "Soupe de poireaux et pommes de terre", tags: ["soupe", "légumes", "hiver"], minutes: 35 },
    { ref: "c5", title: "Gratin de chou-fleur", tags: ["plat", "légumes", "four"], minutes: 55 },
    { ref: "c6", title: "Saumon en papillote", tags: ["plat", "poisson", "rapide"], minutes: 25 },
    { ref: "c7", title: "Chapon farci de réception", tags: ["plat"], minutes: 240 },
    { ref: "c8", title: "Gaspacho", tags: ["soupe"], minutes: 15 },
    { ref: "c9", title: "Limonade maison", tags: ["boisson"], minutes: 10 },
    { ref: "c10", title: "Curry de pois chiches", tags: ["plat", "légumineuses", "indienne"], minutes: 35, owned: true },
    { ref: "c11", title: "Chili con carne", tags: ["plat", "bœuf", "légumineuses"], minutes: 60 },
  ],
});
