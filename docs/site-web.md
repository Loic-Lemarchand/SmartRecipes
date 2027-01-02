# Mettre en ligne les sites web (site public et console d'administration)

Conception : `.kiro/specs/smart-recipes/site-web.md`. Code : `web/`. Tout est gratuit (Cloudflare Pages,
Cloudflare Access jusqu'à 50 personnes). Les étapes marquées **[toi]** se font dans ton navigateur ; Claude
ne saisit jamais de mot de passe ni de clé.

## 1. En local (facultatif)

```powershell
cd C:\Users\loic4\Desktop\SmartRecipes-2026-11-05\web
copy .env.example .env.local      # puis remplir les trois valeurs (Supabase → Project Settings → API)
deno task dev:site                # http://localhost:5173
deno task dev:admin               # http://localhost:5174
```

Sans `.env.local`, la console s'ouvre avec des **données fictives** (bandeau « données fictives ») : utile
pour regarder les écrans, jamais présent dans un build de production.

## 2. Cloudflare Pages : deux projets [toi]

1. Créer un compte sur <https://dash.cloudflare.com> (gratuit).
2. **Workers & Pages → Create → Pages → Connect to Git**, autoriser GitHub sur le dépôt `SmartRecipes`.
3. Projet **site public** :
   - nom : `smartrecipes` → adresse `https://smartrecipes.pages.dev` (fait le 2026-12-09) ;
   - branche de production : celle où le travail est poussé ;
   - Root directory : `web` ;
   - Build command : `npm install && npm run build:site` ; Build output : `dist/site` ;
   - variables : `VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY` (clé **anon**, jamais service_role),
     `VITE_SITE_URL=https://smartrecipes.pages.dev`, `NODE_VERSION=22`.
4. Projet **console** : même dépôt, nom **difficile à deviner** : `mijote-console-hlj5kp` (fait le 2026-12-09 ;
   aperçus de branches coupés : Settings → Branch control → Preview branch « None ») :
   - Build command : `npm install && npm run build:admin` ; Build output : `dist/admin` ;
   - mêmes variables `VITE_SUPABASE_URL`, `VITE_SUPABASE_ANON_KEY`, `NODE_VERSION=22`.
5. Dans chaque projet, **Settings → Builds → Build watch paths** : `web/*` et `docs/site/*` (sinon chaque
   commit de l'application relance une compilation).

## 3. Cloudflare Access devant la console [toi]

1. **Zero Trust** (menu de gauche) → choisir un nom d'équipe → offre **Free**. Cloudflare peut demander
   un moyen de paiement même pour l'offre gratuite.
2. **Settings → Authentication → Login methods** : « One-time PIN » (code reçu par e-mail).
3. Le formulaire « Self-hosted » ne propose que les domaines du compte, pas `pages.dev` (« no valid
   options »). Passer par le projet : **Workers & Pages → mijote-console-hlj5kp → Settings → Preview access →
   Restrict previews**, qui crée l'application Access ; puis l'ouvrir dans **Zero Trust → Access →
   Applications** et y ajouter le domaine de production :
   - domaine : `mijote-console-hlj5kp.pages.dev` **et** `*.mijote-console-hlj5kp.pages.dev` (les aperçus) ;
   - politique : Action **Allow**, Include → **Emails** → ton adresse seulement ;
   - durée de session : 24 h.
4. Vérifier dans une fenêtre privée : l'adresse de la console doit afficher la page Cloudflare, pas la
   console.

## 4. Supabase

- **[toi]** Authentication → **Multi-Factor** : TOTP activé (c'est le réglage par défaut).
- **[toi]** Authentication → **URL Configuration → Redirect URLs** : ajouter `https://smartrecipes.pages.dev/app/**`.
  La page `/app/reset` (nouveau mot de passe, depuis l'application ou la console) en dépend ; les e-mails
  ne partent vers de vrais utilisateurs qu'avec un SMTP externe (P20 de `tasks.md`).
- **[toi]** Secrets de la fonction `admin` (Edge Functions → Secrets, ou `supabase secrets set`) :
  - `ADMIN_ORIGIN=https://mijote-console-hlj5kp.pages.dev` (sans « / » final) ;
  - `SITE_URL=https://smartrecipes.pages.dev`.
- **Fait le 2026-12-09 avec ton accord** : migration `20261208231400_admin_web.sql` et fonctions `admin`,
  `delete-account` en production. Pour un redéploiement :
  `supabase functions deploy admin --project-ref gddlqvgzoyixfzxctmyq --import-map supabase/functions/deno.json --yes`.

## 5. Première connexion à la console

1. Ouvrir l'adresse de la console → code Cloudflare reçu par e-mail.
2. E-mail et mot de passe de ton compte Faitout (celui qui a `role = 'admin'`).
3. Première fois : scanner le QR code avec une application d'authentification, puis saisir le code à 6
   chiffres. Les fois suivantes : le code seulement.
4. Sans activité pendant 30 minutes, la console te déconnecte.

Si tu perds l'application d'authentification : Supabase → Authentication → Users → ton compte → supprimer
le facteur MFA, puis refaire l'étape 3.

## 6. Ce que vérifie le serveur à chaque action

`public.admin_require()` : rôle `admin` **et** session `aal2` (code à 6 chiffres validé) **et** compte non
suspendu. Les actions sur les comptes passent par la fonction `admin`, qui refuse toute origine autre que
`ADMIN_ORIGIN`, toute action sur un administrateur ou sur soi-même, et journalise tout dans
`admin_audit_log` (non modifiable). Le contenu des recettes privées n'est jamais renvoyé.
