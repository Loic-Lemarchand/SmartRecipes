// tools/communaute-lot/lot.ts
// Lots de recettes reformulées pour la Communauté (tâche P12) : lecture du brouillon compact écrit
// dans le chat, conversion au format PublicContent (community-publish/content.ts) et vérification
// (bornes de la base, unités, régimes, étiquettes, minimum 3 ingrédients et 2 étapes).
// Aucun appel réseau, aucune IA : ce module ne fait que lire, convertir et vérifier.

import { safeDietFlags, safeDietTags } from "../../supabase/functions/_shared/diet.ts";
import { cleanTags, withDerivedTags } from "../../supabase/functions/_shared/tags.ts";
import { type Ingredient, type LotFile, parseIngredient, parseStep, type Step } from "../../web/shared/lot.ts";

// Format des lots, lecture des lignes et vérification : partagés avec la console (web/shared/lot.ts).
export {
  checkContent,
  type Ingredient,
  type LotFile,
  parseIngredient,
  parseNumber,
  parseStep,
  type PublicContent,
  type Step,
} from "../../web/shared/lot.ts";

export const SOURCE_NAME = "L'Académie du Goût";
/** Auteurs du site qui ne sont pas des chefs : pas de « D'après une recette de… ». */
const NOT_A_CHEF = new Set(["Académie du Goût", "Four Vapeur", "École de Cuisine Alain Ducasse"]);

export interface Draft {
  id: string;
  title: string;
  description: string | null;
  servings: number | null;
  times: [number | null, number | null, number | null];
  difficulty: string | null;
  cuisine: string | null;
  tags: string[];
  diets: string[];
  ingredients: Ingredient[];
  steps: Step[];
  score: number;
  notes: string[];
}

const DIETS = new Set(["VEGETARIAN", "VEGAN", "GLUTEN_FREE", "LACTOSE_FREE", "NUT_FREE", "PORK_FREE"]);

// ---------------------------------------------------------------------------------------------
// Brouillon compact
//
// === 14539_2
// titre: Gougères au fromage
// desc: Texte libre (une ligne).
// portions: 6
// temps: 15 30 45          (préparation, cuisson, total en minutes ; « - » si inconnu)
// difficulte: EASY
// cuisine: française
// tags: apéritif, fromage
// regimes: VEGETARIAN
// score: 0.9
// remarque: texte (autant de lignes que voulu)
// ingredients:
// ## Pâte à choux           (groupe, jusqu'au suivant)
// 250 ml eau
// 4-5 œufs | selon leur taille
// 2 {poignée} gruyère râpé
// - poivre
// etapes:
// Texte de l'étape. [2 min]

const time = (raw: string | undefined): number | null => (raw && /^\d+$/.test(raw) ? Number(raw) : null);

/** Fichier de brouillons → recettes (une section « === id » par recette). */
export function parseDrafts(text: string): Draft[] {
  const drafts: Draft[] = [];
  for (const block of text.split(/^===\s*/m).slice(1)) {
    const lines = block.split(/\r?\n/);
    const id = lines.shift()!.trim();
    const d: Draft = {
      id, title: "", description: null, servings: null, times: [null, null, null], difficulty: null,
      cuisine: null, tags: [], diets: [], ingredients: [], steps: [], score: 0.9, notes: [],
    };
    let mode: "head" | "ing" | "steps" = "head";
    let group: string | null = null;
    for (const raw of lines) {
      const line = raw.trim();
      if (!line || line.startsWith("//")) continue;
      if (line === "ingredients:") { mode = "ing"; continue; }
      if (line === "etapes:") { mode = "steps"; continue; }
      if (mode === "ing") {
        if (line.startsWith("##")) group = line.replace(/^#+/, "").trim() || null;
        else d.ingredients.push(parseIngredient(line, group));
        continue;
      }
      if (mode === "steps") {
        d.steps.push(parseStep(line.replace(/^\d+[.)]\s+/, "")));
        continue;
      }
      const m = line.match(/^([a-zé]+):\s*(.*)$/i);
      if (!m) throw new Error(`${id} : ligne d'en-tête illisible « ${line} »`);
      const [, key, value] = m;
      switch (key) {
        case "titre": d.title = value; break;
        case "desc": d.description = value || null; break;
        case "portions": d.servings = time(value); break;
        case "temps": {
          const [p, c, t] = value.split(/\s+/);
          d.times = [time(p), time(c), time(t)];
          break;
        }
        case "difficulte": d.difficulty = value || null; break;
        case "cuisine": d.cuisine = value || null; break;
        case "tags": d.tags = value.split(",").map((t) => t.trim()).filter(Boolean); break;
        case "regimes": d.diets = value.split(/[,\s]+/).filter(Boolean); break;
        case "score": d.score = Number(value); break;
        case "remarque": d.notes.push(value); break;
        default: throw new Error(`${id} : champ inconnu « ${key} »`);
      }
    }
    drafts.push(d);
  }
  return drafts;
}

// ---------------------------------------------------------------------------------------------
// Source (JSON schema.org extrait, lu seulement)

export interface SourceRecipe {
  name: string;
  url?: string | null;
  author?: { name?: string } | null;
  recipeCategory?: string | string[] | null;
  /** Clé écrite par l'outil d'extraction (hors dépôt), d'avant le changement de nom en Faitout. */
  "x-mijote"?: { extractedAt?: string } | null;
}

export function creditLine(chef: string | null): string | null {
  return chef && !NOT_A_CHEF.has(chef) ? `D'après une recette de ${chef}.` : null;
}

/** Brouillon + source → fichier de lot (contenu publiable). */
export function buildLotFile(d: Draft, src: SourceRecipe, image: string | null): LotFile {
  const chef = src.author?.name?.trim() || null;
  const credit = creditLine(chef);
  const description = [d.description, credit].filter(Boolean).join(" ") || null;
  const names = d.ingredients.map((i) => [i.name, i.note].filter(Boolean).join(" "));
  const diets = safeDietFlags(d.diets.filter((f) => DIETS.has(f)), names);
  const [prep, cook, total] = d.times;
  const totalTime = total ?? (prep != null || cook != null ? (prep ?? 0) + (cook ?? 0) : null);
  const tags = safeDietTags(
    withDerivedTags(cleanTags(d.tags, 10), { total_time: totalTime, diet_flags: diets }),
    names,
  );
  const category = Array.isArray(src.recipeCategory) ? src.recipeCategory[0] : src.recipeCategory ?? null;
  return {
    format: "faitout-lot/1",
    source: { id: d.id, url: src.url ?? null, chef, category, title: src.name, image },
    content: {
      format: 1,
      title: d.title.trim(),
      description,
      servings: d.servings,
      prep_time: prep,
      cook_time: cook,
      total_time: totalTime,
      difficulty: d.difficulty,
      cuisine: d.cuisine,
      tags,
      diet_flags: diets,
      language: "fr",
      origin: "IMPORTED",
      source_url: src.url ?? null,
      source_name: SOURCE_NAME,
      ingredients: d.ingredients,
      steps: d.steps,
      thumb_path: null,
      image_credit: null,
      source_updated_at: src["x-mijote"]?.extractedAt ?? new Date().toISOString(),
    },
    review: { score: d.score, notes: d.notes },
    status: "A_RELIRE",
    published: null,
  };
}
