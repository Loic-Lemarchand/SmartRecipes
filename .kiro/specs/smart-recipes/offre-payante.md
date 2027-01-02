# Offre payante « Faitout Premium » (commencée le 2026-12-14)

> Décision du propriétaire (2026-12-14) : **un abonnement Google Play, formules mensuelle et annuelle**.
> Les prix, l'essai gratuit éventuel et les promotions se règlent dans Play Console, pas dans le code.
> Tout est **coupé par défaut** (`FeatureFlags.PREMIUM_BILLING = false`) : la première sortie peut être gratuite.

## 1. Ce que l'abonnement apporte

Le mode **IA avancée** existant (`AiMode`, actions `illustrate`, `ask`, `enrich`, `nutrition`, `pantry`,
`generate`, `revise` de `recipe-ai`) : illustrations, assistant en cuisine, atelier de la recette (avis et
modifications en discutant, RV1), nutrition, photo du frigo, recette inventée,
étiquettes proposées. Tout le reste reste gratuit (recettes, imports et leur quota, courses, planning, montre,
familles). Un administrateur y a droit sans abonnement.

## 2. Application (Android)

- `premium/PremiumPlans.kt` (pur, testé) : produit `faitout_premium`, formules de base `mensuel` et `annuel` ;
  choix de l'offre (essai gratuit d'abord, sinon offre de base), économie de l'annuel, identifiant de compte
  obfusqué (SHA-256 de l'id Supabase), lien « Gérer mon abonnement ».
- `premium/PlayBilling.kt` : Play Billing Library 9.2.1 (Play exige 8 ou plus), reconnexion automatique,
  feuille d'achat avec `setObfuscatedAccountId`, revérification de tous les abonnements connus de Google Play
  à chaque connexion et retour au premier plan. **Aucun droit n'est décidé sur le téléphone.**
- `premium/PremiumRepository.kt` : `verify-purchase` (après un achat) et `my_premium` (état).
- `premium/PremiumScreen.kt` : avantages, deux formules avec prix de Google, information sur le
  renouvellement automatique et la résiliation, « Gérer mon abonnement » une fois abonné ; invité → créer un compte.
- `AiMode.entitled` : compte connecté **et**, si l'offre est active, abonné. Compte › IA avancée mène à l'offre.

## 3. Serveur

- Migration `20261214070000_play_billing.sql` : table `play_purchases` (une ligne par jeton d'achat, aucune
  politique RLS : service_role seulement), `has_premium(uid)` (actif, grâce ou résilié jusqu'à l'échéance ;
  administrateur), `my_premium()` pour le client. pgTAP : `supabase/tests/play_billing.test.sql` (11).
- Edge Function `verify-purchase` : relit l'achat par `purchases.subscriptionsv2.get`, refuse un produit non
  vendu, un jeton déjà rattaché à un autre compte ou un identifiant obfusqué différent, accuse réception
  (sinon Google rembourse sous 3 jours), marque « replaced » l'abonnement précédent (`linkedPurchaseToken`).
  Tests : `verify-purchase.test.ts` (12, dont la signature du JWT du compte de service).
- `recipe-ai` : nouvelle valeur `AI_ADVANCED_ACCESS=premium` (abonnés et administrateurs).

## 4. Mise en route (propriétaire, dans cet ordre)

1. Play Console : profil marchand (`release.md` n° 43), puis **Monétiser › Abonnements** : créer
   `faitout_premium` avec les formules de base `mensuel` (P1M) et `annuel` (P1Y), prix, éventuellement une offre
   d'essai gratuit. Ajouter des testeurs de licence (achats de test sans débit).
2. Google Cloud (projet de l'application) : activer « Google Play Android Developer API », créer un compte de
   service, clé JSON ; Play Console › Utilisateurs et autorisations : l'inviter avec « Voir les données
   financières » et « Gérer les commandes et les abonnements ».
3. Supabase (vous tapez vous-même les secrets) : `PLAY_SERVICE_ACCOUNT_JSON` (contenu de la clé), facultatifs
   `PLAY_PACKAGE_NAME`, `PLAY_PRODUCT_IDS`. Migration (`--dry-run` puis `--yes`), déploiement de `verify-purchase`
   et de `recipe-ai` (depuis la branche qui porte l'IA récente, voir mémoire du projet).
4. Essai en test interne avec un testeur de licence : achat, renouvellement accéléré, résiliation.
5. Le jour du lancement : `FeatureFlags.PREMIUM_BILLING = true` dans l'application **et** secret
   `AI_ADVANCED_ACCESS=premium` (sinon l'IA avancée reste ouverte à tout compte côté serveur).
6. Avant de vendre : `release.md` §13 (micro-entreprise, CGV avec renonciation au droit de rétractation,
   médiateur, pages légales mises à jour, relecture).

## 5. Reste à faire (code)

- Notifications en temps réel de Google (RTDN, Pub/Sub) : aujourd'hui une résiliation ou un remboursement
  n'est vu qu'à la prochaine ouverture de l'application par l'abonné ; l'échéance stockée coupe de toute façon
  le droit à la date prévue. Un remboursement avant l'échéance garde le droit jusque-là : à couvrir par RTDN
  (`voidedpurchases`) avant de vendre à grande échelle.
- Site web : afficher l'état de l'abonnement dans l'espace connecté (l'achat reste dans l'application).
- Case de renonciation au droit de rétractation avant l'achat, quand les CGV existeront (`release.md` n° 46).
