# Sites web de Mijote : site public, espace connecté et administration

Demandé le 2026-12-08. Décisions du propriétaire (2026-12-08) :

- **Site utilisateur** : vitrine **et** espace connecté (recettes, collections, liste de courses, planning,
  famille et groupes, compte, depuis un ordinateur).
- **Adresses** : gratuites, Cloudflare Pages (`*.pages.dev`), pas de domaine acheté pour l'instant.
- **Administration** : le propriétaire gère utilisateurs, recettes et toute l'application ; site **séparé**,
  d'apparence très différente, accessible à lui seul.
- **Vie privée** : l'administrateur ne voit **jamais le contenu** des recettes privées (ni titre, ni
  ingrédients, ni étapes, ni photo) : seulement des chiffres. Il voit ce qui est public (Communauté,
  recettes partagées par lien).
- **Verrou de l'administration** : double verrou (Cloudflare Access, puis connexion Mijote avec code à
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
| `/` | Présentation de Mijote, captures, lien Play Store (quand il existera). |
| `/r/<jeton>` | Recette partagée par lien (§4). |
| `/join/<code>` | Invitation famille ou groupe : ouvre l'application (App Links) ; sinon « Installer Mijote » et le code à saisir. Remplace l'option N8. |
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

## 4. Partage d'une recette par lien

- Table `recipe_share_links (token, recipe_id, owner_id, created_at, revoked_at, view_count)` ; jeton
  aléatoire de 22 caractères (128 bits). Créé seulement quand le propriétaire de la recette touche
  « Partager le lien » ; retirable dans l'application et sur le web.
- Fonction `get_shared_recipe(token)` accessible à `anon` : renvoie titre, portions, temps, ingrédients,
  étapes, source (nom + lien), photo **seulement** si `image_credit.source` ∈ {OWN, FREE, AI} (crédit
  affiché pour FREE). Rien d'autre (ni propriétaire, ni étiquettes privées).
- Page `/r/<jeton>` : la recette, « Ouvrir dans Mijote » (App Links), « Ajouter à mes recettes » (copie
  dans le compte du visiteur connecté, origine `IMPORTED`, source = la source d'origine), « Signaler ».
- Aperçu dans les messageries (titre, photo) : nécessite des balises lues par un robot ; une Pages
  Function Cloudflare de quelques lignes les ajoute pour `/r/*` (lot W2).

## 5. Administration

### 5.1 Verrous (dans l'ordre)
1. **Adresse séparée** (`mijote-admin-<suffixe>.pages.dev`), jamais liée depuis le site public, `noindex`.
2. **Cloudflare Access** (Zero Trust, gratuit jusqu'à 50 personnes) : sans code reçu sur l'adresse du
   propriétaire, la page ne se charge pas. À protéger aussi : les déploiements d'aperçu.
3. **Connexion Mijote + TOTP** (MFA Supabase) : la session doit être de niveau `aal2`.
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
