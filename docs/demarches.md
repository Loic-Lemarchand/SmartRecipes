# Faitout — démarches et actions restantes (vue d'ensemble)

> Mis à jour le 2026-12-14, à la demande du propriétaire : séparer clairement ce que **Loïc** fait (et
> ce qu'il peut faire **dès maintenant**) de ce que **Claude** fait. Le détail de chaque étape reste dans
> `docs/release.md` (publication), `.kiro/specs/smart-recipes/offre-payante.md` (abonnement) et
> `.kiro/specs/smart-recipes/tasks.md` bloc 23 (liste de travail, numéros P/N/W/B rappelés entre parenthèses).

## A. Loïc — faisable maintenant (rien ne bloque)

Pour une première sortie **gratuite** :

1. **Compte Google Play Console** (25 $, vérification d'identité, quelques jours) — `release.md` §1.
   Déclarer « non professionnel » tant que l'application est gratuite.
2. **Nom du responsable** pour les pages légales (P18) : me le donner, je l'insère partout.
3. **SMTP externe** dans Supabase (Brevo ou Resend, gratuit ; vous tapez le mot de passe) : sans lui, les
   e-mails d'inscription et de mot de passe oublié ne partent pas (P20).
4. **Essayer les APK** sur le téléphone (P1, et P14 à deux téléphones pour les familles).
5. **Relire et publier le lot-01** des recettes de L'Académie du Goût depuis la console (P12).
6. **Cloudflare Access** devant la console d'administration (P15).
7. Vérifier que « Faitout » n'est pas une marque déposée (INPI, EUIPO) — `release.md` n° 7.

Pour l'offre payante, à lancer dès maintenant car c'est le plus long :

8. **Domiciliation d'entreprise** (P22, nouveau) : souscrire un contrat auprès d'une société de domiciliation
   **agréée par la préfecture** (en ligne, quelques euros à quelques dizaines d'euros par mois). Elle donne une
   adresse professionnelle qui sera publique à la place de votre domicile : registre des entreprises (SIRET),
   mentions légales du site et de l'application, fiche Google Play (statut « professionnel » DSA, adresse et
   téléphone publics). Le contrat de domiciliation est demandé **avant** la déclaration de la micro-entreprise.
9. **Prix** des deux formules Faitout Premium (mensuel, annuel) et essai gratuit ou non : à décider (P6).

## B. Loïc — plus tard (dépend d'une étape précédente)

Sortie gratuite :

- Après le compte Play : créer l'application, test fermé **12 testeurs pendant 14 jours**, puis demande de
  production (`release.md` §9 à §11) ; déclarer le service de premier plan (P8) ; 2ᵉ client OAuth Android avec
  l'empreinte de signature Play (P17).
- Au lancement public : Supabase en plan Pro (~25 $/mois, `release.md` n° 22).

Offre payante, dans cet ordre :

1. Domiciliation (A.8) → **micro-entreprise** (SIRET) — `release.md` n° 42.
2. Play Console : **profil marchand** et compte bancaire (n° 43), statut **professionnel DSA** avec l'adresse
   de domiciliation (n° 44).
3. **Médiateur de la consommation** (n° 47) ; **relecture juriste** des CGV et pages légales (n° 49).
4. Créer l'abonnement `faitout_premium` dans Play Console, le compte de service Google, les secrets Supabase,
   puis essai avec un testeur de licence — `offre-payante.md` §4.
5. Feu vert pour : appliquer la migration, déployer `verify-purchase` et `recipe-ai`, activer l'offre.

Décisions sans urgence : licence ODbL du fichier des prix (P10), recette de test « Gâteau au yaourt de Mamie »
(P9), photos des recettes de la Communauté (P12), idées en attente (P5, P19).

## C. Claude — sans vous

- **Faitout Premium** (B1) : faire compiler et tester sur votre PC (en cours, PR 3) ; notifications Google
  en temps réel (résiliations, remboursements) ; état de l'abonnement sur le site.
- **Pages légales** : corriger l'hébergeur (Cloudflare Pages, pas GitHub), ajouter familles, groupes et espace
  web à la politique ; préparer la place du nom, du SIRET et de l'adresse de domiciliation.
- **Brouillons à faire relire** : CGV avec la case de renonciation au droit de rétractation, mentions légales
  « professionnel », mises à jour « Sécurité des données » pour les achats (`release.md` n° 46 et 48).
- **Fiche Play Store** : textes FR/EN à jour avec les fonctions réelles (`release.md` §12).
- **Site** : « Publier » et pseudo (W15), Mon frigo dans les courses (W11/W14), « Améliorer avec l'IA » (W10).
- **Application** : petits restes (N20 : minuteur si l'application est tuée, « Synchroniser maintenant »…),
  tests d'interface (N6), prix manquants (N5), montre à vérifier (N18).

## D. Claude — avec votre feu vert à chaque fois

- Tout déploiement en production (migrations, Edge Functions) et toute écriture en base de production.
- Fusionner la branche de l'IA locale (`feat/mijote-ia-locale-nano`) dans la branche de travail.
- Pousser, ouvrir une PR, fusionner.
