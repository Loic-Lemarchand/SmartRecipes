# Lots de recettes pour la Communauté (tâche P12)

Des recettes reformulées dans un chat (sans API d'IA) deviennent un **lot** : un dossier du PC, relu puis publié
depuis la console d'administration (page « Lots à relire »). Rien n'est publié par ces outils.

## 1. Brouillons

Un fichier texte par paquet, par exemple `brouillons/01.txt`, au format compact décrit en tête de `lot.ts` :

```
=== 10361_2
titre: Œufs en meurette
desc: Texte libre sur une ligne.
portions: 4
temps: 30 45 75          (préparation, cuisson, total en minutes ; « - » si inconnu)
difficulte: MEDIUM       (EASY, MEDIUM, HARD)
cuisine: française
tags: entrée, œufs
regimes: VEGETARIAN      (seulement si certain)
score: 0.9               (relecture de Claude, 0.9 par défaut)
remarque: ce qui a été changé ou estimé (autant de lignes que voulu)
ingredients:
## Sauce                 (groupe, jusqu'au suivant)
150 g lard paysan
8 œufs extra-frais | note
2 {branche} thym         (unité libre entre accolades)
- sel                    (sans quantité)
etapes:
Texte de l'étape. [3 min]   ([1 h 30], [45 s] : minuteur)
```

## 2. Construire et vérifier

```
deno run --allow-read --allow-write tools/communaute-lot/construire.ts \
  --brouillons <dossier des brouillons> --sources <academie-du-gout/data> --lot <dossier du lot>
```

- Lit les sources (`recipes/<id>.json`) en lecture seule, écrit `recettes/<id>.json` (format `faitout-lot/1`),
  copie `images/<id>.jpg` (pour comparer ; jamais publiée) et `lot.json`.
- Vérifie chaque recette avec les règles de la base (`web/shared/lot.ts`, `checkContent`) : s'arrête en erreur
  si une recette ne passe pas.
- Peut être relancé : une recette retouchée, publiée ou écartée dans la console n'est jamais réécrite.

Tests : `deno test --allow-read tools/communaute-lot/` ; aller-retour du texte de la console sur un vrai lot :
`LOT_DIR=<dossier du lot> deno test --allow-read --allow-env tools/communaute-lot/aller_retour_test.ts`.

## 3. Relire et publier (console)

Console → « Lots à relire » → « Ouvrir le dossier du lot » (Chrome ou Edge). Pour chaque recette : relire,
retoucher (« Enregistrer » écrit dans le fichier, état « retouchée »), choisir le plat (existant ou nouveau),
puis « Publier » : la fonction `admin` (action `community_import`) revalide le contenu et appelle
`community_submit_version` avec l'administrateur comme auteur. Republier une recette déjà publiée ajoute une
version à la même publication (identifiant de source déterministe). « Écarter » la met de côté.
