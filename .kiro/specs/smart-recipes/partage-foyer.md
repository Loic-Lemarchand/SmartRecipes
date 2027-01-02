# Conception : partage du foyer (S28)

État : **codé** (2026-12-08, lots A à D), **pas en production**. La version construite est décrite au
§13 ; elle remplace les §1 à §11 là où ils diffèrent (familles **et** groupes, partage gratuit, lien
d'invitation, départ avec choix). Les §1 à §12 restent comme trace de la proposition du 2026-12-07.

## 1. Objectif et périmètre

Deux à six personnes partagent **une liste de courses** et **un planning de la semaine**. Ce que l'un
ajoute, coche ou prévoit apparaît chez les autres au prochain sync (quelques secondes au premier plan).

Dans la V1 :
- un foyer par compte ; un compte connecté avec e-mail ou Google (pas un invité) ;
- la liste de courses du foyer (une seule) : ajouter, cocher, modifier, retirer des articles, par tous ;
- le planning du foyer : repas prévus par jour, portions, « la liste suit le planning » ;
- voir une recette prévue par un autre membre, et la copier dans sa bibliothèque.

Hors V1 : bibliothèques ou collections partagées, Mon frigo partagé, plusieurs listes partagées,
rôles fins (lecture seule), notifications « Marie a ajouté du lait », temps réel des lignes partagées
(le sync au premier plan et après chaque écriture suffit en V1, voir §6.4).

Tâche utilisateur visée : « Je veux qu'on fasse les courses à deux sans s'envoyer la liste par SMS. »

## 2. Parcours

1. **Créer** : Compte › Mon foyer › « Partager avec mon foyer ». Le foyer est créé, la liste de courses
   actuelle de l'utilisateur devient la liste du foyer, son planning devient le planning du foyer.
2. **Inviter** : « Inviter quelqu'un » → code de 8 caractères (`K7QM-4TZP`, sans 0/O/1/I), valable 7 jours,
   à usage unique, envoyé par la feuille de partage Android avec un texte (« Rejoins mon foyer sur Faitout :
   code K7QM-4TZP »). Lien direct `https://…/foyer/K7QM4TZP` seulement si un domaine App Links existe
   **(à valider)**.
3. **Rejoindre** : Compte › Mon foyer › « J'ai un code ». Message d'avertissement avant d'accepter :
   « Ta liste de courses et ton planning actuels resteront à toi mais ne seront plus affichés ; tu verras
   ceux du foyer. » Si la personne est un invité : « Crée un compte pour rejoindre un foyer » (même
   parcours que les autres demandes de compte, `AccountPrompt`).
4. **Utiliser** : la liste affiche « Partagée avec Marie et Paul » ; chaque article ajouté par quelqu'un
   d'autre porte son initiale ; le planning affiche « prévu par Marie » sous un repas d'un autre membre.
5. **Quitter** : Mon foyer › « Quitter le foyer » (confirmation). La personne retrouve une liste et un
   planning vides **(à valider : ou une copie de ceux du foyer)**.
6. **Retirer un membre** (créateur du foyer seulement) : même effet pour la personne retirée, à son
   prochain sync.
7. **Supprimer son compte** : comme « Quitter », puis la suppression habituelle.

## 3. Modèle de données (migration `20261207000001_household.sql`)

```sql
create table public.households (
  id          uuid primary key default gen_random_uuid(),
  created_by  uuid not null references auth.users(id) on delete cascade,  -- « responsable »
  name        text not null default 'Mon foyer' check (char_length(btrim(name)) between 1 and 40),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);

create table public.household_members (
  id           uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households(id) on delete cascade,
  user_id      uuid not null references auth.users(id) on delete cascade,
  role         text not null default 'MEMBER' check (role in ('OWNER','MEMBER')),
  joined_at    timestamptz not null default now(),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
-- Un seul foyer ACTIF par compte (un départ = deleted_at, gardé pour que le sync l'apprenne).
create unique index household_members_one_active on public.household_members (user_id) where deleted_at is null;

create table public.household_invitations (
  id           uuid primary key default gen_random_uuid(),
  household_id uuid not null references public.households(id) on delete cascade,
  code_hash    text not null unique,          -- sha256 du code, le code lui-même n'est jamais stocké
  created_by   uuid not null references auth.users(id) on delete cascade,
  expires_at   timestamptz not null default now() + interval '7 days',
  used_by      uuid references auth.users(id) on delete set null,
  used_at      timestamptz,
  created_at   timestamptz not null default now()
);

alter table public.shopping_lists add column household_id uuid references public.households(id) on delete set null;

-- Planning synchronisé (aussi pour une personne seule : il est enfin sauvegardé avec le compte).
create table public.meal_plan_entries (
  id            uuid primary key,
  owner_id      uuid not null default auth.uid() references auth.users(id) on delete cascade, -- auteur
  household_id  uuid references public.households(id) on delete cascade,
  day           date not null,
  recipe_id     uuid not null,                -- pas de clé étrangère : la recette peut être supprimée
  recipe_title  text not null check (char_length(recipe_title) between 1 and 200), -- copie, pour les autres membres
  servings      int  not null check (servings between 1 and 50),
  position      double precision not null default 0,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);

-- Ce que le planning a ajouté à la liste, par semaine (aujourd'hui `WeekPlan.shopping`, local).
create table public.meal_plan_weeks (
  id            uuid primary key,             -- uuidv5(foyer ou propriétaire, lundi ISO)
  owner_id      uuid not null default auth.uid() references auth.users(id) on delete cascade,
  household_id  uuid references public.households(id) on delete cascade,
  monday        date not null,
  list_id       uuid references public.shopping_lists(id) on delete set null,
  contribution  jsonb not null default '{}',  -- { amounts: {"nom|dimension": qté}, recipeIds: [...] }
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  deleted_at timestamptz, synced_at timestamptz not null default clock_timestamp()
);
```

Chaque table synchronisée reçoit le déclencheur `tg_sync_columns()` (LWW, `synced_at`) et les index
`(owner_id, synced_at, id)` et `(household_id, synced_at, id)`. `shopping_items` garde `owner_id` =
**auteur** de l'article ; l'appartenance au foyer passe par la liste (`list_id → household_id`).

Limite de 6 membres : déclencheur `before insert` sur `household_members` (compte des actifs, sous
`select … for update` du foyer pour éviter deux arrivées simultanées).

## 4. Règles d'accès (RLS) et fonctions

Fonctions d'aide (`security definer`, `set search_path = ''`, `stable`) :
- `public.my_household_id() returns uuid` : foyer actif de `auth.uid()`, ou null ;
- `public.can_access_list(p_list uuid) returns boolean` : la liste est à moi, ou `household_id` =
  `my_household_id()`.

Règles (en plus des règles « _own » existantes, que l'on garde) :

| Table | Lecture | Écriture |
|---|---|---|
| `households` | membre actif | aucune directe (fonctions) |
| `household_members` | membres du même foyer (y compris les lignes `deleted_at` : le sync doit apprendre un départ) | aucune directe (fonctions) |
| `household_invitations` | aucune directe | aucune directe (fonctions) |
| `shopping_lists` | `owner_id = moi` ou `household_id = my_household_id()` | mise à jour : idem, `household_id` et `owner_id` **inchangés** (déclencheur) |
| `shopping_items` | `can_access_list(list_id)` | insertion : `owner_id = moi` et `can_access_list(list_id)` ; mise à jour : `can_access_list(list_id)`, `owner_id` et `list_id` inchangés (déclencheur `tg_shopping_items_immutable_owner`) |
| `meal_plan_entries`, `meal_plan_weeks` | `owner_id = moi` (sans foyer) ou `household_id = my_household_id()` | insertion : `owner_id = moi`, `household_id` = `my_household_id()` (ou null sans foyer) ; mise à jour : même accès, `owner_id` inchangé |

Le `upsert(onConflict = "id")` du client (`SupabaseRemoteWriter`) passe par les deux règles (insertion
puis mise à jour) : un membre qui coche l'article d'un autre envoie la ligne avec `owner_id` = auteur ;
l'insertion échoue la vérification `owner_id = moi` seulement si la ligne n'existe pas. À vérifier en
pgTAP (§9) ; repli prévu : `update` simple pour les lignes d'un autre auteur.

Fonctions appelées par l'application (RPC, `security definer`, `set search_path = ''`, vérifient
`auth.uid()` non nul et **non anonyme**) :

| Fonction | Effet |
|---|---|
| `create_household(p_name text)` | refuse si déjà membre ; crée le foyer et la ligne `OWNER` ; rattache la liste de courses la plus récente de l'appelant (`household_id`) et son planning (`meal_plan_entries`/`weeks` à partir d'aujourd'hui) ; renvoie l'id |
| `create_household_invitation()` | membre actif seulement ; au plus 10 invitations actives par foyer ; renvoie le code en clair une seule fois |
| `accept_household_invitation(p_code text)` | code valide, non utilisé, non expiré, foyer à moins de 6 ; refuse si déjà membre ; crée la ligne `MEMBER` ; 5 essais ratés par heure et par compte (table `ai_quota`-like ou compteur dans la fonction) |
| `leave_household()` | `deleted_at` sur sa ligne ; s'il était `OWNER`, le membre le plus ancien le devient ; s'il était le dernier, le foyer est supprimé (`deleted_at`) et la liste du foyer lui revient (`household_id = null`) ; sinon les listes du foyer dont il est `owner_id` passent au nouveau responsable |
| `remove_household_member(p_user uuid)` | `OWNER` seulement ; même effet que `leave_household` pour la personne retirée |
| `household_recipe(p_recipe uuid)` | renvoie recette + ingrédients + étapes **si** un `meal_plan_entries` actif du foyer de l'appelant la cite ; sinon rien. Sert à afficher et à copier une recette prévue par un autre membre, sans ouvrir les bibliothèques |

`delete-account` (Edge Function) appelle `leave_household()` avant la suppression : sinon la cascade
`on delete cascade` de `shopping_lists.owner_id` supprimerait la liste de tout le foyer.
`merge_guest` n'est pas concerné (un invité ne peut pas appartenir à un foyer).

## 5. Pseudos des membres

Les noms affichés (« Marie ») viennent de `profiles` (pseudo, avatar). Aujourd'hui seule sa propre
ligne est lisible (`profiles_select_own`). Ajouter la règle `profiles_select_household` : lecture du
pseudo et de l'avatar des membres actifs de mon foyer (`id in (select user_id from household_members
where household_id = my_household_id() and deleted_at is null)`).

## 6. Synchronisation (téléphone)

### 6.1 Lecture

`PostgrestRemoteGateway.pullPage` ne filtre pas par propriétaire : les règles d'accès élargies suffisent
pour recevoir les lignes du foyer. Nouvelles tables à ajouter à `SyncTable`, `RemoteColumns`, Room
(entités, DAO, migration de schéma Room) : `households`, `household_members`, `meal_plan_entries`,
`meal_plan_weeks`.

### 6.2 Arrivée dans un foyer

Les lignes déjà existantes du foyer ont un `synced_at` antérieur au curseur de la personne qui arrive :
elles ne seraient jamais reçues. Après `accept_household_invitation` (et `create_household`), le client
remet à zéro les curseurs de `shopping_lists`, `shopping_items`, `meal_plan_entries`, `meal_plan_weeks`,
`households`, `household_members`, puis lance un sync complet.

### 6.3 Départ (volontaire ou retiré)

Une ligne qui sort de la portée RLS n'est jamais « reçue supprimée ». Le client lit sa propre ligne
`household_members` (reçue avec `deleted_at`) ; dès qu'il n'a plus de foyer actif, il efface localement
les lignes du foyer dont il n'est pas l'auteur (listes, articles, planning) et remet leurs curseurs à zéro.

### 6.4 Nettoyage et coffre : à adapter (point délicat)

Aujourd'hui, le garde-fou `LocalDataWiper.purgeForeign(moi)` efface **toute** ligne dont
`owner_id ≠ moi`, et `PendingOwner` décide à qui appartient une écriture en attente d'après le
`owner_id` de sa charge utile. Avec un foyer, ce serait faux :
- les articles ajoutés par Marie dans la liste du foyer seraient effacés de mon téléphone ;
- quand je coche l'article de Marie, mon écriture porte `owner_id` = Marie : à la prochaine connexion,
  elle serait rangée dans le coffre de Marie au lieu d'être envoyée.

Changement proposé :
1. `pending_writes` reçoit une colonne `account_id` (migration Room), remplie à la mise en file avec
   l'utilisateur connecté ; `purgeForeign`, `stashForeignWrites` et `UnsentWritesVault` utilisent
   `account_id` au lieu du `owner_id` de la charge utile (repli sur l'ancien comportement pour les
   écritures existantes sans `account_id`).
2. `purgeForeign(moi, foyer)` garde, en plus de mes lignes, celles de `shopping_lists` dont
   `household_id = foyer`, les `shopping_items` de ces listes, et `meal_plan_*` du foyer.

### 6.5 Temps réel

L'abonnement Realtime actuel est filtré par `owner_id` : les modifications des autres membres
n'arrivent qu'au prochain sync (retour au premier plan, ouverture de la liste, après chaque écriture,
toutes les 6 h). V1 : ajouter un sync à l'ouverture de l'écran Liste et de l'écran Planning, et un
« tirer pour actualiser ». V2 : canal Realtime filtré par `list_id` de la liste du foyer.

## 7. Planning synchronisé

`WeekPlanStore` (JSON local) est remplacé par Room (`meal_plan_entries`, `meal_plan_weeks`) avec
écriture en file comme les autres tables. Au premier lancement après la mise à jour, le planning local
existant est versé dans Room puis envoyé (une seule fois, marqueur dans les préférences).

« La liste suit le planning » (`SyncPlanShopping`, `PlanContribution`) lit et écrit `meal_plan_weeks`
au lieu de `WeekPlan.shopping`. Deux membres qui modifient le planning en même temps : chaque appareil
recalcule l'écart à partir de la contribution synchronisée ; le dernier écrit gagne (LWW par semaine),
au pire une quantité est recalculée au sync suivant. Pas de doublon d'article : la fusion par
`normalized_key` existante s'applique.

Recette d'un autre membre dans le planning : affichée avec `recipe_title` ; un appui ouvre une fiche en
lecture (`household_recipe`) avec « Ajouter à ma bibliothèque » (copie, origine `FORKED`). « Proposer la
semaine » ne propose que des recettes de **ma** bibliothèque.

## 8. Interface

- Compte › **Mon foyer** (section existante, régimes et allergies) : membres (pseudo, « responsable »),
  « Inviter quelqu'un », « J'ai un code », « Quitter le foyer », « Retirer » (responsable).
- Liste de courses : sous-titre « Partagée avec Marie et Paul » ; initiale de l'auteur sur les articles
  des autres ; « tirer pour actualiser ».
- Planning : « prévu par Marie » ; fiche en lecture d'une recette d'un autre membre.
- Montre : aucune modification (elle lit déjà la liste et le planning du téléphone ; vérifier qu'elle
  affiche la liste du foyer).
- Textes en `values/` et `values-fr/`, messages d'erreur des fonctions mappés en `UiText`
  (`HOUSEHOLD_FULL`, `INVITATION_EXPIRED`, `INVITATION_INVALID`, `ALREADY_IN_HOUSEHOLD`, `GUEST`,
  `TOO_MANY_ATTEMPTS`).

## 9. Tests

pgTAP (`supabase/tests/household.test.sql`), au moins :
- création : un invité est refusé ; deux foyers pour un même compte refusés ; liste rattachée ;
- invitation : code valide accepté une fois ; expiré, déjà utilisé, mauvais code refusés ; 7ᵉ membre
  refusé ; 6 essais ratés → refus ;
- accès : un membre lit et coche les articles de l'autre ; un non-membre ne voit rien ; `owner_id` et
  `list_id` ne peuvent pas être modifiés ; `upsert` d'un article d'un autre membre accepté ;
- départ : la personne partie ne lit plus rien ; responsable transféré ; dernier membre → liste rendue ;
- `household_recipe` : recette citée par le planning lisible, une autre recette du même membre non ;
- suppression de compte du responsable : la liste du foyer reste aux autres.

Kotlin : `purgeForeign` avec foyer (lignes du foyer gardées, autres effacées), `account_id` des
écritures, remise à zéro des curseurs à l'arrivée, départ détecté, versement du planning local,
contribution « la liste suit le planning » à deux appareils.

Deno : `delete-account` appelle `leave_household`.

## 10. Déploiement

1. Docker Desktop sur le PC (nécessaire à `supabase start` / `supabase test db`) **(à valider :
   téléchargement)**.
2. `supabase test db` en local jusqu'au vert.
3. `supabase db push --remote=gddlqvgzoyixfzxctmyq --dry-run`, puis accord du propriétaire avant `--yes`.
4. Déployer `delete-account` (accord du propriétaire).
5. APK debug et release ; essai à deux téléphones (ou téléphone + émulateur) avec deux comptes.

Ordre sûr : la migration est **additive** (nouvelles tables, colonne nullable, règles en plus) ; une
ancienne version de l'application continue de fonctionner (elle ne voit pas `household_id`).

## 11. Découpage

| Lot | Contenu | Taille |
|---|---|---|
| A | Migration + pgTAP (local) | M |
| B | Sync : `account_id` des écritures, `purgeForeign` avec foyer, nouvelles tables Room, curseurs | M |
| C | Planning dans Room et synchronisé (aussi sans foyer), versement du planning local | M |
| D | Écrans Mon foyer, invitation, liste et planning partagés, fiche en lecture | M |
| E | `delete-account`, essais à deux appareils, mise en production | S |

Les lots B et C sont utiles même sans foyer (planning sauvegardé avec le compte) et peuvent partir
avant la mise en production de A.

## 12. Questions pour le propriétaire

1. **Offre** : la découverte place le foyer dans l'offre Famille (34,99 €/an), mais la facturation Play
   n'existe pas encore. Proposition : gratuit pendant le test fermé, derrière `FeatureFlags.HOUSEHOLD`,
   réservé à l'offre Famille quand elle existera.
2. **Quitter le foyer** : repartir d'une liste et d'un planning vides, ou garder une copie ?
   Proposition : vides (simple, pas de doublons).
3. **Lien d'invitation** : code seul en V1, ou un domaine pour les App Links ?
4. **Docker Desktop** sur le PC pour les essais pgTAP en local : d'accord pour l'installer ?
5. **Planning synchronisé pour tous** (même sans foyer) : proposé, puisqu'il faut de toute façon le
   synchroniser ; le planning d'aujourd'hui serait envoyé au serveur au premier lancement.

### Réponses du propriétaire (2026-12-07) — la conception ci-dessus est à revoir en conséquence

1. **Offre : non.** Deux comptes gratuits doivent pouvoir se synchroniser. L'offre Famille peut simplifier
   l'accès, mais le partage de base reste gratuit.
   - **Idée à développer : des groupes en plus du foyer.** Un *groupe* partage des recettes communes ; une
     *famille* (le foyer) partage aussi la liste de courses et le planning.
   - **À rappeler plus tard au propriétaire :** un deuxième palier payant (premium) qui comprendrait les
     groupes et plus de liberté dans l'utilisation de l'IA. Rien à décider maintenant.
2. **Quitter le foyer : on garde** la liste et le planning, et on **demande à l'utilisateur** s'il veut
   repartir à vide.
3. **Invitation : code et lien**, les deux.
4. **Docker Desktop : installé** le 2026-12-07 (winget, 4.102.0) pour les essais pgTAP en local.
5. **Planning synchronisé : oui pour une famille**, pas pour un groupe (un groupe ne partage que des
   recettes).

Conséquences à reporter dans les sections 1 à 11 avant de coder : notion de type (famille ou groupe),
recettes partagées d'un groupe (règles d'accès sur `recipes`), plus de `FeatureFlags.HOUSEHOLD` lié à
l'offre, invitation par lien (App Links : domaine à choisir), boîte de dialogue au départ.

## 13. Ce qui a été construit (2026-12-08)

### 13.1 Familles et groupes
- `households.kind` : `FAMILY` (recettes, liste de courses, planning) ou `GROUP` (recettes seulement).
- Une seule famille par compte ; autant de groupes qu'on veut. Plafonds : 6 membres par famille,
  20 par groupe (déclencheur sur `household_members`).
- Partage **gratuit** entre comptes connectés (pas d'invité) ; aucun lien avec une offre payante.
  Le palier « premium » (groupes, plus d'IA) est une idée à rappeler au propriétaire (tasks.md P5).

### 13.2 Base (migration `20261208054442_household.sql`, essais `supabase/tests/household.test.sql`, 49 cas)
- Tables : `households`, `household_members`, `household_invitations` (empreinte sha256 du code,
  7 jours, usage unique, 10 en attente au plus par foyer), `household_join_attempts` (5 échecs par
  heure), `meal_plan_entries`, `meal_plan_weeks`, `group_recipes` ; colonne `shopping_lists.household_id`.
- Fonctions (`security definer`, `search_path = ''`) : `create_household`, `create_household_invitation`,
  `accept_household_invitation` (statut `OK`, `INVALID`, `EXPIRED`, `USED`, `FULL`, `ALREADY_MEMBER`,
  `ALREADY_IN_FAMILY`, `TOO_MANY_ATTEMPTS`), `leave_household(p_keep)`, `remove_household_member`,
  `rename_household`, `share_recipe_to_group`, `unshare_recipe_from_group`, `group_recipes_list`,
  `household_recipe` (fiche complète d'une recette prévue par la famille ou partagée dans un groupe).
- En créant une famille, la dernière liste et le planning à venir du créateur deviennent ceux de la famille.
- Départ : le dernier membre récupère la liste et le planning (ou les efface s'il repart à vide) ;
  sinon la famille passe au membre suivant, et la personne qui part reçoit, si elle le choisit, une copie
  des articles non cochés et des repas à venir.
- Suppression de compte : déclencheur `before delete` sur `auth.users` qui fait quitter les foyers
  (la liste de la famille survit). La fonction Edge `delete-account` n'a donc **pas** à être redéployée.
- `merge_guest` reprend aussi le planning ; les déclencheurs de protection laissent passer
  `smartrecipes.server_write`.
- Les images des recettes partagées ne sont pas affichées (elles sont dans le dossier privé de l'auteur).

### 13.3 Téléphone
- Room version 4 (`MIGRATION_3_4`) : tables `households`, `household_members`, `meal_plan_entries`,
  `meal_plan_weeks` ; colonnes `shopping_lists.household_id` et `pending_writes.account_id`.
- Sync : foyers et membres tirés avant les profils ; `HouseholdReconciler` purge les lignes d'une famille
  quittée et remet à zéro les curseurs des tables de famille quand l'appartenance change.
- `purgeForeign` garde les lignes de ma famille ; les écritures en attente sont rattachées au compte
  par `account_id` (et non plus par `owner_id`, qui peut être celui d'un autre membre).
- La liste de la famille passe en premier (écrans, widget, montre) ; une liste personnelle restante y est
  versée par `EnsureShoppingList`.
- Planning : `WeekPlanStore` passe des préférences à Room et se synchronise pour tous (import unique de
  l'ancien planning local).
- Écrans : Mon compte › Famille et groupes (créer, inviter, rejoindre par code, renommer, retirer,
  quitter avec « garder une copie » ou « repartir à vide ») ; écran d'un groupe (partager ou retirer
  une de mes recettes) ; fiche en lecture d'une recette partagée, avec « Copier dans mes recettes ».
- Invitation : code `ABCD-EFGH` et lien `smartrecipes://join?code=…` envoyés par la feuille de partage.
  Pas encore de lien `https://` (App Links) : il faudra un domaine.

### 13.4 Mise en production
1. Fait le 2026-12-08 (accord du propriétaire) : migration appliquée en production, version
   `20261208054442` ; vérifiée (7 tables avec règles d'accès, colonne, 10 fonctions, déclencheur).
   Les alertes du conseiller Supabase sur ces objets sont voulues (tables lues seulement par les fonctions,
   fonctions `security definer` appelables par les comptes connectés).
2. À faire : essai à deux appareils avec deux comptes (tasks.md P14).

### 13.5 Lien `https://` d'invitation (N8, proposition — au propriétaire de choisir)
Un lien `https://` ouvre l'application (App Links) ou, sans elle, une page « Installer Faitout ». Il faut un
domaine qui sert `/.well-known/assetlinks.json` (empreinte de la clé de signature) et une petite page.
1. **Sous-domaine gratuit** (Cloudflare Pages `faitout.pages.dev`, ou Netlify) : 0 €, en place en une heure ;
   nom moins rassurant, et lié au service choisi.
2. **Domaine à soi** (`faitout.app` ou `faitout.fr`, environ 10 à 20 € par an) : plus net, réutilisable pour
   la politique de confidentialité et la fiche Play Store ; demande un achat (accord du propriétaire).
3. **Rien pour l'instant** : le code `ABCD-EFGH` et le lien `smartrecipes://` suffisent tant que tout le monde
   a déjà l'application (test fermé).
Proposition : 3 pendant le test fermé, puis 2 avant la publication.
