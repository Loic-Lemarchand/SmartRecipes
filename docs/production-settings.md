# Faitout — réglages de production avant le lancement

> **Rappel** : à reprendre dès qu'une première version est prête à publier (test fermé ou
> production). Les étapes générales de publication sont dans [`release.md`](release.md) ; ce
> fichier ne garde que les **réglages du projet Supabase et de Google Cloud** à faire pour tenir
> la charge et maîtriser le coût.

Rédigé le 2026-11-09 à partir de mesures en lecture seule sur la production
(`gddlqvgzoyixfzxctmyq`). Statut : ⬜ à faire (par vous) · ✅ fait.

Hypothèse de dimensionnement : **10 000 utilisateurs actifs par mois** (1 000 premium,
9 000 gratuits), **génération d'images désactivée**, **Mon frigo gardé**.

---

## 1. Ce qui bloquerait aujourd'hui

| Limite | Valeur actuelle | Effet avec 10 000 utilisateurs |
|---|---|---|
| Plafond IA commun (`AI_DAILY_LIMIT_GLOBAL`, non défini) | 200 appels/jour pour **tout le monde** | épuisé en début de journée, l'IA refusée à tous |
| E-mails d'authentification (SMTP intégré) | 2 e-mails/heure pour tout le projet | confirmations d'inscription et mots de passe oubliés perdus |
| Plan gratuit : stockage des photos | 1 Go | dépassé (≈ 30 Ko de photos par recette) |
| Plan gratuit : trafic sortant | 5 Go + 5 Go en cache par mois | dépassé (photos de la communauté, synchronisations) |
| Plan gratuit : sauvegardes | aucune | une erreur = recettes perdues |
| Invités par adresse IP | 30/heure | gênant sur un Wi-Fi partagé (bureau, salon, démo) |

Mesures du 2026-11-09 : base 16 Mo, photos 2,6 Mo, 162 comptes (dont 159 invités créés par le
bogue de démarrage corrigé le 2026-11-09), 68 recettes. Une recette pèse ≈ 10 Ko en base et
≈ 30 Ko de photos.

## 2. Réglages à faire

### Supabase (tableau de bord)

1. ⬜ **Passer au plan Pro** (Organization → Billing, 25 $/mois) et **garder le « spend cap »
   activé** : au-delà d'un quota, le service est limité au lieu d'être facturé. Inclus : 100 000
   utilisateurs actifs/mois, base 8 Go, photos 100 Go, trafic 250 Go + 250 Go en cache,
   2 millions d'appels de fonctions, sauvegardes quotidiennes gardées 7 jours, instance Micro
   (1 Go de RAM).
2. ⬜ **SMTP personnalisé** (Authentication → Emails → SMTP Settings ; par ex. Brevo ou Resend),
   avec l'adresse de contact dédiée (`release.md` §2). Vous tapez vous-même le mot de passe SMTP.
   Un nom de domaine à vous (≈ 10 €/an) évite que les e-mails partent en indésirables.
   Puis Authentication → Rate Limits → **« Rate limit for sending emails »** : le monter au
   plafond de votre fournisseur (par ex. 100/heure).
3. ⬜ Authentication → Rate Limits → **connexions anonymes** : 30 → **100 par heure et par IP**.
3 bis. ✅ (2026-12-09) Authentication → Sign In / Providers → **« Allow manual linking »** : activé. Sans lui,
   « Lier un compte Google » (Compte › Connexion) répond « pas encore disponible ».
4. ⬜ Après le lancement : Reports → Database, surveiller le processeur aux heures de pointe
   (le soir). Au-dessus de 70 % : passer à l'instance **Small** (≈ +15 $/mois).
5. ⬜ Organization → Usage : regarder le trafic sortant chaque semaine le premier mois.

### Limites d'IA (commande à taper par vous ; aucune valeur n'est un secret)

6. ⬜ Dans `SmartRecipes-2026-11-05` :

   ```bash
   supabase secrets set AI_DAILY_IMAGE_LIMIT=0 AI_DAILY_LIMIT_GLOBAL=10000 AI_DAILY_LIMIT_PER_USER=20 AI_DAILY_LIMIT_PER_GUEST=5
   ```

   - `AI_DAILY_IMAGE_LIMIT=0` **désactive la génération d'images** : l'illustration est alors
     dessinée en SVG par le modèle texte (≈ 0,003 $). Pour retirer complètement le bouton
     « Illustrer », il faut une modification de l'application.
   - `AI_DAILY_LIMIT_GLOBAL=10000` : l'estimation du §3 donne ≈ 8 500 appels/jour ; 10 000 laisse
     une marge pour les pics. C'est **le vrai plafond de dépense** : au pire ≈ 10 000 × 0,0026 $
     × 30 ≈ **780 $/mois**.
   - Un quota premium séparé n'existe pas encore : à développer avec l'offre premium
     (`release.md` §13).
7. ⬜ À vérifier : les journaux montrent que **gemini-3.1-flash-lite répond à tous les appels**,
   alors que la liste des modèles commence par gemini-2.5-flash
   (`supabase/functions/_shared/gemini.ts`). Si les premiers modèles de la liste échouent, chaque
   appel perd du temps à les essayer. Si l'un d'eux remarche, le coût change (gemini-2.5-flash
   coûte ≈ 1,6 fois plus en sortie). Regarder le champ `diagnostics` d'un appel, puis fixer
   `GEMINI_MODEL` et `GEMINI_MODEL_LIGHT`.

### Google Cloud (clé Gemini)

8. ⬜ Budget mensuel avec alertes à **200 €, 400 € et 600 €** (Facturation → Budgets et
   alertes). Une alerte ne bloque rien.
9. ⬜ Quota « Requests per day » de la Generative Language API ≈ **12 000** : au-dessus du
   plafond Supabase, pour que ce soit le plafond de l'application qui joue en premier (message
   clair), et le quota Google en dernier recours.

### Mammouth AI (tâches texte, depuis le 2026-11-09)

- ✅ `MAMMOUTH_API_KEY` posé dans les secrets Supabase (2026-11-09).
- Modèle par défaut : **Gemini 2.5 Flash-Lite** via Mammouth (`MAMMOUTH_MODEL` pour en changer).
  Essai du 2026-11-09 (13 recettes, deux passes, chemin réel) : 26/26 réponses, 98 % de justesse,
  **~0,0005 $ par import au lieu de ~0,0015 $** (Gemini 3.1 Flash-Lite en direct), 1,9 s en médiane,
  3,8 s au pire. Écartés : GPT-6 Luna (JSON parfois cassé, jusqu'à 23 s sur une longue recette),
  GPT-4.1 nano (invente des étapes), Mistral Small 3.2 (8 réponses sur 26 au-delà de 10 s).
  Les photos (import photo, Mon frigo) restent chez Gemini en direct.
- Petites tâches (étiquettes, nutrition, assistant, mots-clés, courses) : **GPT-6 Luna**
  (`MAMMOUTH_MODEL_LIGHT`), réflexion coupée : plus juste que Flash-Lite sur ces jugements
  (Flash-Lite avait marqué une quiche aux lardons « sans porc ») et rapide sur les réponses courtes.
- Garde-fou des régimes (`_shared/diet.ts`) : un régime contredit par un ingrédient est retiré,
  quel que soit le modèle.
- Gemini 2.5 Flash-Lite est une ancienne génération : s'il disparaît chez Mammouth, l'erreur fait
  passer sur Gemini en direct (plus cher) ; refaire alors l'essai (`supabase/selftest/bench2.js`).
- Test automatique de toutes les fonctions d'IA : fonction `ai-selftest` (protégée par le jeton de
  `supabase/.selftest-token`, base simulée, aucune écriture) ; `node supabase/selftest/selftest.js all`,
  ~0,07 $ par passe complète.
- Si Mammouth est en panne, à court de crédit (402) ou répond mal : Gemini prend le relais
  automatiquement. Pour revenir à Gemini d'abord : `supabase secrets set AI_TEXT_PROVIDER=gemini`.
- ⬜ Activer la **recharge automatique** du crédit Mammouth (ou une alerte de solde) : crédit
  épuisé = tout repasse par Gemini, 4 fois plus cher.
- Pas d'engagement de disponibilité (SLA) chez Mammouth : garder la clé Gemini active.
- Après un refus, une panne ou un délai dépassé, le modèle Mammouth est sauté **30 s** (mémoire de
  la fonction) : les appels suivants vont tout de suite chez Gemini (essai du 2026-11-09 : 40 imports
  simultanés, 40 réussis en moins de 5 s, 4 passés chez Gemini).

### Cloudflare Workers AI (dernier secours des tâches texte, depuis le 2026-11-09)

- ✅ `CLOUDFLARE_ACCOUNT_ID` et `CLOUDFLARE_AI_TOKEN` posés dans les secrets Supabase (2026-11-09).
- Utilisé seulement si Mammouth **et** Gemini échouent. Jamais pour les photos.
- Offre gratuite : 10 000 « Neurons » par jour (≈ 75 imports), remis à zéro à 00:00 UTC ; au-delà
  l'appel échoue, **jamais facturé** sans abonnement payant. Pas d'entraînement, rien de gardé.
- Modèle : **Mistral Small 3.1** (`WORKERS_AI_MODEL` pour en changer). Essai du 2026-11-09 sur 13
  recettes : 98 % de justesse, 16 s en médiane, 34 s au pire, d'où un délai de 38 s (l'application
  attend 60 s). Qwen3 30B : 97 % mais oublie des ingrédients ; Llama 3.3 70B trop lent ; Gemma 3 12B
  refusé (403). Lent : c'est une roue de secours, pas un fournisseur normal.
- Nommé dans la politique de confidentialité (sections 5, 6 et 7).

### Avant de diffuser l'application

10. ⬜ Les testeurs doivent avoir une version **postérieure au 2026-11-09** : les anciennes
    créaient un invité à chaque démarrage (faux utilisateurs actifs, recettes effacées du
    téléphone).
11. ⬜ Supprimer les ≈ 150 invités vides créés par ce bogue (requête préparée sur demande,
    lancée seulement avec votre accord).

## 3. Coût mensuel estimé (mis à jour le 2026-11-09, après le passage à Mammouth)

### Coût d'un appel (mesuré par le test automatique `ai-selftest`)

| Action | Modèle | Coût |
|---|---|---|
| Import d'un texte (collé, ou lu sur une photo par l'OCR du téléphone) | Gemini 2.5 Flash-Lite via Mammouth | ≈ 0,0006 $ (0,0009 $ pour 30 ingrédients) |
| Import de photos lues par l'IA (manuscrit, flou, captures) | Gemini 3.1 Flash-Lite en direct | ≈ 0,004–0,007 $ |
| Import moyen (80 % texte, 20 % photos) | — | ≈ 0,0013 $ |
| Import par lien (JSON-LD + étiquettes) | Luna via Mammouth | ≈ 0,0001 $ |
| Mon frigo (photo du frigo) | Gemini 3.1 Flash-Lite en direct | ≈ 0,0016 $ (mesuré sur de vraies photos) |
| Recette inventée | Flash-Lite via Mammouth | ≈ 0,0005 $ |
| Question, nutrition, mots-clés, étiquettes | Luna via Mammouth | ≈ 0,0001 $ |
| Rangement de la liste, relecture d'une publication | Luna / Flash-Lite | ≈ 0,0002 $ |
| Illustration (image générée) | Gemini 2.5 Flash Image | 0,039 $ |

Avant le 2026-11-09, un import coûtait ≈ 0,0026 $ et une petite tâche ≈ 0,001 $.

### Usage supposé par mois (génération d'images coupée, Mon frigo gardé)

- **Gratuit** : 5 imports, dont la moitié découpés sur le téléphone sans IA (analyse locale),
  5 recherches de photo, 2 Mon frigo, 2 questions, 1 nutrition, 1 liste →
  **≈ 0,007 $ par utilisateur** (0,022 $ avant).
- **Premium** : 20 imports, 20 recherches de photo, 15 Mon frigo, 25 questions, 8 recettes
  inventées, 10 nutritions, 5 enrichissements, 5 listes, 2 publications →
  **≈ 0,06 $ par utilisateur** (0,15 $ avant).
- Mon frigo (≈ 40–45 %) et les photos lues par Gemini en direct (≈ 27 %) font maintenant
  ≈ 70 % du coût de l'IA.

### Total (10 000 utilisateurs : 9 000 gratuits, 1 000 premium)

| Poste | Par mois |
|---|---|
| IA, 9 000 gratuits | ≈ 64 $ (200 $ avant) |
| IA, 1 000 premium | ≈ 60 $ (150 $ avant) |
| Supabase Pro (instance Micro incluse) | 25 $ (40 $ avec l'instance Small) |
| E-mails (offre gratuite d'un fournisseur, probablement suffisante) | 0–20 $ |
| **Total** | **≈ 150–185 $ (≈ 140–170 €)** au lieu de 375–410 $ |

- **La génération d'images reste à couper en production** (`AI_DAILY_IMAGE_LIMIT=0`, §2) : à
  2 images par mois et par compte gratuit, elle ajouterait ≈ 700 $/mois, 5 fois tout le reste.
- Si l'offre API de Mammouth a un abonnement mensuel, l'ajouter au total.
- Le test automatique coûte ≈ 0,07 $ par passe complète : négligeable.
- Supabase reste dans les quotas du plan Pro : ≈ 50 Go de trafic, ≈ 3 Go de photos, 1–2 Go de
  base, ≈ 300 000 appels de fonctions par mois.
- Pas compris : la commission de Google Play sur le premium (15 %) et la TVA, que Google collecte.
- Tarifs relevés le 2026-11-09 : [supabase.com/pricing](https://supabase.com/pricing),
  [limites d'authentification](https://supabase.com/docs/guides/auth/rate-limits), prix Gemini de
  `supabase/functions/_shared/model-guard.ts`. Coût réel par utilisateur : vue
  `ai_cost_per_user_month` (éditeur SQL).

## 4. Recettes et bénéfice estimés (1 000 abonnés premium au mois)

Hypothèses :
- Le prix affiché est TTC. Google reverse la TVA française (20 %), puis garde **15 %** du
  prix hors taxe (10 % de commission + 5 % pour Google Play Billing).
- Micro-entreprise, prestations de services BIC : **21,2 %** de cotisations sur le chiffre
  d'affaires. En BNC, c'est ≈ 25,6–26,1 % selon les sources : à confirmer auprès de l'URSSAF.
- Coûts ≈ **155 €/mois** (§3 ; 350 € avant le passage à Mammouth). En micro-entreprise, ils **ne se déduisent pas** : les
  cotisations portent sur le chiffre d'affaires.

| Prix TTC | Chiffre d'affaires reçu de Google | Cotisations | Coûts | **Bénéfice avant impôt** | Par an |
|---|---|---|---|---|---|
| 1,99 €/mois | 1 410 € | 299 € | 155 € | **≈ 955 €** | ≈ 11 500 € |
| 2,99 €/mois | 2 118 € | 449 € | 155 € | **≈ 1 515 €** | ≈ 18 200 € |
| 4,99 €/mois | 3 535 € | 749 € | 155 € | **≈ 2 630 €** | ≈ 31 600 € |

- **Impôt sur le revenu** : avec le versement libératoire (1,7 % du chiffre d'affaires en BIC
  services), il faut retirer 24 €, 36 € ou 60 € par mois. Sinon, l'impôt dépend de votre
  foyer. Formation professionnelle : ≈ +0,1–0,3 % du chiffre d'affaires.
- **1 000 abonnés sur 10 000, c'est 10 %, ce qui est optimiste.** Une application freemium
  convertit plutôt 2 à 5 % de ses utilisateurs.
  - Scénario prudent, 300 abonnés à 2,99 € : chiffre d'affaires ≈ 635 €, cotisations ≈ 135 €,
    coûts ≈ 120 €, soit **≈ 380 €/mois de bénéfice** (250 € avant).
  - Équilibre à 2,99 € : **≈ 60 abonnés** (0,6 % de 10 000 utilisateurs ; 150 avant).
- **Plafonds** : chiffre d'affaires de la micro-entreprise ≈ 83 600 €/an (services, 2026, à
  vérifier) ; tous les cas ci-dessus restent en dessous. À 4,99 € (≈ 42 400 €/an), le seuil de
  franchise de TVA des services (≈ 37 500 €) serait dépassé : il y aurait des formalités de TVA
  en plus. Les ventes vont à Google, une entreprise de l'UE, donc probablement en
  autoliquidation : à faire confirmer par un comptable.
- **Pas compris** :
  - les frais uniques : compte Play 25 $, nom de domaine ≈ 10 €/an, relecture juridique
    (`release.md` §13) ;
  - l'ACRE possible la première année ;
  - votre temps.

## 5. Baisser le coût des utilisateurs gratuits

> Chiffres d'avant le passage à Mammouth (2026-11-09) : les gratuits coûtent maintenant ≈ 64 $/mois
> (§3). Les leviers 1, 4 et 5 ne rapportent plus que quelques dollars ; le plus gros poste restant
> est Mon frigo et les photos lues par Gemini en direct.

Les ≈ 200 $/mois des 9 000 gratuits (≈ 0,022 $ chacun) se répartissaient ainsi :

| Poste | Par mois | Part |
|---|---|---|
| Imports par l'IA | 117 $ | 59 % |
| Mon frigo (photo) | 29 $ | 15 % |
| Mots-clés de photo libre | 18 $ | 9 % |
| Questions à l'assistant | 18 $ | 9 % |
| Nutrition | 9 $ | 5 % |
| Rangement de la liste | 7 $ | 4 % |

**Génération d'images** : elle est **déjà exclue** de cette estimation, mais elle est
**active en production** (3 par jour et par compte, 0,039 $ l'image). À 2 images par mois et par
compte gratuit, elle ajouterait ≈ **700 $/mois**, soit 3,5 fois tout le reste. La couper
(`AI_DAILY_IMAGE_LIMIT=0`, §2 point 6) reste donc le levier le plus important.

Leviers suivants, du plus rentable au moins rentable :

| # | Levier | Économie/mois | Travail |
|---|---|---|---|
| 1 | Mots-clés de photo demandés **dans l'appel d'import lui-même** (quelques mots de plus dans la même réponse) au lieu d'un second appel ; import JSON-LD : Wikipédia et dictionnaire seuls. Bonus : un import ne consomme plus 2 unités du quota du jour. | ≈ 18 $ | petit |
| 2 | **Cache partagé des imports par lien** : un même lien public (recette virale Instagram, TikTok…) n'est analysé qu'une fois pour tout le monde. Jamais pour un texte collé ni une photo (données privées). | ≈ 25–45 $ | moyen |
| 3 | **Réflexion « minimale »** pour les imports : les jetons de réflexion sont facturés comme la sortie. À mesurer d'abord (journaliser ces jetons à part). | ≈ 0–25 $ | petit |
| 4 | **Nutrition calculée une fois par recette** et gardée avec elle (copiée avec les recettes de la communauté). | ≈ 7 $ | petit |
| 5 | **Rangement de la liste par rayon avec un dictionnaire local**, l'IA seulement pour les articles inconnus. | ≈ 7 $ | petit |
| 6 | ✅ **Fait le 2026-11-09.** **Analyse locale d'abord pour les gratuits** (texte collé ou lu par l'OCR) : `LocalRecipeTextParser`, amélioré (légendes avec émojis, pages OCR, quantités en fin de ligne…), découpe la recette sans IA quand le résultat est complet, sinon l'IA comme avant. La recette garde un bouton « Améliorer avec l'IA ». Les liens passent toujours par l'IA. « Premium » = mode IA avancée (`AiMode`) : il est activé par défaut pour les comptes, donc aujourd'hui l'économie porte surtout sur les invités. Avec l'offre payante, le mode IA avancée devra dépendre de l'abonnement (`release.md` §13). | ≈ 30–50 $ | fait |

Avec les leviers 1 à 5 : ≈ **105 $/mois** au lieu de 200 $ (≈ 0,012 $ par utilisateur gratuit).

**Mon frigo** (gardé) :
- saisie à la main illimitée et gratuite ;
- **reconnaissance par photo limitée pour les gratuits** (par ex. 4 photos par mois),
  illimitée en premium : le coût moyen reste ≈ 29 $, mais les gros utilisateurs ne peuvent pas
  le faire grimper ;
- photo réservée au premium : − 29 $ de plus.

**Quotas gratuits** (réglage, pas de développement) :
- 20 appels par jour, c'est beaucoup : 5 par jour pour un compte et 3 pour un invité ne changent
  presque rien à la moyenne ;
- le pire cas par utilisateur gratuit passe de ≈ 1,56 $ à ≈ 0,39 $ par mois ;
- le plafond global peut descendre d'autant.

**Effet sur le bénéfice** (§4, 2,99 €, leviers 1 à 5) :
- 1 000 abonnés : ≈ 1 320 € → ≈ **1 400 €/mois** ;
- scénario prudent (300 abonnés) : ≈ 250 € → ≈ **330 €/mois** ;
- équilibre : ≈ 150 → ≈ **85 abonnés**.

Écartés :
- **DeepSeek**, moins cher, mais les données partent en Chine (§14 de `release.md`) ;
- **gemini-2.5-flash-lite**, 3 fois moins cher en sortie, mais il ne répond plus en production :
  il semble retiré (§2 point 7) ;
- **l'API « batch »** de Gemini (− 50 %), dont les réponses arrivent en différé : inadaptée à un
  import que l'utilisateur attend ;
- **Gemma par l'API Gemini** (Gemma 3, puis Gemma 4) : gratuit, mais seulement dans l'offre
  gratuite. Les quotas par projet sont bas et non garantis (pour Gemma 3, chiffre non officiel :
  30 requêtes/minute, 14 400/jour, contre ≈ 8 500/jour estimées ici avec des pics le soir). Dans
  l'offre gratuite, Google peut se servir des contenus envoyés pour améliorer ses produits, ce qui
  contredit la politique de confidentialité (`release.md` §5) : à vérifier dans les conditions du
  moment. La qualité d'extraction est aussi inférieure à celle de flash-lite ;
- **Gemma sur le téléphone** (LiteRT-LM / MediaPipe, Gemma 3 1B ou 3n) : gratuit et privé, mais
  il faut télécharger un modèle de 0,5 à 3 Go, il ne tourne bien que sur des téléphones récents
  haut de gamme, il est lent, et sa sortie structurée n'est pas garantie. À revoir plus tard,
  comme option sur les téléphones compatibles.
