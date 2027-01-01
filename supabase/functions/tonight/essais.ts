// Bibliothèque inventée pour les essais de « Ce soir ? » (tonight.test.ts et tonight-ia.test.ts).
import { TonightInputSchema } from "./tonight.ts";

/** Un vendredi de janvier ; les pièges (fête, dessert) sont ceux que l'appareil aurait laissés passer. */
export const JANUARY = TonightInputSchema.parse({
  date: "2027-01-15",
  candidates: [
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
  ],
  recent: ["Chili sin carne"],
  locale: "fr",
});

/** Ce qu'aucun choix raisonnable ne contient ce soir-là. */
export const ABSURD = ["m6", "m7", "c2"];
