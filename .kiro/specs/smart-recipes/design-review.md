# Revue du design technique — SmartRecipes V1 (itération 2)

> **Statut : résolu.** Vérifié dans `design.md` et `requirements.md` le 2026-11-03 ; le verdict
> CHANGES_REQUESTED ci-dessous est historique.
>
> | # | Constat | Résolution |
> |---|---|---|
> | 1 | PATCH sur une ligne `user_recipe_state` absente | `ENSURE_THEN_PATCH` (design §7.2, §7.3), implémenté dans `UserStateRepositoryImpl` |
> | 2 | Écritures de la montre vs `MarkCooked` | Liste réécrite (design §3.3) |
> | 3 | Exigences 4.4, 8.4, 20.2 | Reformulations reportées dans `requirements.md` (Ex. 4.4, 8.4, 8.11, 20.2, 38.15, 38.16) |
> | 4 | Espace de noms UUID v5 | `DeterministicIds` (design §4.3), test de vecteurs fixes |
> | 5 | Révocation à 30 jours | Seuil porté à 90 jours, aligné sur la purge (migration `0011_cron`) |

Documents relus : `SDD.md` (source de vérité), `requirements.md` (46 exigences, H1 à H9), `design.md` (§1 à §19, y compris les réponses à la revue précédente). Aucune build ni aucun test lancé (travail documentaire).

Les 16 constats de la première revue sont traités (§19.1). J'ai vérifié chaque correction dans le corps du document, pas seulement dans le tableau de réponses : `unaccent` à deux arguments (§4.4), RPC `register_device_session` + privilèges de colonnes (§4.6, §5.2), `profiles` en PATCH seul (§5.2, §7.2), renvoi ligne par ligne d'un lot rejeté (§7.3), `UnsentWritesVault` (§7.9), replis Open Graph pour toute URL (§6.2), deep links (§9.2), stack Wear (§1.1), Tile `last_viewed_recipe_id` (§12.4), opérateur `%` (§4.4), anti-résurrection (§4.5), parcours récursif du Storage (§6.5). Toutes sont correctes.

Il reste un défaut bloquant nouveau : la création de la ligne `user_recipe_state` par PATCH. Il y a aussi une incohérence sur ce que la montre a le droit d'écrire.

Échelle : HIGH = casse une exigence ou la sécurité ; MEDIUM = ambiguïté ou incohérence qui force le codeur à deviner ; NIT (= LOW) = non bloquant.

## Constats

### 1. HIGH — Un état personnel posé sur une recette sans ligne `user_recipe_state` est perdu en silence
- Où : §7.2 (« PATCH = sous-ensemble de colonnes, utilisé pour les états personnels (`is_checked`, `is_favorite`, `cooking_*`, `checked_ingredient_ids`) »), §3.3 (`PersonalStateWriter` n'envoie que des PATCH), §7.3 (« une ligne absente de la réponse a été ignorée par le trigger LWW : le worker relit la ligne serveur et l'applique localement »), §11.3, §11.5 (`StartCookingOnWatch`), §12.1 et §12.3.
- SDD : §2.1 (la montre écrit favori, réalisée, articles cochés, progression), EX-25, EX-46, EX-47, EX-73, EX-76. Exigences 2.3, 24.1, 27.8, 27.9, 28.1, 35.2, 35.12.
- Problème : `user_recipe_state` n'existe pas tant que l'utilisateur n'a touché à aucun état de la recette. Rien ne la crée côté serveur (pas de trigger sur l'insertion d'une recette). Le premier `ToggleFavorite`, `UpdateCookingProgress`, `ToggleIngredientChecked` ou `StartCookingOnWatch` sur une recette produit un PATCH, c'est-à-dire `UPDATE … WHERE id = <uuid v5>`. Cet UPDATE touche 0 ligne, et PostgREST renvoie un tableau vide sans erreur. Selon §7.3, le worker en conclut que le LWW a ignoré l'écriture, relit le serveur, ne trouve rien et applique « absent » localement. Le favori, l'étape en cours ou l'envoi en mode cuisine sur la montre disparaissent sans message, sur la montre comme sur le téléphone. Le cas est très fréquent : c'est la première interaction avec chaque recette. Le design ne dit pas non plus comment `LocalWriter` choisit entre UPSERT et PATCH pour une ligne absente. Un UPSERT de ligne complète depuis la montre ne serait pas une bonne solution : il écraserait `personal_notes` et `personal_rating` posés sur le téléphone mais pas encore reçus.
- Correction attendue : ajouter dans §7.2 une op dédiée, imposée par le registre `SyncTable` pour `user_recipe_state` :
  ```text
  WriteOp.ENSURE_THEN_PATCH (user_recipe_state uniquement, téléphone et montre) :
    1. upsert(ligne par défaut {id = uuidV5(NS_USER_RECIPE_STATE, owner_id + recipe_id), owner_id, recipe_id,
       updated_at = p.updated_at − 1 ms}) { onConflict = "id"; ignoreDuplicates = true }
       -- INSERT … ON CONFLICT DO NOTHING : n'écrase jamais une ligne existante
    2. PATCH des colonnes personnelles + updated_at = p.updated_at (règle LWW habituelle)
  ```
  `LocalWriter` crée la ligne Room par défaut dans la même transaction si elle est absente. Pour PATCH en général, ajouter dans §7.3 : « un PATCH qui touche 0 ligne ET dont la ligne est absente du serveur n'est pas un rejet LWW : il est converti en ENSURE_THEN_PATCH (tables qui l'autorisent) ou compté comme rejet définitif `REJECTED` ». Tests à ajouter en §14 : `PushWorker` « premier favori sur une recette sans état (montre) → ligne créée, `is_favorite = true` » et « ENSURE sur une ligne existante avec `personal_notes` → notes conservées ». Ajouter aussi un test pgTAP pour `ignoreDuplicates`.

### 2. MEDIUM — La liste de ce que la montre peut écrire contredit `MarkCooked`
- Où : §3.3. La montre expose `MarkCooked` (« insère un `cook_event` »), mais la phrase suivante dit « `PersonalStateWriter` accepte uniquement les champs personnels (`is_favorite`, `cooking_*`, `checked_ingredient_ids`, `shopping_items.is_checked`) ». Ni l'insertion dans `cook_events` ni `user_recipe_state.last_cooked_at` (§11.3) n'y figurent. Le test Konsist (« `wear` n'importe aucun use case d'édition ») et la conclusion « toute autre écriture est impossible depuis `wear` » laissent le codeur choisir entre retirer « réalisée » de la montre ou élargir l'interface.
- SDD : §2.1 (« sauf les états personnels (favori, « réalisée », … ) »). Exigences 2.3, 24.2, 34.7.
- Correction attendue : réécrire la phrase ainsi : « `PersonalStateWriter` accepte uniquement : `user_recipe_state` (`is_favorite`, `last_cooked_at`, `cooking_active`, `cooking_step`, `cooking_servings`, `checked_ingredient_ids`) via ENSURE_THEN_PATCH ; l'INSERT d'un `cook_events` (`device = 'WEAR'`) ; le PATCH `shopping_items.is_checked` ». Ajouter un test unitaire : `PersonalStateWriter` refuse toute autre table ou colonne.

### 3. NIT — Exigences 4.4, 8.4 et 20.2 encore contredites sur la lettre (D-18)
- Où : `requirements.md` 4.4, 8.4, 20.2 et absence de `redeem-device-session` dans les exigences 8 et 38, comparés à `design.md` D-2, D-3 et D-15.
- Pourquoi NIT : le design ne laisse plus rien à deviner. La divergence est explicite et justifiée, les reformulations exactes sont prêtes (§19.2), et leur report est conditionné à la validation utilisateur exigée par SDD §10.2. Aucun codeur ne peut se tromper.
- Correction : à la validation, reporter mot pour mot §19.2 dans `requirements.md` avant de générer `tasks.md`.

### 4. NIT — Espace de noms des UUID v5 non défini
- Où : §4.3 (`collection_recipes.id`, `user_recipe_state.id`), §11.3, §11.4. « UUID v5(owner_id || recipe_id) » ne précise ni l'UUID d'espace de noms ni l'encodage de la concaténation. Le téléphone et la montre partagent `shared`, donc le risque est faible, mais une V2 (web, autre client) devrait connaître la règle.
- Correction : ajouter dans `shared/config` `object DeterministicIds { val NS_USER_RECIPE_STATE = UUID.fromString("…"); val NS_COLLECTION_RECIPE = … }`. Nom = `"$a:$b"` (UUID en minuscules, UTF-8). Ajouter un test de vecteur fixe.

### 5. NIT — Révocation automatique à 30 jours d'une montre simplement inutilisée
- Où : §4.5 et §4.6 (cron : `revoked_at` si `last_seen_at < now() − 30 jours`). Une montre légitime rangée un mois sera déconnectée au prochain pull, sans explication.
- Correction : sur la montre, afficher dans ce cas « Session expirée après 30 jours d'inactivité » sur l'écran d'attente, ou porter le seuil à 90 jours (aligné sur la purge). Choisir et l'écrire.

## Hypothèses vérifiées
- Couverture SDD §10.2 complète :
  - Modules `shared`/`app`/`wear`, Clean Architecture, MVVM/UDF, Hilt (§2).
  - Toutes les tables de §8, plus `ai_import_quota`, `ai_global_usage`, `device_link_codes` et `cook_events` (§4.3).
  - Index full-text `tsvector` + trigramme (§4.4).
  - Soft delete avec cascade serveur, et `tg_sync_columns` sur les 12 tables synchronisées (§4.2, §4.5).
  - RLS sur toutes les tables, avec un test pgTAP `relrowsecurity` (§5.1).
  - Ouverture V2 par une policy permissive additionnelle combinée en OR, ce qui équivaut à « OR visibility = 'PUBLIC' » (§5.1).
  - Bucket privé, URLs signées, policies `storage.foldername` (§5.3).
  - Migrations dans `supabase/migrations` (§5.4).
  - `parse-recipe` : prompt, schéma strict avec les 17 champs de §4.3 (seul `timer_seconds` est optionnel), JSON-LD/microdata, Open Graph et quota quotidien utilisateur + global avec remboursement (§6.2).
  - `create-device-session` : JWT, limite de 3 par minute et 10 par heure, code de 32 octets stocké haché, 60 s, usage unique atomique, `no-store`, jamais journalisé (§6.1, §6.3, §4.6).
  - Room + file `pending_writes` (§7.1, §7.2).
  - Sync incrémentale (curseur `synced_at`), Realtime au premier plan, WorkManager, LWW serveur et client avec la même règle à égalité (§4.2, §7.4).
  - Chemins `/auth/request`, `/auth/token`, `/auth/logout`, CapabilityClient, `verifyOtp`, session Tink + Keystore, aucun token du téléphone copié, états EX-70, diagrammes mermaid (§8, §9).
  - Règle IMPORTED ≠ PUBLIC dans le domaine, plus contrainte SQL et `origin` immuable ; `COMMUNITY_ENABLED = false` (§2.4, §3.2).
  - Normalisation et algorithme de fusion avec exemples de test (§10.4, §11.6).
  - Minuteurs (§12.2), Tile et complication (§12.2, §12.4), tests (§14).
  - Même `applicationId` et même signature, documentés dans le README (§1.2).
  - Coût 0 € (§17).
- Sécurité RLS : `owner_id = (select auth.uid())` en select/insert/update ; contrôle du parent sur les tables enfants ; aucune policy DELETE ; tables serveur sans policy. Sur `device_sessions`, l'UPDATE est limité par privilèges de colonnes et par `auth_session_id = jwt.session_id` et `revoked_at is null` : une montre ne peut ni se « dé-révoquer » ni toucher la ligne d'une autre session. `register_device_session` n'agit que pour `auth.uid()`. Le `session_id` reste stable lors d'un refresh, donc la policy reste valable pendant toute la vie de la session de la montre.
- `create-device-session` / `redeem-device-session` : le code de 256 bits rend la force brute impossible sans limite de fréquence sur `redeem`. La liaison au nœud cible, la réponse unique `CODE_INVALID`, et la création du `token_hash` au dernier moment (durée OTP globale du projet non modifiée) sont correctes.
- LWW : un `INSERT … ON CONFLICT DO UPDATE` déclenche BEFORE INSERT puis BEFORE UPDATE ; un `return null` dans le second ignore la ligne, et elle est absente de la représentation renvoyée. Le mécanisme de §7.3 est donc valide pour les UPSERT. Ce n'est pas le cas pour un PATCH sur une ligne absente (constat 1).
- `extensions.unaccent('extensions.unaccent'::regdictionary, text)` et `operator(extensions.%)` fonctionnent avec `search_path = ''`.
- API citées existantes et correctement utilisées :
  - supabase-js : `auth.admin.generateLink({type:'magiclink'})` → `properties.hashed_token`, sans e-mail envoyé ; `getUserById`, `deleteUser`, `storage.list` à un seul niveau.
  - supabase-kt : `verifyEmailOtp(type = OtpType.Email.EMAIL, tokenHash = …)`, `signInWith(IDToken)` avec nonce, `signOut(SignOutScope.LOCAL)`, `SessionManager` personnalisable, `postgresChangeFlow` filtré, `upsert { onConflict; ignoreDuplicates }`.
  - Wear OS : MessageClient, CapabilityClient, NodeClient, `WearableListenerService` avec `pathPrefix`, livraison limitée à la même signature et au même applicationId, `RemoteActivityHelper`, `OngoingActivity`, `AmbientLifecycleObserver` (`androidx.wear:wear`), `SuspendingComplicationDataSourceService`, `TimeDifferenceComplicationText`, Horologist `SuspendingTileService`, Wear Compose M3 (`AppScaffold`, `ScreenScaffold`, `TransformingLazyColumn`, `EdgeButton`), `SwipeDismissableNavHost`.

## Hypothèses non vérifiées ou fausses
- FAUX : un PATCH sur `user_recipe_state` crée l'état quand la ligne n'existe pas encore (constat 1).
- NON VÉRIFIÉ, avec repli écrit : le droit `DELETE` sur `auth.sessions` pour le propriétaire des fonctions `security definer`, après les restrictions Supabase de 2025. Couvert par un test pgTAP et par un repli (D-6).
- NON VÉRIFIÉ, avec repli : l'offre gratuite Gemini pour `gemini-2.5-flash` dans l'UE et ses limites quotidiennes (D-4) ; les unions avec `null` dans `responseJsonSchema` (repli `responseSchema` + zod) ; `@mozilla/readability` + `linkedom` sous Deno 2 (repli d'extraction maison) ; Hilt, KSP2 et android-junit5 avec AGP 9.4.1 (D-11).

## Verdict
1 HIGH, 1 MEDIUM, 3 NIT → **CHANGES_REQUESTED**.
