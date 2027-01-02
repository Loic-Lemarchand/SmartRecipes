// tools/communaute-lot/construire.ts
// Brouillons (*.txt) → un fichier JSON par recette dans le dossier du lot, + la photo de référence
// (copiée pour la relecture, jamais publiée) + lot.json (sommaire lu par la console d'admin).
// Reprise possible : un fichier retouché ou publié dans la console (état ≠ A_RELIRE) n'est jamais
// réécrit. Les originaux (dossier source) sont seulement lus.
//
// deno run --allow-read --allow-write tools/communaute-lot/construire.ts \
//   --brouillons <dossier des .txt> --sources <academie-du-gout/data> --lot <dossier du lot>

import { buildLotFile, checkContent, type LotFile, parseDrafts, type SourceRecipe } from "./lot.ts";

const args: Record<string, string | undefined> = {};
for (let i = 0; i < Deno.args.length - 1; i++) {
  if (Deno.args[i].startsWith("--")) args[Deno.args[i].slice(2)] = Deno.args[i + 1];
}
if (!args.brouillons || !args.sources || !args.lot) {
  console.error("Usage : --brouillons <dossier> --sources <data> --lot <dossier>");
  Deno.exit(2);
}
const lotDir = args.lot;
await Deno.mkdir(`${lotDir}/recettes`, { recursive: true });
await Deno.mkdir(`${lotDir}/images`, { recursive: true });

const exists = async (path: string) => {
  try {
    await Deno.stat(path);
    return true;
  } catch {
    return false;
  }
};

let written = 0, kept = 0, failed = 0;
const seen = new Set<string>();
const files = [...Deno.readDirSync(args.brouillons)].filter((e) => e.isFile && e.name.endsWith(".txt"))
  .map((e) => e.name).sort();
for (const name of files) {
  for (const draft of parseDrafts(await Deno.readTextFile(`${args.brouillons}/${name}`))) {
    if (seen.has(draft.id)) {
      console.error(`✗ ${draft.id} : présent deux fois dans les brouillons`);
      failed++;
      continue;
    }
    seen.add(draft.id);
    const target = `${lotDir}/recettes/${draft.id}.json`;
    if (await exists(target)) {
      const current = JSON.parse(await Deno.readTextFile(target)) as LotFile;
      if (current.status !== "A_RELIRE") {
        kept++;
        continue;
      }
    }
    const src = JSON.parse(await Deno.readTextFile(`${args.sources}/recipes/${draft.id}.json`)) as SourceRecipe;
    const imageSrc = `${args.sources}/images/${draft.id}.jpg`;
    const hasImage = await exists(imageSrc);
    const file = buildLotFile(draft, src, hasImage ? `images/${draft.id}.jpg` : null);
    const problems = checkContent(file.content);
    if (problems.length > 0) {
      console.error(`✗ ${draft.id} ${draft.title} :\n  - ${problems.join("\n  - ")}`);
      failed++;
      continue;
    }
    if (hasImage && !(await exists(`${lotDir}/images/${draft.id}.jpg`))) {
      await Deno.copyFile(imageSrc, `${lotDir}/images/${draft.id}.jpg`);
    }
    await Deno.writeTextFile(target, JSON.stringify(file, null, 2) + "\n");
    written++;
  }
}

// Sommaire : toutes les recettes du lot, dans l'ordre des fichiers.
const summary = [];
for (const e of [...Deno.readDirSync(`${lotDir}/recettes`)].filter((e) => e.name.endsWith(".json")).sort((a, b) =>
  a.name.localeCompare(b.name)
)) {
  const f = JSON.parse(await Deno.readTextFile(`${lotDir}/recettes/${e.name}`)) as LotFile;
  summary.push({ id: f.source.id, title: f.content.title, category: f.source.category, status: f.status });
}
await Deno.writeTextFile(
  `${lotDir}/lot.json`,
  JSON.stringify({ format: "faitout-lot/1", built_at: new Date().toISOString(), recipes: summary }, null, 2) + "\n",
);
console.log(`${written} écrites, ${kept} gardées (retouchées ou publiées), ${failed} en erreur ; ${summary.length} au lot.`);
if (failed > 0) Deno.exit(1);
