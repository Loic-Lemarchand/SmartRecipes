# Communauté — conception (V2)

> **Statut :** conception validée avec le propriétaire du produit le 2026-11-04, à relire avant
> implémentation. Remplace, pour la V2, la règle V1 « une recette IMPORTED n'est jamais publique »
> (design §2.4, §3.2) : les recettes publiques sont des **copies** dans des tables dédiées ; la
> bibliothèque privée reste strictement privée et ses contraintes V1 ne changent pas.

## 1. Objectifs

- Permettre de **partager** ses recettes, privées par défaut, dans une référence publique.
- **Éviter le chaos** d'une plateforme où l'on peut importer et générer des recettes en masse :
  limites de publication selon la confiance, vérification par l'IA **et** par les utilisateurs,
  regroupement des recettes d'un même plat en **familles de variantes**.
- Ne montrer par défaut que des recettes **vérifiées** ; les non vérifiées restent accessibles par
  une recherche explicite (« Non vérifiées »).

## 2. Concepts

| Concept | Définition |
|---|---|
| **Famille** | Toutes les versions publiques d'un même plat (« Crêpes »). Une carte par famille dans les listes. |
| **Variante** | La version d'un auteur dans une famille (« Crêpes de @marie »). A ses étoiles et son score. |
| **Version** | Contenu figé d'une variante à une publication (v1, v2…). Seule une version vérifiée est montrée ; une nouvelle version en cours de vérification ne cache pas l'ancienne. |
| **Variante officielle** | La variante vérifiée au meilleur score de la famille, montrée en premier. Recalculée régulièrement, avec une marge pour ne pas changer tous les jours. |
| **Confiance utilisateur** | Score de 0 à 1 par utilisateur (départ 0,3) : fixe sa limite de publication et le poids de ses avis. |
| **Score de recette** | Combinaison de l'avis de l'IA, des avis pondérés, des étoiles et des signalements. |

## 3. Règles

### 3.1 Publication
1. Une recette est **privée par défaut**. « Publier » crée une **copie publique** (version figée) ;
   les modifications privées ne la changent pas. « Mettre à jour la version publique » soumet une
   nouvelle version de la même variante, qui repasse par la vérification.
2. **Toutes les origines** peuvent être publiées (créée, importée, inventée par l'IA). La **source**
   d'une recette importée est affichée obligatoirement (« D'après marmiton.org », « Livre : … ») ;
   une recette inventée par l'IA porte la mention « Inventée par l'IA ».
3. Contrôles avant soumission : titre, au moins 3 ingrédients et 2 étapes.
4. Le premier envoi demande un **pseudo public** et l'acceptation des règles de la communauté.
5. La photo est copiée dans un stockage public (`community-images`), jamais le bucket privé.
6. **Limite de publication** (fenêtres glissantes ; l'administrateur n'a pas de limite) :

   | Confiance | Limite |
   |---|---|
   | < 0,4 (nouveaux) | 5 par 7 jours |
   | ≥ 0,4 | 2 par jour |
   | ≥ 0,6 | 5 par jour |
   | ≥ 0,75 | 10 par jour |
   | ≥ 0,9 | 30 par jour |

   Les paliers sont lus dans une table de configuration serveur (modifiables sans mise à jour de
   l'application). Une nouvelle version compte comme une publication.

### 3.2 Vérification
1. **Revue par l'IA** à chaque version (Gemini) : quantités plausibles, étapes complètes et dans
   l'ordre, sécurité alimentaire (cuisson des viandes, œufs…), « pas une recette » / spam, contenu
   inapproprié ; score 0–1 et raisons. Score < 0,6 → **refusée par l'IA**, raisons montrées à
   l'auteur, qui peut corriger et renvoyer. Sinon → **non vérifiée**, en attente d'avis.
   La même revue rattache la recette à une **famille** existante (titre et ingrédients proches,
   confirmés par l'IA) ou en crée une ; une copie d'une recette publique rejoint sa famille.
   La revue IA ne consomme pas le quota IA personnel de l'auteur.
2. **Avis de la communauté** (section « À vérifier ») : « Cohérente ? » Oui / Non + raison si Non
   (quantités, étape manquante, doublon, pas une recette, inapproprié). L'auteur n'est pas montré.
   Peuvent donner un avis : comptes d'au moins **7 jours** avec au moins **3 recettes** à eux ;
   jamais sur leurs propres recettes ; un avis par version.
3. **Vérifiée** : revue IA passée **et** au moins **3 approbations**, avec un poids d'approbation au
   moins double du poids de refus (poids = confiance du relecteur au moment de l'avis).
   **Refusée** : au moins 3 refus et un poids de refus au moins double de l'approbation.
4. Statuts d'une version : `AI_REVIEW` → `AI_REJECTED` | `UNVERIFIED` → `VERIFIED` | `REJECTED` ;
   `HIDDEN` (signalements, administrateur) ; `SUPERSEDED` : version encore en attente remplacée par
   une version plus récente de la même variante (plus proposée aux relecteurs).

### 3.3 Visibilité
- Recherche et découverte : **uniquement les vérifiées**, une carte par famille (variante officielle,
  « 12 variantes »).
- Filtre explicite **« Non vérifiées »** : montre aussi les versions `UNVERIFIED`, badge « Non vérifiée ».
- `AI_REJECTED`, `REJECTED`, `HIDDEN` : visibles par l'auteur (et l'administrateur) seulement.

### 3.4 Étoiles, ajout, signalement
- **Étoiles** 1 à 5, une note par personne et par variante, possible après « Ajouter à mes
  recettes » ou après l'avoir cuisinée. Classement par moyenne bayésienne
  `(C·m + Σétoiles) / (C + n)` (C = 5, m = moyenne générale).
- **Ajouter à mes recettes** : copie privée (`origin = FORKED`, `forked_from` = la variante),
  mention « d'après @pseudo ». Republier cette copie modifiée crée une variante de la même famille.
- **Signaler** : droits d'auteur, inapproprié, dangereux, spam, autre. Un signalement « droits
  d'auteur » masque la variante (`HIDDEN`) en attendant la décision de l'administrateur ; les autres
  la masquent à partir de 3 signalements de comptes distincts.

### 3.5 Confiance
- **Confiance utilisateur** (0–1, départ 0,3), recalculée périodiquement :
  - auteur : part de ses versions vérifiées, étoiles reçues, pénalité forte pour refus et signalements fondés ;
  - relecteur : accord de ses avis avec l'issue finale (avantages futurs pour les bons relecteurs) ;
  - ancienneté : petit bonus progressif.
  Valeurs lissées (bayésiennes) pour qu'un seul événement ne fasse pas tout basculer.
- **Score de recette** : avis de l'IA, approbations pondérées, moyenne bayésienne des étoiles,
  confiance de l'auteur, signalements. Sert au choix de la variante officielle et aux classements.
- **Popularité** du jour et de la semaine : ajouts, cuisines, notes et vues sur la fenêtre,
  vérifiées seulement.

### 3.6 Compte supprimé
Les variantes publiques restent, auteur affiché « Auteur supprimé » (les étoiles et les copies des
autres ne cassent pas). Le pseudo et le lien vers le compte sont effacés.

## 4. Écrans

Nouvel onglet **Communauté** (onglets : Recettes, Collections, Courses, Communauté, Réglages),
deux sous-onglets :

- **Rechercher** : barre de recherche (titre, ingrédients, étiquettes) ; filtres : catégorie,
  temps, difficulté, régime, étoiles minimum, « Non vérifiées » (désactivé par défaut) ; sans
  recherche, les **30 catégories**, chacune une rangée de recettes.
- **Découvrir** :
  - **Pour vous** : familles correspondant aux étiquettes les plus présentes dans la bibliothèque
    de l'utilisateur, hors celles qu'il a déjà ajoutées ;
  - **Populaires aujourd'hui**, **Cette semaine** ;
  - **Nouvelles recettes vérifiées** ;
  - **À vérifier** : « Aidez à vérifier 3 recettes » (si l'utilisateur peut donner un avis).
- **Fiche publique** : photo, titre, auteur, étoiles, badge vérifiée, source, ingrédients, étapes,
  « Ajouter à mes recettes », « Noter », « Signaler », **« Variantes »** (sous-menu : les autres
  variantes de la famille, étoiles et badges).
- **Sur une recette privée** : « Publier » (statut de la version, raisons d'un refus, publications
  restantes), et **« Variantes »** : les recettes publiques de la même famille (simple liste, sans
  comparaison élément par élément).
- **Administrateur** (visible seulement de lui) : file des signalements, masquer / rétablir,
  choisir la famille d'une recette mal rattachée.

**Les 30 catégories** (issues du vocabulaire d'étiquettes, `_shared/tags.ts`) :
Apéritif, Entrées, Plats, Accompagnements, Desserts, Petit-déjeuner, Goûter, Boissons, Sauces,
Pains et viennoiseries ; Poulet, Bœuf, Porc, Poisson, Fruits de mer, Œufs, Légumes, Pâtes, Riz,
Légumineuses, Fromage, Chocolat ; Végétarien, Végan, Sans gluten ; Rapide ; Française, Italienne,
Asiatique, Indienne.

## 5. Données (Supabase)

Tables dédiées, jamais synchronisées dans la base locale privée (la communauté est en ligne ; les
derniers écrans consultés sont mis en cache) :

| Table | Rôle |
|---|---|
| `profiles` (+ colonnes) | `role` (`user` / `admin`), `trust` (0–1), `pseudo` public |
| `community_families` | plat : titre canonique, étiquettes, variante officielle, nombre de variantes |
| `community_variants` | auteur (nul si supprimé), famille, recette privée source, variante d'origine, version courante (vérifiée) et en attente, étoiles (moyenne, nombre), score, popularité jour / semaine |
| `community_versions` | contenu figé (JSON : titre, ingrédients, étapes, temps, étiquettes, source, origine), photo, statut, score et raisons de l'IA, poids d'approbation et de refus |
| `community_reviews` | avis : version, relecteur, verdict, raisons, poids (unique par version et relecteur) |
| `community_ratings` | étoiles : variante, utilisateur, 1–5 (unique) |
| `community_reports` | signalements : variante, auteur du signalement, raison, statut |
| `community_events` | ajouts, cuisines, vues (agrégés pour la popularité) |
| `community_config` | paliers de publication, seuils de vérification, poids des scores, les 30 catégories |
| `community_saves` | lien entre une copie privée (« Ajouter à mes recettes ») et sa variante d'origine : variantes de la copie, republication dans le même plat |

RLS : lecture des versions `VERIFIED` (et `UNVERIFIED` pour la recherche explicite) par les
utilisateurs connectés ; le reste à l'auteur et à l'administrateur. Aucune écriture directe : tout
passe par des fonctions serveur qui appliquent les règles. Bucket public `community-images`.

## 6. Fonctions serveur

- `community-publish` (Edge Function) : lit la recette privée de l'utilisateur, contrôle la limite
  selon sa confiance, revue IA (qualité + famille), crée la variante ou la nouvelle version, copie
  la photo.
- RPC : `community_search` (texte intégral sans accents, par préfixes, + filtres, une carte par
  famille), `community_browse` (catégories), `community_discover` (sections), `community_variant`
  (fiche publique), `community_family_variants` / `community_recipe_variants` (variantes d'un plat,
  depuis une fiche publique ou une recette privée), `community_save` (copie privée + lien),
  `community_rate`, `community_report`, `community_review_queue`, `community_review`,
  `community_me`, `community_set_pseudo`, `community_my_publication`, `community_my_quota` ;
  administrateur : `community_admin_reports`, `community_admin_set_hidden`,
  `community_admin_move_variant`.
- Tâche planifiée (horaire) : popularité, scores, variante officielle (avec marge), confiance des
  utilisateurs.

## 7. Découpage proposé

| Étape | Contenu | Vérifiable |
|---|---|---|
| C1 | Schéma, RLS, configuration, RPC de base ; tests pgTAP | `supabase test db` |
| C2 | `community-publish` : limites, revue IA, familles, photo ; tests `deno test` | publier depuis l'app (C3) |
| C3 | App : pseudo, « Publier », statut, publications restantes, « Variantes » d'une recette privée | sur téléphone |
| C4 | App : onglet Communauté — Rechercher (recherche, filtres, catégories), fiche publique, ajouter, noter, signaler | sur téléphone |
| C5 | App : Découvrir (pour vous, populaires, nouveautés) et « À vérifier » | sur téléphone |
| C6 | Tâche planifiée : popularité, scores, variante officielle, confiance ; écran administrateur | données réelles |

## 8. Décisions de lancement

- **Démarrage** : les recettes de l'administrateur sont vérifiées dès que la revue IA est passée ;
  un avis de l'administrateur sur une recette de quelqu'un d'autre vaut les 3 approbations (ou les
  3 refus). Les règles normales s'appliquent à tous les autres.
- **Gratuité** : toute la communauté est gratuite (recherche, ajout, notes, publication) ; la revue
  IA tourne côté serveur sans consommer le quota IA personnel de l'auteur.

## 9. Plus tard

- Avantages concrets des bons relecteurs.
