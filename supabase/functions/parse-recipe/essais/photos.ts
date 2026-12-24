// Photos d'essai (recettes inventées, images dessinées par essais/draw-photos.mjs) : page de livre sur
// deux colonnes, et deux captures d'écran successives qui se recouvrent.
import type { RecipeCheck } from "./pages.ts";

export const PHOTOS: readonly { id: string; files: string[]; recipe: RecipeCheck }[] = [
  {
    id: "livre-deux-colonnes", files: ["livre.jpg"], recipe: {
      title: /clafoutis aux cerises/i, servings: 6, prep: 15, cook: 40, steps: [3, 7], ing: [
        [600, /^g$/i, /cerises/], [4, null, /œufs|oeufs/], [120, /^g$/i, /farine/], [100, /^g$/i, /sucre/], [30, /^cl$/i, /lait/],
        [1, /^pinc[ée]es?$/i, /sel/],
      ],
    },
  },
  {
    id: "deux-captures", files: ["capture-1.jpg", "capture-2.jpg"], recipe: {
      title: /dahl|dhal/i, servings: 4, steps: [4, 6], ing: [
        [250, /^g$/i, /lentilles corail/], [40, /^cl$/i, /lait de coco/], [1, null, /oignon/], [2, /^gousses?$/i, /ail/],
        [2, /^c\. à c\.$/i, /curry/], [3, null, /tomates/],
      ],
    },
  },
];
