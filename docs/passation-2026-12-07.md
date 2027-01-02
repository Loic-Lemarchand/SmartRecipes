# Passation du 2026-12-07 (session cloud → session sur le PC)

État du travail à la fin de la session cloud du 2026-12-07, pour la session qui reprend sur le PC du
propriétaire (Remote Control ou Claude Code lancé sur le PC). Lire aussi `CLAUDE.md` (règles) et
`.kiro/specs/smart-recipes/tasks.md` (S7 à S31, en bas du fichier).

## 1. Avant tout : récupérer la bonne branche sur le PC

- Dépôt de travail sur le PC : `C:\Users\loic4\Desktop\SmartRecipes-2026-11-05`, habituellement sur
  `feat/smartrecipes-foundations-wear-auth` (Faitout jusqu'au 2026-11-09, dernier commit `2524e55`).
  `C:\Users\loic4\Desktop\SmartRecipes` est un ancien clone sur `main` : ne pas compiler depuis.
- Tout le travail récent est sur **`feat/smartrecipes-foundations-wear-auth-9e9k4z`** (poussée sur
  GitHub, `Loic-Lemarchand/SmartRecipes`). Le PC ne l'a probablement pas encore.
- Étapes :
  1. `git status` : s'il y a des modifications locales, **demander au propriétaire** avant de les
     mettre de côté (`git stash`) ; ne rien jeter.
  2. `git fetch origin feat/smartrecipes-foundations-wear-auth-9e9k4z`
  3. `git switch feat/smartrecipes-foundations-wear-auth-9e9k4z` (crée la branche locale qui suit
     l'origine).
  4. Vérifier que `git log -1` correspond au dernier commit de l'origine et que `HANDOFF.md` et ce
     fichier existent.
- Sur le PC, `local.properties` et `keystore.properties` existent : compiler normalement
  (`gradlew.bat assembleDebug assembleLocalRelease`), **sans** `-Papp.idSuffix=.cloud` (ce suffixe ne
  sert qu'aux builds du cloud). Ne jamais afficher le contenu de ces deux fichiers.

## 2. À faire en priorité (ce qui demandait le PC)

> **État au 2026-12-07 au soir :** §2.1 fait (`parse-recipe` v22 en production), §2.2 fait (112 ingrédients
> chiffrés sur 148 : Insee pour une partie, Open Prices pour le reste), §2.3 repris dans `tasks.md`, bloc 23, tâche P1.

### 2.1 Déployer `parse-recipe` (vidéos YouTube)

- Code : `supabase/functions/parse-recipe/youtube.ts` (+ 6 lignes dans `index.ts`), tests
  `youtube.test.ts` (6). Description complète et sous-titres d'une vidéo YouTube (français, puis
  anglais ; sous-titres publiés avant automatiques), même protection anti-SSRF que le reste.
- Production : `parse-recipe` v21 = le dépôt **avant** ce changement (vérifié, seules les fins de
  ligne CRLF diffèrent).
- Le propriétaire avait dit « Ok for the deploy » dans la session cloud, mais la règle tient : **lui
  redemander son accord** juste avant.
- Étapes :
  1. `cd supabase/functions && deno test --allow-all` (114 tests attendus, tous verts).
  2. Avec l'accord : `supabase functions deploy parse-recipe --project-ref gddlqvgzoyixfzxctmyq --import-map supabase/functions/deno.json --yes`
  3. Essai : importer un lien YouTube de recette dans l'application.
- Aucune migration n'est liée à ce déploiement.

### 2.2 Générer le fichier des prix estimés

- Conception : `.kiro/specs/smart-recipes/prix-estimes.md`. Mode d'emploi : `tools/prices/README.md`.
- Le fichier livré `shared/src/main/resources/ingredient_prices_fr.json` ne contient pour l'instant
  que les entrées « à ignorer » (sel, eau…) : **aucun prix ne s'affiche** dans l'application, c'est
  normal (le propriétaire l'a remarqué sur la dernière build).
- Le cloud ne pouvait pas joindre `api.insee.fr` ni `prices.openfoodfacts.org`.
- Étapes (Node 18+, aucune dépendance) :
  1. Compléter les `insee.idbank` de `tools/prices/mapping.json` (aucun n'est rempli) : séries
     mensuelles actives des « Prix moyens de vente de détail » sur insee.fr. Sans idbank, un
     ingrédient est chiffré avec Open Prices, ou reste non estimé.
  2. `node --test tools/prices/build-prices.test.mjs` (7 tests).
  3. `node tools/prices/build-prices.mjs --dry-run` : regarder les prix trouvés et les ingrédients
     sans prix (corriger leurs catégories Open Prices dans `mapping.json`).
  4. `node tools/prices/build-prices.mjs` : écrit le fichier, refuse si moins de 80 % des
     ingrédients ont un prix ou si un prix varie de plus de ×2 (`--allow cle1,cle2`).
  5. Compiler, vérifier sur le téléphone (fiche recette : « ≈ x € par portion » ; liste de courses :
     total et, sous la liste, le texte d'avertissement), commit, push.
- Téléchargements : l'API Insee et Open Prices sont des appels réseau ; le propriétaire avait
  approuvé la fonctionnalité, mais lui confirmer avant de lancer le script.
- Licence : le fichier dérivé d'Open Prices est sous ODbL (à décider avec la publication du dépôt,
  `prix-estimes.md` §8).

### 2.3 Vérifications sur le téléphone et la montre

APK à installer (sur le PC, version normale, pas « Faitout (cloud) ») puis à vérifier :
- l'analyse continue appli fermée (service de premier plan `dataSync`, à déclarer dans la Play
  Console) ; « Améliorer avec l'IA » remplace le titre ; « Ajouter aux courses » sur la fiche ; appui
  long sur un article des courses ;
- minuteurs depuis les étapes, notification sur l'écran verrouillé, « Live Update » Android 16 ;
- **montre** : tuile « Cuisine en cours » et complication « Minuteur Faitout » ;
- cuisine mains libres (micro, « suivant », « retour », « répète », « minuteur ») ;
- widget d'écran d'accueil « Ce soir » ; livre PDF d'une collection ; batch cooking ;
- limites d'IA affichées (écran Importer, Compte › IA avancée) et étiquettes « IA » ;
- Communauté de nouveau visible (onglet, pseudo, carte sur la fiche, « Publier »).

## 3. Ce qui a été fait le 2026-12-07 (tout est commité et poussé)

Détail de chaque point dans `tasks.md`. Commits du plus ancien au plus récent :

| Commit | Contenu | Tâches |
|---|---|---|
| (avant `9b807d7`) | Communauté masquée, illustration IA retirée, « Ajouter aux courses », analyse appli fermée, titre par l'IA, appui long, suffixe `.cloud`, courses qui suivent le planning, « Ce soir ? » | S7–S15 |
| `9b807d7` | Régimes du foyer, étiquettes sans IA, ordre des rayons, nutrition de la semaine | S16–S18 |
| `e8b2e27` | Widget « Ce soir » | S19 |
| `489728c` | Minuteurs depuis les étapes, écran verrouillé, tuile et complication montre | S20 |
| `fc0598a` | Livre PDF, Mon frigo comme placard, semaine proposée, mains libres, imports Paprika/CSV/photos, vidéos (+ YouTube serveur), batch cooking | S21–S27 |
| `2cf34e1`, `d0c0ddb` | Prix estimés, phase 1 | S29 |
| `2b004f4`, `c58d3d0` | Corrections (arrondi des images vidéo, variété de la semaine, ktlint) | — |
| `0f95403` | Communauté rétablie (`COMMUNITY_IN_APP = true`) | S30 |
| `ca9846c` | Limites gratuites d'IA visibles, étiquetage « IA » (AI Act) | S31 |

Dernière vérification dans le cloud : ktlint + detekt OK, `:app` et `:wear` compilent, tests 434
`shared` + 110 `app` au vert, 114 tests Deno, 7 tests Node du script des prix. APK envoyés (release
5,6 Mo, debug 31,4 Mo, en « Faitout (cloud) »).

Origine de la liste des fonctionnalités : l'étude « discovery » publiée en artefact
(https://claude.ai/artifact/SB5nGFn7qNTV4Ueh8cZ9w3), mise en œuvre de l'effort le plus faible et de
l'impact le plus fort vers l'inverse.

## 4. Encore ouvert (par ordre conseillé)

> **État au 2026-12-07 au soir :** points 1 et 3 faits (S33) ; tout le reste est recopié dans `tasks.md`,
> bloc 23, qui fait foi désormais.

1. Déployer `parse-recipe` (§2.1) et générer les prix (§2.2).
2. **S28 Partage du foyer** (#4 de l'étude) : pas commencé. Migrations en production (foyer, membres,
   invitations, règles d'accès de la liste et du planning, planning synchronisé) : conception
   d'abord, essais pgTAP en local (`supabase start`, `supabase test db`, Docker sur le PC), puis
   `supabase db push --remote=gddlqvgzoyixfzxctmyq --dry-run` et accord du propriétaire avant `--yes`.
3. Changer de compte sans se déconnecter garde (et peut envoyer) les recettes locales du compte
   précédent : effacer les données locales quand l'identifiant change.
4. Reste de l'étude : offres payantes et Play Billing, limite de 3 vidéos par mois (quand
   l'abonnement existera), texte Play Store « Vos recettes vous appartiennent », conditions de
   TikTok et Instagram (le propriétaire).
5. Bouton de connexion Google (code prêt, client OAuth Android à créer pour l'App ID Faitout).
6. Parcours d'interface non couverts : publier et relire dans la Communauté, la montre, une session
   expirée.
7. Recette de test « Gâteau au yaourt de Mamie » dans la bibliothèque du propriétaire : demander
   avant de la supprimer.

## 5. Repères techniques ajoutés le 2026-12-07

- Prix : `shared/.../domain/pricing/` (`PriceCatalog`, `CostEstimator`), `app/.../pricing/`
  (`Prices`, `CostViews` : ligne de coût, feuille de détail « Je paie plutôt… », total de la liste,
  `PriceDisclaimer` en dernier élément de la liste de courses), mention des sources sous les mentions
  légales du compte.
- Quota d'IA : `shared/.../domain/ai/AiQuota.kt` (`AiQuotaMeter`, jour UTC, préférences `ai_quota`),
  branché dans `FunctionsDataSource` (`DataSources.kt`) ; affichage `app/.../ai/AiQuotaLine.kt`.
- Étiquettes IA : `ProvenanceLine` de la fiche (`ai_import_label` + « Signaler »), assistant de
  cuisine (`ai_answer_label`), nutrition (`ai_nutrition_label`), `ai_tags_added` (« par l'IA »).
- Montre : `CookingGlanceServices` (tuile, complication) ; téléphone : `TonightWidget`,
  `CookbookPdf`, `HandsFreeSession`, `BatchCooking`, `WeekPlanner`, `Pantry`, `VideoFrames`,
  `ForeignRecipes`.
- Pièges vus : ne jamais lancer deux builds Gradle en même temps (erreur KSP) ; ne pas lancer
  `deno fmt` sur les fichiers existants (reformate tout).
