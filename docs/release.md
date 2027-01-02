# Faitout — publication sur Google Play (France, EN + FR)

> ⚠️ **Brouillon, pas un avis juridique.** Les pages légales (`docs/site/`) et les réponses aux
> déclarations Google Play ci-dessous sont des propositions à vérifier par vous-même. Faites-les
> relire (idéalement par un avocat ou un juriste) **avant de lancer l'offre premium payante**, et
> relisez-les à chaque nouvelle fonction qui touche aux données.

Rédigé le 2026-11-07. Statut : ✅ fait · ⬜ à faire (par vous) · ➖ facultatif.

Vue d'ensemble à jour (qui fait quoi, ce qui est faisable maintenant) : `docs/demarches.md`.

Ordre conseillé : §1 → §2 → §3 → §4 → §5 → §6 → §7 → §8 → §9 → §10 (test fermé avec les amis)
→ §11 (production). §13 seulement avant le premium.

---

## 1. Compte développeur Google Play

1. ⬜ Créer un compte **personnel** sur [play.google.com/console](https://play.google.com/console)
   avec votre compte Google (25 $ US, paiement unique).
2. ⬜ Vérification d'identité : pièce d'identité au nom du compte de paiement, adresse, numéro
   de téléphone ; Google demande aussi de prouver l'accès à un **appareil Android réel** (appli
   Play Console sur le téléphone). Comptez quelques jours.
3. ⬜ **Statut de professionnel (DSA)** : Play Console → Paramètres → Statut de professionnel.
   Tant que l'application est gratuite et sans revenu, déclarez « non professionnel ». Dès le
   premium (§13), il faudra passer en « professionnel » : votre **adresse et votre téléphone
   deviennent publics** sur la fiche.
4. ⬜ Comptes personnels récents : la mise en production n'est possible qu'après un **test fermé
   d'au moins 12 testeurs inscrits pendant 14 jours consécutifs** (voir §10). Utilisez ce test
   fermé pour faire tester les amis dès maintenant.

## 2. Adresse de contact dédiée

5. ⬜ Créer une adresse e-mail publique dédiée (par exemple une adresse Gmail ou un alias
   « smartrecipes… »), séparée de votre adresse personnelle. Elle sera visible sur la fiche Play,
   dans les pages légales et sur l'écran de consentement OAuth.
6. ⬜ Activer la double authentification sur ce compte, et un transfert vers votre boîte
   habituelle pour ne rater ni signalement ni demande de suppression (délai de réponse : un mois).

## 3. Nom « Faitout »

7. ⬜ Vérifier que le nom n'est pas déjà une marque déposée pour des logiciels / applications
   (classes de Nice **9** et **42**, éventuellement 43) :
   - France : [data.inpi.fr](https://data.inpi.fr) (recherche « Faitout », « Smart Recipes ») ;
   - Union européenne : [EUIPO eSearch](https://euipo.europa.eu/eSearch/) et
     [TMview](https://www.tmdn.org/tmview/) (couvre aussi les marques nationales) ;
   - Google Play : rechercher « Faitout » sur le Play Store (titres proches = risque de
     confusion et de refus pour « usurpation »).
8. ➖ Si le nom est pris : changer le titre de la fiche (le nom affiché) suffit ; l'id
   `io.github.loic_lemarchand.faitout` n'a pas besoin de changer.

   > État au 2027-01-02 : « Mijote » est déposé par un tiers (INPI n° 5300512, classes 9 et 42), d'où
   > « Faitout », choisi par le propriétaire. À l'INPI, rien en classes 9 ni 42 pour « Faitout », mais
   > FAITOUT (n° 5053822, classes 25 et 43) et FAITOUT LOCAL (n° 4306561, classe 43 entre autres). Reste à
   > chercher « fait-tout », EUIPO et TMview, et à prendre l'avis d'un conseil avant de déposer et publier.

## 4. Pages légales sur GitHub Pages

Les pages sources sont dans `docs/site/` ; la copie embarquée dans l'application est dans
`app/src/main/assets/legal/` (mêmes fichiers, mêmes liens relatifs, lisibles hors ligne).

9. ⬜ Remplir les champs à compléter **dans les deux copies** (rechercher les crochets) :

   | Champ | Où le trouver |
   |---|---|
   | `[NOM DU RESPONSABLE]` | votre prénom et nom (le RGPD impose l'identité du responsable dans la politique de confidentialité) |
   | `[CONTACT_EMAIL]` | l'adresse créée au §2 (aussi dans les liens `mailto:`) |
   | `[ADRESSE POSTALE — facultative]` | à supprimer si vous ne la publiez pas ; obligatoire au §13 |
   | `[RÉGION SUPABASE]` | Dashboard Supabase → Project Settings → General → Region (par ex. « Europe — Paris (eu-west-3) ») |

   Mentions légales : garder **l'option A** (éditeur identifié) ou **l'option B** (éditeur non
   professionnel anonyme, identité confiée à l'hébergeur — prévue par la LCEN). Attention :
   l'option B ne dispense pas de nommer le responsable du traitement dans la politique de
   confidentialité ; elle n'a donc d'intérêt que si vous retirez aussi le nom de la politique,
   ce qui est discutable au regard du RGPD (art. 13). Option A recommandée.
   Vérifier aussi l'adresse de Supabase, Inc. indiquée dans les mentions légales (reprise de son
   DPA, à confirmer sur [supabase.com/legal](https://supabase.com/legal)).
10. ⬜ Choisir l'hébergement :
    - si le dépôt est **privé** (cas probable) : GitHub Pages exige un plan payant. Créer alors
      un **dépôt public séparé** (par ex. `smartrecipes-legal`) qui ne contient que le contenu
      de `docs/site/` à sa racine (`index.html`, `style.css`, `en/`, `fr/`), puis
      Settings → Pages → Source « Deploy from a branch » → `main` / `/ (root)` ;
    - si le dépôt est **public** : « Deploy from a branch » ne sert que `/` ou `/docs`, pas
      `/docs/site` ; utiliser Source « GitHub Actions » avec un workflow qui publie `docs/site`,
      ou le dépôt séparé ci-dessus (plus simple).
11. ⬜ URL obtenue : `https://loic-lemarchand.github.io/<dépôt>/` — pages à déclarer :
    - `…/fr/privacy.html` et `…/en/privacy.html` (politique de confidentialité) ;
    - `…/fr/delete-account.html` et `…/en/delete-account.html` (suppression du compte) ;
    - `…/index.html` (site web de l'application, facultatif).
12. ⬜ Ouvrir chaque page sur le téléphone (clair et sombre) et vérifier les liens.
13. ⬜ À chaque modification : éditer `docs/site/`, changer la date « Dernière mise à jour », puis
    recopier dans l'application (Git Bash, depuis la racine du dépôt) :
    `cp -r docs/site/en docs/site/fr docs/site/style.css docs/site/index.html app/src/main/assets/legal/`
    Une modification importante de la politique ou des conditions doit être annoncée dans
    l'application (30 jours avant pour les conditions).

## 5. Google Cloud (clé Gemini)

14. ✅ Facturation activée sur le projet Google Cloud de la clé Gemini (offre payante : Google
    n'entraîne pas ses modèles avec les données envoyées — c'est ce que dit la politique).
15. ⬜ Alertes de budget : Facturation → Budgets et alertes → budget mensuel avec alertes à
    **10 €, 20 € et 50 €** (e-mail). Une alerte ne bloque rien : ce sont les quotas ci-dessous
    qui plafonnent la dépense.
16. ⬜ Plafond de requêtes : API et services → Generative Language API → Quotas → baisser
    « Requests per day » (et par minute) du modèle utilisé à une valeur compatible avec le budget.
17. ⬜ Restreindre la clé : API et services → Identifiants → la clé → Restrictions d'API →
    **Generative Language API uniquement**. (Pas de restriction d'application : la clé n'est
    utilisée que par les fonctions Supabase.) Si la clé a fuité un jour : la régénérer et refaire
    `supabase secrets set GEMINI_API_KEY=…` (vous tapez la clé vous-même).

## 6. Supabase

> Dimensionnement pour 10 000 utilisateurs, coût estimé et réglages à jour (2026-11-09) :
> [`production-settings.md`](production-settings.md). Il remplace les valeurs ci-dessous quand
> elles diffèrent.

18. ⬜ Limites d'IA, dimensionnées au budget (vous tapez la commande ; aucune n'est un secret,
    mais ne les mélangez pas avec la clé) :

    ```bash
    supabase secrets set AI_DAILY_LIMIT_PER_USER=20 AI_DAILY_LIMIT_PER_GUEST=5 AI_DAILY_LIMIT_GLOBAL=2000 AI_DAILY_IMAGE_LIMIT=3
    ```

    - `AI_DAILY_LIMIT_GLOBAL` (lu dans `supabase/functions/parse-recipe/quota.ts`) est le total
      d'appels **pour tous les utilisateurs** par jour. La valeur par défaut, **200**, bloquerait
      tout le monde dès quelques dizaines d'utilisateurs actifs.
    - Pour le dimensionner : coût moyen d'un appel lu dans la vue `ai_cost_per_user_month`
      (éditeur SQL : `select sum(cost_usd)/sum(calls) from ai_cost_per_user_month;`), puis
      limite globale ≈ budget quotidien ÷ coût moyen.
    - `AI_DAILY_IMAGE_LIMIT` : images générées par utilisateur et par jour (les plus chères).
    - Vérifier avec `supabase secrets list` qu'**aucun** `DEEPSEEK_API_KEY` n'est défini (voir §14).
19. ⬜ Création de comptes anonymes (mode invité) : Authentication → Rate Limits → limiter les
    connexions anonymes par heure et par IP (défaut 30). ➖ CAPTCHA (Authentication → Attack
    Protection, hCaptcha ou Turnstile) : **demande une modification de l'application** (envoyer
    le jeton CAPTCHA à la connexion) — à prévoir avant le lancement public si les abus arrivent.
20. ⬜ E-mails d'authentification : le serveur SMTP intégré de Supabase n'envoie qu'aux membres
    de l'équipe du projet et à très faible débit. Avant le test avec les amis, configurer un
    **SMTP personnalisé** (Authentication → Emails → SMTP Settings, par ex. Brevo ou Resend)
    avec l'adresse du §2, sinon la réinitialisation du mot de passe ne leur arrivera pas.
21. ⬜ Redirect URL `smartrecipes://auth/callback` (Authentication → URL Configuration), si ce
    n'est pas déjà fait (`docs/setup-checklist.md`).
22. ⬜ **Au lancement public : passer au plan Pro (~25 $/mois).** Le plan gratuit met le projet
    en pause après 7 jours sans activité et n'a pas de sauvegarde. Pro : sauvegardes
    quotidiennes, pas de pause. Garder le « spend cap » activé.

## 7. Clé de signature (upload key)

23. ⬜ Créer la clé d'envoi à la racine du dépôt (`*.keystore` est ignoré par git). Vous tapez
    vous-même les mots de passe quand `keytool` les demande :

    ```bash
    keytool -genkeypair -v -keystore smartrecipes-upload.keystore -alias upload -keyalg RSA -keysize 2048 -validity 10000
    ```

24. ⬜ Créer `keystore.properties` à la racine (ignoré par git, lu par `app/build.gradle.kts` et
    `wear/build.gradle.kts`, chemin relatif à la racine du dépôt) :

    ```properties
    storeFile=smartrecipes-upload.keystore
    storePassword=…
    keyAlias=upload
    keyPassword=…
    ```

25. ⬜ **Sauvegarder** le fichier `.keystore` et les mots de passe **hors du PC** (gestionnaire de
    mots de passe + clé USB ou stockage chiffré). Sans eux, plus de mise à jour possible sans
    passer par le support Google.
26. ⬜ À la création de l'application (§9), accepter **Play App Signing** : Google garde la clé de
    signature finale, votre clé ne sert qu'à envoyer les bundles (elle peut être réinitialisée
    via le support si elle est perdue).

## 8. Connexion Google pour le nouvel identifiant

27. ⬜ Google Cloud Console → API et services → Identifiants → **nouveau client OAuth de type
    Android** : package `io.github.loic_lemarchand.faitout`, avec **une entrée par
    empreinte SHA-1** :
    - debug (`.\gradlew.bat :app:signingReport`) ;
    - clé d'envoi (`keytool -list -v -keystore smartrecipes-upload.keystore -alias upload`) ;
    - clé de signature Play (Play Console → Tester et publier → Intégrité de l'application →
      Signature de l'application, après le premier envoi).
28. ⬜ Le client **Web** (ID et secret dans Supabase → Authentication → Providers → Google) ne
    change pas.
29. ⬜ Écran de consentement OAuth : nom « Faitout », adresse d'assistance = adresse du §2,
    liens vers la politique de confidentialité et la page d'accueil (§4), puis **publier en
    production** (en mode « Test », seuls les utilisateurs listés peuvent se connecter).

## 9. Bundles et fiche Play

30. ⬜ Augmenter `app.versionCode` de 2 dans `gradle.properties` (la montre prend +1), puis :

    ```bash
    ./gradlew :app:bundleRelease :wear:bundleRelease
    ```

    Fichiers : `app/build/outputs/bundle/release/app-release.aab` et
    `wear/build/outputs/bundle/release/wear-release.aab`.
31. ⬜ Play Console → Créer une application : nom « Faitout », langue par défaut
    **français (France)**, Application, **Gratuite**.
32. ⬜ Montre : Tester et publier → Paramètres avancés → **Facteurs de forme → ajouter Wear OS**,
    puis envoyer le bundle montre dans la même fiche (piste dédiée Wear OS), avec des captures
    rondes de la montre.
33. ⬜ Fiche principale (FR + traduction EN, textes au §12) : icône 512 × 512, image de
    présentation 1024 × 500, au moins 2 captures téléphone (voir `docs/screenshots/`),
    catégorie **Cuisine et boissons** (Food & Drink), adresse du §2, site web (§4).
34. ⬜ Pays : **France** uniquement pour commencer.

### Déclarations (Règles relatives aux applis → Contenu de l'application)

| Déclaration | Réponse proposée |
|---|---|
| Règles de confidentialité | URL `…/fr/privacy.html` |
| Accès à l'application | **Aucune connexion nécessaire** (mode invité). ➖ Fournir un compte de test pour que l'examinateur voie la communauté. |
| Annonces | **Non**, pas de publicité |
| Classification du contenu (IARC) | voir ci-dessous |
| Public cible | **16 ans et plus** (tranches 16–17 et 18+), pas destinée aux enfants |
| Sécurité des données | voir §11 |
| Suppression du compte | URL `…/fr/delete-account.html` ; suppression partielle possible : oui |
| Service au premier plan | Type « **special use** » : minuteurs de cuisine lancés par l'utilisateur, avec alarme à la fin ; le minuteur doit continuer quand l'écran est éteint ou l'application en arrière-plan. Vidéo courte demandée (lancer un minuteur, verrouiller, l'alarme sonne). |
| Alarmes exactes | Le téléphone déclare `USE_EXACT_ALARM`, réservé par Google aux applications **dont la fonction principale** est une alarme ou un minuteur : risque de refus. Si refus : retirer `USE_EXACT_ALARM` et garder `SCHEDULE_EXACT_ALARM` (l'utilisateur l'accorde). |
| Intent plein écran | La montre déclare `USE_FULL_SCREEN_INTENT` : déclaration demandée (alarme de fin de minuteur). Même risque : sinon, notification classique. |
| Applications de santé | Les estimations nutritionnelles peuvent être vues comme « nutrition » : répondre selon l'interface (pas une application médicale). |
| Actualités, finances, gouvernement, COVID | Non |

**Classification IARC** : catégorie « Toutes les autres applications » (ou Référence/Éducation).
Violence, sexe, langage grossier, jeux d'argent : non. Alcool : les recettes peuvent citer du vin
ou de l'alcool comme ingrédient (répondre « références » si la question est posée). Interaction
entre utilisateurs / **contenu généré par les utilisateurs : oui** (recettes publiées, pseudos,
notes), avec signalement et modération. Partage de la position : non. Achats numériques : non
(pour l'instant). Navigateur web non restreint : non.

## 10. Test fermé (les amis)

35. ⬜ ➖ Test interne d'abord (jusqu'à 100 testeurs, pas d'examen) pour vérifier les bundles.
36. ⬜ Tester et publier → **Test fermé** → créer une liste d'e-mails (adresses Google des
    amis), envoyer les bundles téléphone + montre, faire passer l'examen.
37. ⬜ Chaque testeur ouvre le **lien d'inscription** et installe l'application. Il faut
    **au moins 12 testeurs inscrits pendant 14 jours consécutifs** (un testeur qui se
    désinscrit ne compte plus : prévoir 15 à 20 amis).
38. ⬜ Recueillir les retours (signalement de résultats d'IA, e-mails), corriger, renvoyer
    (versionCode + 2 à chaque fois).

## 11. Production

39. ⬜ Après les 14 jours : Tableau de bord → **Demander l'accès à la production** (questionnaire
    sur le test : nombre de testeurs, retours, corrections).
40. ⬜ Passer Supabase en Pro (§6), relever les limites d'IA selon le budget, vérifier les
    alertes de budget.
41. ⬜ Publier en production (déploiement progressif conseillé : 20 % puis 100 %).

### Sécurité des données — réponses proposées

Réponses générales : l'application **collecte** des données ; **chiffrement en transit : oui** ;
**suppression sur demande : oui** (dans l'application et via la page `delete-account.html`) ;
méthodes de connexion : e-mail + mot de passe, Google, sans compte (anonyme) ; aucune donnée
**partagée** au sens de Google Play (Gemini, Supabase et Google Sign-In agissent comme
prestataires pour notre compte ; la recherche Openverse et les photos libres sont lancées par
l'utilisateur). Pas de publicité, pas de mesure d'audience.

| Type de données (Play) | Collectée | Partagée | Finalités | Facultative ? |
|---|---|---|---|---|
| Infos personnelles → Adresse e-mail | Oui | Non | Fonctionnement de l'appli, gestion du compte | Oui (mode invité possible) |
| Infos personnelles → ID utilisateur | Oui | Non | Fonctionnement de l'appli, gestion du compte, prévention des fraudes | Non (identifiant anonyme obligatoire) |
| Infos personnelles → Autres infos (pseudo public) | Oui | Non | Fonctionnement de l'appli (communauté) | Oui |
| Photos et vidéos → Photos | Oui | Non | Fonctionnement de l'appli (photos de recettes, frigo, lecture par l'IA) | Oui |
| Activité dans l'appli → Autre contenu généré par l'utilisateur (recettes, listes, frigo, notes, signalements) | Oui | Non | Fonctionnement de l'appli | Non |
| Activité dans l'appli → Interactions avec l'appli (progression de cuisine, recettes cuisinées, notes données) | Oui | Non | Fonctionnement de l'appli | Non |
| ID de l'appareil ou autres ID (association de la montre) | Oui | Non | Fonctionnement de l'appli | Oui |
| Infos sur l'appli et performances (journaux d'utilisation de l'IA : jetons, coût) | Oui | Non | Analyse (coût), prévention des abus | Non |

Non collectés : position, contacts, agenda, messages, fichiers audio, santé et forme, finances,
historique de navigation, identifiant publicitaire, journaux de plantage. L'adresse IP n'est
gardée que dans les journaux techniques de l'hébergeur (quelques jours), sans en déduire de
position.

## 12. Textes de la fiche

Mis à jour le 2026-12-14 (planning, familles, site, coût des courses, PDF, vidéo ; 2 630 et 2 356 caractères).
Vérifiés : titre ≤ 30, description courte ≤ 80, description complète ≤ 4000 caractères. Pas
d'emoji, de majuscules en série, de « gratuit » ni de « n° 1 » dans le titre (règles Play).

### Français (langue par défaut)

**Titre** : `Faitout : mes recettes`

**Description courte** : `Importez, rangez et cuisinez vos recettes pas à pas, sur téléphone et montre.`

**Description complète** :

```text
Faitout rassemble toutes vos recettes au même endroit et vous accompagne jusqu'au plat, sur votre téléphone, votre montre Wear OS et votre ordinateur.

IMPORTEZ EN UN GESTE
• Collez un lien, un texte, une vidéo de recette ou prenez une photo d'un livre : la recette est mise en forme automatiquement (ingrédients, étapes, temps).
• Le texte des photos est lu directement sur le téléphone ; l'IA ne prend le relais que si nécessaire.
• Vérifiez et corrigez avant d'enregistrer.

RANGEZ ET RETROUVEZ
• Collections, étiquettes, recherche par titre ou ingrédient, favoris et notes personnelles.
• Ajustez le nombre de portions.
• Exportez vos recettes ou un livre de recettes en PDF quand vous voulez.

CUISINEZ PAS À PAS
• Mode cuisine en grand, étape par étape, écran allumé.
• Plusieurs minuteurs à la fois, avec alarme, même téléphone verrouillé.
• Sur la montre : suivez les étapes et les minuteurs au poignet, les mains libres.
• Assistant de cuisine pour une question en cours de route.

ORGANISEZ LA SEMAINE
• Planning des repas : proposez la semaine en un geste, ajustez les portions de chaque repas.
• Liste de courses de la semaine, qui suit le planning, et batch cooking pour tout préparer d'avance.

FAITES VOS COURSES
• Listes de courses générées depuis vos recettes, rangées par rayon, avec un coût estimé.
• « Mon frigo » : notez ce que vous avez et trouvez des idées de recettes avec ces ingrédients.

EN FAMILLE
• Créez une famille : recettes, liste de courses et planning partagés, à jour sur le téléphone de chacun.
• Ou un groupe d'amis pour vous partager des recettes.

PARTAGEZ AVEC LA COMMUNAUTÉ
• Publiez vos recettes sous un pseudo, découvrez celles des autres, notez-les, créez vos variantes.
• Chaque recette est relue par une IA puis vérifiée par des membres avant d'être visible de tous.

AUSSI SUR ORDINATEUR
• Retrouvez votre compte sur le site de Faitout : bibliothèque, éditeur, courses, planning et mode cuisine.

SANS COMPTE POUR COMMENCER
• Utilisez l'application tout de suite, sans inscription. Créez un compte (e-mail ou Google) quand vous voulez partager en famille, publier dans la communauté ou associer votre montre : vos recettes vous suivent.

RESPECT DE VOS DONNÉES
• Pas de publicité, pas de pistage.
• Vos recettes privées ne sont visibles que par vous et ceux avec qui vous les partagez.
• Export et suppression de vos données à tout moment depuis l'application.

Les estimations de l'IA (nutrition, allergènes, quantités, cuissons) et les prix sont indicatifs : vérifiez toujours avant de cuisiner.

Photos libres fournies via Openverse et Wikimedia Commons, créditées à leurs auteurs.
```

### English

**Title**: `Faitout: Recipe Keeper`

**Short description**: `Import, organise and cook your recipes step by step, on your phone and watch.`

**Full description**:

```text
Faitout keeps all your recipes in one place and guides you all the way to the plate, on your phone, your Wear OS watch and your computer.

IMPORT IN ONE GESTURE
• Paste a link, a text or a recipe video, or take a photo of a cookbook: the recipe is formatted automatically (ingredients, steps, times).
• Text in photos is read right on your phone; AI only steps in when needed.
• Check and correct before saving.

ORGANISE AND FIND
• Collections, tags, search by title or ingredient, favourites and personal notes.
• Scale the number of servings.
• Export your recipes, or a PDF cookbook, whenever you want.

COOK STEP BY STEP
• Large cooking mode, one step at a time, screen kept on.
• Several timers at once, with an alarm, even when the phone is locked.
• On the watch: follow steps and timers on your wrist, hands free.
• Cooking assistant for a question along the way.

PLAN THE WEEK
• Meal plan: fill the week in one tap, adjust the servings of each meal.
• A weekly shopping list that follows the plan, and batch cooking to prepare everything ahead.

DO YOUR SHOPPING
• Shopping lists built from your recipes, sorted by aisle, with an estimated cost.
• "My fridge": note what you have and get recipe ideas with those ingredients.

WITH YOUR FAMILY
• Create a family: shared recipes, shopping list and meal plan, up to date on everyone's phone.
• Or a group of friends to share recipes with.

SHARE WITH THE COMMUNITY
• Publish your recipes under a pseudonym, discover other members' recipes, rate them, make your own variants.
• Every recipe is reviewed by an AI, then verified by members before everyone can see it.

ALSO ON YOUR COMPUTER
• Find your account on the Faitout website: library, editor, shopping, meal plan and cooking mode.

NO ACCOUNT NEEDED TO START
• Use the app right away, without signing up. Create an account (e-mail or Google) when you want to share with your family, publish in the community or link your watch: your recipes come with you.

YOUR DATA IS RESPECTED
• No ads, no tracking.
• Your private recipes are visible only to you and the people you share them with.
• Export or delete your data at any time from the app.

AI estimates (nutrition, allergens, quantities, cooking) and prices are indicative: always check before cooking.

Free photos provided through Openverse and Wikimedia Commons, credited to their authors.
```

> Vérifier que chaque fonction citée est bien présente dans la version envoyée (rayons des
> courses, portions, écran allumé, plusieurs minuteurs) et retirer les lignes qui ne le sont pas : Google refuse
> les descriptions trompeuses.

## 13. Avant l'offre premium payante

41 bis. ⬜ **Domiciliation d'entreprise** (ajouté le 2026-12-14) : contrat avec une société de domiciliation
    agréée par la préfecture. Son adresse remplace celle de votre domicile partout où l'adresse devient
    publique (registre des entreprises, mentions légales, fiche Play en statut professionnel, n° 44).
    À faire avant la déclaration de la micro-entreprise (n° 42), qui demande l'adresse.
42. ⬜ Statut : **micro-entreprise** (déclaration sur [autoentrepreneur.urssaf.fr](https://www.autoentrepreneur.urssaf.fr)),
    obtenir le **SIRET** ; franchise en base de TVA possible, mais pour les ventes sur Google Play
    dans l'UE, **Google collecte et reverse la TVA** au consommateur final.
43. ⬜ Play Console → **profil marchand** (Paramètres → Profil de paiement), compte bancaire.
44. ⬜ **Statut de professionnel DSA** : passer en « professionnel » → adresse et téléphone publics.
45. ⬜ Intégrer **Google Play Billing** (bibliothèque Play Billing ; abonnements ou achat unique),
    vérification des achats côté serveur. Commencé le 2026-12-14 (abonnement mensuel + annuel, coupé par
    défaut) : voir `.kiro/specs/smart-recipes/offre-payante.md`, §4 pour la mise en route.
46. ⬜ (brouillon du 2026-12-14 : `docs/brouillons/cgv-faitout-premium.md`, avec les points à trancher par le juriste et le texte « Achats » de la politique) Rédiger des **CGV** (conditions générales de vente) : prix, durée, renouvellement,
    résiliation, et **renonciation expresse au droit de rétractation** pour un contenu numérique
    fourni immédiatement (art. L221-28 du Code de la consommation : case à cocher avant l'achat
    + confirmation sur support durable).
47. ⬜ Désigner un **médiateur de la consommation** (obligatoire pour un professionnel, art.
    L612-1) et l'indiquer dans les CGV et les conditions d'utilisation.
48. ⬜ Mettre à jour : mentions légales (SIRET, adresse), politique de confidentialité (données
    d'achat traitées par Google Play), conditions d'utilisation (§8 « Offres payantes »),
    réponses « Sécurité des données » (achats) et IARC (achats numériques : oui).
49. ⬜ Faire relire l'ensemble par un juriste.

## 14. Points de vigilance

- **DeepSeek** : le code sait appeler DeepSeek (`supabase/functions/_shared/deepseek.ts`), et
  `routeFor` (`_shared/ai.ts`) l'utilise **dès que `DEEPSEEK_API_KEY` est défini**, même avec
  `AI_TEXT_PROVIDER=gemini` (secours en cas de panne de Gemini). Les pages légales ne le
  mentionnent pas. **Ne jamais définir cette clé** sans avoir d'abord mis à jour la politique de
  confidentialité (données traitées **en Chine**, pays sans décision d'adéquation : information
  des utilisateurs, clauses contractuelles types, analyse d'impact du transfert), les réponses
  « Sécurité des données » et l'avoir annoncé aux utilisateurs.
- **Nouveau destinataire ou nouvelle donnée** (outil de plantage, analytics, autre IA…) : mettre
  à jour la politique, la page de suppression et la section « Sécurité des données » **avant**
  l'envoi de la version.
- **Publications après suppression du compte** : elles restent visibles avec « Auteur supprimé »
  (`community_variants.author_id … on delete set null`). C'est ce que disent les pages ; si
  l'application permet un jour de retirer ses publications en un geste, l'indiquer sur
  `delete-account.html`.
- **Demandes par e-mail** (suppression, accès, signalement, contestation) : répondre sous un
  mois ; garder une trace simple (date, demande, suite donnée).
