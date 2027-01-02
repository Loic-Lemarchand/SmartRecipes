# Faitout — essais à la main avant une publication

Liste de contrôle à suivre sur un vrai téléphone (et la montre) avant chaque envoi sur Google Play
(test fermé ou production). Les tests automatiques (`./gradlew assembleDebug check`, `deno test`,
pgTAP) ne couvrent ni l'appareil, ni les services Google, ni deux appareils à la fois.

Préparer : APK `localRelease` installé par-dessus l'ancienne version (pas de désinstallation, pour
vérifier la mise à jour), un compte de test (jamais les vraies recettes du propriétaire), un second
téléphone pour le foyer, la montre appairée. Noter la date, la version (`versionName`) et le résultat
de chaque ligne (✅, ❌ + ce qui s'est passé).

## 1. Premier lancement et compte

1. ⬜ Installation neuve : l'application s'ouvre sans compte (invité), la bibliothèque est vide.
2. ⬜ Invité : importer un lien, cuisiner, ajouter aux courses — tout marche sans compte.
3. ⬜ « Continuer avec Google » : choix du compte, connexion, les recettes de l'invité sont versées
   dans le compte (rien de perdu). Fermer la fenêtre Google : retour à l'écran, sans message.
4. ⬜ Création d'un compte par e-mail : message « Vérifiez vos e-mails » ; « Se connecter » avant le clic
   refusé avec l'explication ; le lien ouvre « Adresse confirmée » sur le site ; « Se connecter » marche,
   les recettes de l'invité sont dans le compte.
4 ter. ⬜ Une adresse = un compte : compte e-mail puis « Continuer avec Google » (même adresse) → « Compte Google
   relié » ; compte Google puis « Créer un compte » ou « Se connecter » par e-mail → renvoi vers Google, puis
   « Ajouter un mot de passe ? » ; ensuite les deux moyens ouvrent le même compte.
4 bis. ⬜ « Mot de passe oublié ? » : e-mail reçu, la page du site enregistre le nouveau mot de passe, connexion
   avec lui ; un lien déjà servi affiche « expiré ».
5. ⬜ Déconnexion puis reconnexion : recettes, collections, liste, frigo et planning revenus.
6. ⬜ Changement de compte sans déconnexion : rien du premier compte ne reste visible.
7. ⬜ Suppression du compte (« SUPPRIMER ») : retour à l'invité, plus rien côté serveur.

## 2. Importer

8. ⬜ Lien d'un site de recettes (Marmiton…) : recette complète en moins de 10 s (budget), photo.
9. ⬜ « Partager → Faitout » depuis Chrome : carte « en cuisson », retour à Chrome.
10. ⬜ Photo d'une fiche papier (texte net : lu sur le téléphone ; manuscrit : lu par l'IA).
11. ⬜ Vidéo YouTube (description et sous-titres) ; vidéo partagée depuis la galerie.
12. ⬜ Application fermée pendant l'analyse : la notification arrive, une seule recette créée.
13. ⬜ Hors ligne : texte collé analysé sur le téléphone, envoyé au retour du réseau.
14. ⬜ Fichier `.smartrecipes`, export Paprika, CSV : aperçu, recettes déjà présentes décochées.

## 3. Bibliothèque et fiche

15. ⬜ Recherche, étiquettes, tri, grille ou liste, « Pour mon foyer », « Ce soir ? ».
16. ⬜ Fiche : portions (quantités recalculées, ½), prix par ingrédient, favori, minuteur d'étape.
17. ⬜ Menu « ⋮ » : partager en texte (messagerie), ajouter à une collection (cocher, créer),
    exporter, supprimer.
18. ⬜ Source cliquable (ouvre la page d'origine) ; « Mes notes » : étoiles et texte gardés après
    redémarrage et sur un autre appareil.
19. ⬜ Modifier une recette : changements gardés, retour arrière demande confirmation.

## 4. Cuisine, minuteurs, montre

20. ⬜ Mode cuisine : une étape par page, écran allumé, minuteurs multiples, alarme de fin
    écran verrouillé, « +1 min », arrêt.
21. ⬜ Mains libres : « suivant », « retour », « répète », « minuteur ».
22. ⬜ Montre : connexion automatique depuis le téléphone, recettes synchronisées, cuisine lancée
    sur le téléphone suivie sur la montre (étape, minuteurs), et l'inverse.
23. ⬜ Tuile « Cuisine en cours » et complication « Minuteur Faitout ».
24. ⬜ Montre seule (téléphone éteint) : recettes, favoris, courses, cuisine.

## 5. Courses, planning, foyer

25. ⬜ « Ajouter aux courses » depuis la fiche (ingrédients cochés exclus, Mon frigo exclu).
26. ⬜ Planning : « Proposer la semaine », liste créée puis mise à jour quand le planning change.
27. ⬜ Ordre des rayons, appui long pour modifier un article, « Partager la liste » (messagerie).
28. ⬜ Foyer à deux téléphones (P14) : invitation par code et par lien, liste et planning partagés,
    changements de l'autre visibles en direct sur l'écran Courses.

## 6. Communauté et IA

29. ⬜ Publier une recette (pseudo, règles, revue IA), la retrouver dans la recherche.
30. ⬜ Ajouter une recette publique, la noter, la signaler.
31. ⬜ Limite d'IA du jour affichée ; message clair une fois atteinte.
32. ⬜ « Signaler ce résultat » sur un contenu de l'IA.

## 7. Robustesse et budgets

33. ⬜ Démarrage à froid < 2 s (release, téléphone récent) : chronométrer 3 fois, garder la médiane.
34. ⬜ Import d'un lien < 10 s ; noter le temps pour 3 sites différents.
35. ⬜ Mode avion pendant une modification : rien de perdu, synchronisé au retour.
36. ⬜ Rotation de l'écran, police agrandie (paramètres d'accessibilité), TalkBack sur l'écran
    d'accueil, langue anglaise (Réglages › Langue).
37. ⬜ Taille de l'APK release (≈ 5 Mo) et absence de plantage dans Play Console › Android vitals
    après le test fermé.
