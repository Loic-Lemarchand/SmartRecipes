# Revue utilisateur de Faitout — 14 décembre 2026

Demandée par Loïc : utiliser Faitout comme une vraie personne, critiquer, et corriger sans attendre ce qui
peut l'être (tâche R1, bloc 23 de `tasks.md`).

## Comment la revue a été faite

- **Site (espace connecté)** : vraiment utilisé, dans Chromium, sur ordinateur (1280 px) et sur téléphone
  (390 px), avec un faux Supabase (3 recettes, une liste de courses, une collection, une montre) : bibliothèque,
  fiche recette, mode cuisine, courses (ajout d'un article), planning (ajout d'un repas), frigo, compte, import,
  collections, famille et groupes, communauté, adresse inconnue.
- **Application Android** : pas d'émulateur ni de compilation possibles en cloud (dl.google.com bloqué). Revue
  par le code et par les textes (`res/values*`), en suivant les mêmes parcours. Ce qui ne se voit qu'en
  utilisant l'application reste à essayer sur le téléphone (voir la fin).

Branche : `claude/project-thread-3jpueh` (partie de la refonte `claude/project-thread-iyx4h6`, avec le site
de `claude/project-thread-311ohl`, PR 5).

## Corrigé dans cette branche

| # | Où | Ce qu'un utilisateur voyait | Correction |
|---|----|-----------------------------|------------|
| 1 | Site | Une adresse inconnue sous `/app/…` (lien ancien, faute de frappe) faisait **boucler la page** (« Maximum update depth exceeded »), page blanche. | Redirection en chemin absolu vers `/app/recipes`. |
| 2 | Site | En haut à droite, « **Se connecter** » restait affiché alors qu'on est connecté. | « Mon espace » quand une session existe dans le navigateur ; rien dans l'espace connecté (les onglets suffisent) ; « Fonctionnalités » caché dans l'espace connecté. |
| 3 | Site | Fiche recette, « Ajouter au planning » : le champ date faisait **180 px de haut**. | Le champ ne s'étire plus dans son libellé (`.inline-form label input`). |
| 4 | Site | Planning : « Lundi 14 **Déc.** » (majuscule à chaque mot). | Majuscule au premier mot seulement. |
| 5 | Site | Recettes sans photo : une grande case grise par carte ; sur téléphone, **une seule recette par écran**. | Bandeau bas (3:1) quand il n'y a pas de photo, dans la grille et dans « Ce soir ? ». |
| 6 | Site | « 1 **recettes** » sur une collection ; « 1 portions » possible partout. | Pluriels (même règle que l'application). |
| 7 | Site | Import : bouton « **Cuisiner** en arrière-plan », compris comme « lancer la cuisine ». | « Importer en arrière-plan ». |
| 8 | Site | Planning, choix d'une recette : « Chercher une rece » coupé dans la case du jour. | « Rechercher… ». |
| 9 | App + site | Recherche : « Recette, ingrédient, **tag**… » alors que partout ailleurs on dit « étiquette ». | « Recette, ingrédient, étiquette… ». |
| 10 | App + site | Bibliothèque vide : « Importez une recette **depuis un texte** » : on ignore qu'un lien, une photo ou une vidéo marchent. | « Importez-en une depuis un lien, une photo ou un texte, ou écrivez la vôtre. » |
| 11 | App + site | Prix : « 1 ingrédients sur 1 estimés ». | « Moyennes nationales · ingrédients estimés : 1 sur 1 ». |
| 12 | App | Fiche d'une recette sans photo : 340 dp de fond vide avant le titre, les ingrédients sous la ligne de flottaison. | 240 dp sans photo (340 dp avec photo, inchangé). |
| 13 | Site | Fiche recette sur téléphone : 6 boutons d'action avant les ingrédients (~1 100 px à défiler). | Partager, Exporter et Supprimer dans un menu « ⋯ ». |
| 14 | App + site | Mode cuisine, première étape « Couper la viande » : aucun ingrédient montré (« veau (épaule) » n'est pas cité). | À la première étape, si aucun ingrédient n'est cité, toute la liste sous « Mise en place ». |
| 15 | Site | Compte : « Famille et groupes » rangé sous « Appareils ». | Déplacé en tête de « Mon foyer ». |

## Ce qui marche bien (à garder)

- Ajout d'un article de courses en langage courant (« 2 kg pommes de terre ») : quantité, unité et rayon
  trouvés seuls ; total « au moins ≈ 3,90 € » utile.
- Fiche recette : portions ajustables, prix par ingrédient, « Cochez ce que vous avez déjà : le reste part dans
  la liste » est clair.
- Mode cuisine : grand texte, barre de progression, raccourcis clavier, mains libres, minuteurs indépendants,
  barre « en cuisine » qui suit sur les autres pages. Écran qui reste allumé.
- Les actions destructrices demandent confirmation (vider la liste, supprimer une recette, supprimer le compte
  avec case à cocher).
- Textes de l'application : complets dans les deux langues, sans jargon technique.

## Critiques non corrigées (choix ou travail plus large)

1. **Compte (site)** : « Préférences » demande « Enregistrer » alors que les autres réglages s'appliquent tout
   de suite ; « Mon frigo dans les courses » apparaît à deux endroits (Compte et Mon frigo). Proposition :
   enregistrement immédiat partout.
2. **Bibliothèque** : « 3 recettes · Sélectionner » est au-dessus du titre « Mes recettes » ; l'action de
   sélection y est peu visible.
3. **Date du planning (site)** : le champ date suit la langue du navigateur (12/14/2026 sur un navigateur
   anglais), pas celle du site.

## À essayer sur le téléphone (non vérifiable en cloud)

- Mode cuisine, première étape d'une recette dont l'étape 1 ne cite aucun ingrédient : « Mise en place ».
- Fiche d'une recette sans photo : bandeau de 240 dp, boutons « Photo libre de droits » bien placés, titre
  qui chevauche correctement.
- Premier lancement, connexion, bibliothèque vide : nouveau texte.
- `./gradlew ktlintFormat assembleDebug check` sur cette branche.
