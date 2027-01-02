# Sites web de Faitout : site public, espace connecté et administration

Demandé le 2026-12-08. Décisions du propriétaire (2026-12-08) :

- **Site utilisateur** : vitrine **et** espace connecté (recettes, collections, liste de courses, planning,
  famille et groupes, compte, depuis un ordinateur).
- **Adresses** : gratuites, Cloudflare Pages (`*.pages.dev`), pas de domaine acheté pour l'instant.
- **Administration** : le propriétaire gère utilisateurs, recettes et toute l'application ; site **séparé**,
  d'apparence très différente, accessible à lui seul.
- **Vie privée** : l'administrateur ne voit **jamais le contenu** des recettes privées (ni titre, ni
  ingrédients, ni étapes, ni photo) : seulement des chiffres. Il voit ce qui est public (Communauté,
  recettes partagées par lien).
- **Verrou de l'administration** : double verrou (Cloudflare Access, puis connexion Faitout avec code à
  6 chiffres d'une application d'authentification).
- **Droits d'auteur** (2026-12-08) : une recette partagée par lien est affichée en entier, avec la source
  citée et un lien vers elle ; jamais la photo du site d'origine (`ImageSource.WEB`) ; lien impossible à
  deviner, non indexé, retirable ; bouton « Signaler » sur la page.

## 1. Architecture

```
web/
  package.json          dépendances figées (versions exactes) ; scripts build:site, build:admin
  shared/               client Supabase, types de la base, formats (quantités, durées), bornes
  site/                 site public + espace connecté (Vite + React + TypeScript)
  admin/                administration (Vite + React + TypeScript), thème et mise en page distincts
```

- Deux sites **statiques** (aucun serveur à nous) qui parlent directement à Supabase avec la clé
  publique `anon`. Toute la sécurité est dans la base (RLS, fonctions `security definer`) et dans les
  Edge Functions : le navigateur n'a jamais la clé `service_role`.
- Deux projets Cloudflare Pages reliés au même dépôt GitHub (racine `web/`) ; chacun compile son site à
  chaque push sur la branche choisie. Variables d'environnement saisies par le propriétaire dans
  Cloudflare : `VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY` (publiques par nature, mais jamais écrites
  par Claude). En local : `web/.env.local` (ignoré par git), rempli par le propriétaire.
- Outils : Deno (déjà installé) pour installer et compiler en local (`deno install`, `deno task`) ;
  Cloudflare utilise npm avec le même `package.json`.
- Les pages légales de `docs/site/` sont reprises par le site public (mêmes textes, même date) ; la copie
  embarquée dans l'application reste la référence de `docs/release.md` §4.

## 2. Site public (sans connexion)

| Page | Contenu |
|---|---|
| `/` | Présentation de Faitout, captures, lien Play Store (quand il existera). |
| `/r/<jeton>` | Recette partagée par lien (§4). |
| `/join/<code>` | Invitation famille ou groupe : ouvre l'application (App Links) ; sinon « Installer Faitout » et le code à saisir. Remplace l'option N8. |
| `/fr/…`, `/en/…` | Confidentialité, conditions, mentions légales, règles de la Communauté, suppression de compte. |
| `/.well-known/assetlinks.json` | Lien site ↔ application (empreinte SHA-256 de la clé de signature, donnée par le propriétaire). |

Toutes les pages ont `noindex` sauf l'accueil et les pages légales.

## 3. Espace connecté (`/app`)

Connexion avec le même compte que l'application (e-mail et mot de passe ; Google quand P7 sera fait),
mot de passe oublié (lien `https://…/app/reset`). Les invités (comptes anonymes) n'ont pas accès au web.

- **Mes recettes** : liste, recherche, filtre par étiquette ; fiche (portions ajustables) ; créer,
  modifier, supprimer ; importer depuis une adresse web (Edge Function `parse-recipe`, mêmes quotas).
- **Collections** : liste, contenu, créer, renommer, ajouter ou retirer des recettes.
- **Liste de courses** : cocher, ajouter, retirer, vider ; liste de la famille si l'utilisateur en a une.
- **Planning** : semaine, ajouter ou retirer une recette.
- **Famille et groupes** : membres, code et lien d'invitation, quitter.
- **Compte** : préférences (unités, langue, portions), export, suppression du compte (`delete-account`).

Écriture : mêmes tables que l'application, mêmes règles. Chaque écriture met `updated_at = now()` (le
déclencheur LWW ignore une écriture plus ancienne) ; suppression = `deleted_at` (jamais de `delete`) ;
identifiants UUID créés par le navigateur ; bornes de `RecipeBounds` reprises dans `web/shared` ;
`normalized_name` calculé comme `IngredientNameNormalizer` (port TypeScript testé contre les mêmes cas).
Photos : bucket privé `recipe-images`, URL signées de courte durée.

### 3 bis. Équivalence avec l'application (décision du propriétaire, 2026-12-09)

« Le site doit être un parfait équivalent de l'app » : rien n'est retiré sur le site. Chaque écran et
chaque action de l'application y a son équivalent, avec les mêmes règles (calculs portés dans
`web/shared` et testés avec les cas Kotlin) et les mêmes fonctions serveur (CORS ouvert à l'origine du
site). Inventaire tiré des écrans de l'application, lot par lot (tâches W6 à W17) :

- **Bibliothèque** (W6) : tri (récentes, A → Z, les plus cuisinées, les plus rapides), recherche dans le
  titre, les ingrédients et les étiquettes, plusieurs étiquettes à la fois, « Pour mon foyer » (régimes),
  grille ou liste, toutes les recettes affichées (chargement au défilement), « Ce soir ? », sélection
  multiple (supprimer, exporter, publier), étiqueter les recettes sans étiquette, collection depuis un filtre.
- **Fiche** (W7) : favori, note sur 5, mes notes, nombre de fois cuisinée, ingrédients à cocher puis
  « Ajouter aux courses », coût estimé (« Je paie plutôt… »), régimes, photo (envoyer, retirer, photo libre
  de droits, illustration par l'IA), IA avancée (nutrition, étiquettes, « Améliorer avec l'IA »), partager
  en texte, exporter, état de publication et variantes de la communauté.
- **Mode cuisine** (W8) : étapes en grand, minuteurs (plusieurs, pause, +1 min, alarme, notification du
  navigateur), reprise à l'étape, assistant IA, mains libres (reconnaissance vocale du navigateur),
  « Terminer » (compteur de cuisson).
- **Éditeur** (W9) : même saisie que l'application (lignes collées, sections terminées par « : »,
  étiquettes, déplacer, abandonner).
- **Import** (W10) : texte, lien, images (plusieurs, une recette par photo), vidéo (images extraites),
  fichier (.smartrecipes, Paprika, CSV), vérification avant enregistrement, analyse simplifiée sans IA,
  recettes « en cuisson ».
- **Courses** (W11) : ajouter des recettes (fusion des quantités), modifier un article (« 500 g de
  farine »), ordre des rayons, ranger avec l'IA, coût estimé, partager la liste, Mon frigo dans les courses.
- **Planning** (W12) : portions par repas, proposer la semaine (et annuler), liste de courses de la
  semaine, nutrition de la semaine, batch cooking.
- **Collections** (W13) : remplir avec une étiquette, livre de recettes (PDF), collections intelligentes.
- **Mon frigo** (W14) : saisie, photo du frigo (IA), recettes classées, ajouter les manquants aux
  courses, inventer une recette.
- **Communauté** (W15) : découvrir, recherche et filtres, fiche publique, ajouter, noter, signaler,
  masquer un auteur, variantes, vérifier, publier (pseudo, règles), administration.
- **Famille et groupes** (W16) : créer, rejoindre avec un code (et depuis `/join/<code>` une fois
  connecté), renommer, retirer un membre, quitter (garder une copie ou repartir à vide), recettes d'un
  groupe (partager, retirer, lire, copier).
- **Compte** (W17) : pseudo public, IA avancée, langue, appareils connectés (liste, déconnecter), lier
  Google, ajouter ou changer le mot de passe, régimes du foyer, ajustement des prix, pages légales.

Sans objet dans un navigateur : la montre et le widget (la liste des appareils reste), le partage Android
vers l'application (remplacé par le collage d'un lien ou d'un texte). Invités : pas d'accès au web (§3).

## 4. Partage d'une recette par lien

- Table `recipe_share_links (token, recipe_id, owner_id, created_at, revoked_at, view_count)` ; jeton
  aléatoire de 22 caractères (128 bits). Créé seulement quand le propriétaire de la recette touche
  « Partager le lien » ; retirable dans l'application et sur le web.
- Fonction `get_shared_recipe(token)` accessible à `anon` : renvoie titre, portions, temps, ingrédients,
  étapes, source (nom + lien), photo **seulement** si `image_credit.source` ∈ {OWN, FREE, AI} (crédit
  affiché pour FREE). Rien d'autre (ni propriétaire, ni étiquettes privées).
- Page `/r/<jeton>` : la recette, « Ouvrir dans Faitout » (App Links), « Ajouter à mes recettes » (copie
  dans le compte du visiteur connecté, origine `IMPORTED`, source = la source d'origine), « Signaler ».
- Aperçu dans les messageries (titre, photo) : nécessite des balises lues par un robot ; une Pages
  Function Cloudflare de quelques lignes les ajoute pour `/r/*` (lot W2).

## 5. Administration

### 5.1 Verrous (dans l'ordre)
1. **Adresse séparée** (`faitout-admin-<suffixe>.pages.dev`), jamais liée depuis le site public, `noindex`.
2. **Cloudflare Access** (Zero Trust, gratuit jusqu'à 50 personnes) : sans code reçu sur l'adresse du
   propriétaire, la page ne se charge pas. À protéger aussi : les déploiements d'aperçu.
3. **Connexion Faitout + TOTP** (MFA Supabase) : la session doit être de niveau `aal2`.
4. **Côté serveur, à chaque action** : `public.admin_require()` vérifie `profiles.role = 'admin'` **et**
   `auth.jwt() ->> 'aal' = 'aal2'`. Toutes les fonctions d'administration web l'appellent ; l'Edge
   Function `admin` (opérations sur `auth.users`) aussi, avant d'utiliser la clé `service_role`.
5. **Journal** : `admin_audit_log` (qui, quoi, cible, détails, date), écrit par les fonctions, lisible par
   l'administrateur seulement, jamais modifiable.

Les écrans d'administration de l'application Android gardent leur contrôle actuel (rôle seulement).

### 5.2 Écrans
- **Tableau de bord** : comptes (total, nouveaux sur 7 et 30 jours, actifs, invités), recettes (par
  origine), imports IA et coût par jour et par fournisseur, Communauté (publiées, en attente,
  signalements ouverts), familles et groupes (nombre, taille moyenne), liens de partage actifs.
- **Utilisateurs** : liste et recherche (e-mail, pseudo), date d'inscription, dernière connexion, invité ou
  non, nombre de recettes, usage IA sur 30 jours, suspendu, rôle. Fiche : mêmes chiffres + actions :
  suspendre ou rétablir, remettre à zéro le quota IA du jour, envoyer un e-mail de réinitialisation du
  mot de passe, supprimer le compte (confirmation en tapant l'e-mail). Jamais de titre de recette.
- **Communauté** : signalements, variantes, masquer ou rétablir, suspendre l'auteur, réglages
  (`community_config`).
- **Partages par lien** : liste des liens actifs (recettes publiques par nature), signalements, retirer.
- **IA** : usage et coût, signalements de réponses IA (`ai_reports`).
- **Journal** : toutes les actions d'administration.

## 6. Lots

- **W1** Fondations `web/`, site public (accueil, pages légales, `/join`), guide de mise en ligne
  Cloudflare (`docs/site-web.md`).
- **W2** Partage par lien : migration + pgTAP, Edge/Pages Function d'aperçu, page `/r/`, bouton dans
  l'application, App Links (`/r/`, `/join/`).
- **W3** Administration : migration (`admin_require`, journal, fonctions de statistiques et d'actions) +
  pgTAP, Edge Function `admin`, site `admin/`.
- **W4** Espace connecté, lecture : connexion, recettes, fiche, collections, liste, planning, famille.
- **W5** Espace connecté, écriture : recettes (créer, modifier, importer), collections, liste, planning,
  compte.

Chaque migration et chaque déploiement en production : accord du propriétaire, `--dry-run` d'abord.
