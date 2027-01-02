# Plan de tâches : SmartRecipes (Android + Wear OS) — V1

> **PLAN D'IMPLÉMENTATION.** Ceci est la liste de tâches que le codeur coche au fur et à mesure (`- [x]`).
> Chaque tâche est petite, indépendamment **compilable** et **testable** (SDD §10.4). L'ordre suit
> **strictement SDD §10.3** : shared/domaine → Room → Supabase (Auth, schéma, RLS, migrations) → moteur
> de sync → import texte + `parse-recipe` → écran de validation → import URL → OCR → partage Android →
> bibliothèque + recherche → collections → fiche + mode cuisine → liste de courses → compte + RGPD → Wear OS.
>
> Sources : `SDD.md` (source de vérité), `requirements.md` (exigences EARS, « Ex. n »),
> `design.md` (conception, sections « §n »). Les décisions D-1 à D-18 (design §16) sont **validées**.
>
> **Vérification de référence** (toute tâche code Kotlin) : `./gradlew :<module>:assembleDebug test` doit
> réussir. Tâche touchant plusieurs modules : `./gradlew assembleDebug check`. Tâche backend SQL :
> `supabase db reset` puis `supabase test db` (pgTAP). Tâche Edge Function : `deno test`.
> La CLI Supabase et Docker sont requis pour le backend ; `supabase start` lance le projet local.

> **Avancement (2026-11-03).** `[x]` = fait et vérifié par build/tests ; une ligne **État** précise
> ce qui reste ou ce qui n'a pas pu être exécuté. Sous Windows, `./gradlew` s'écrit `.\gradlew.bat`.
> État détaillé et prochaines étapes : `HANDOFF.md`.

---

## Bloc 0 — Fondations du projet (SDD §10.3 : préalable au module shared)

- [x] 1. Convertir le projet template en multi-module SmartRecipes : renommer `rootProject.name = "SmartRecipes"`, ajouter `include(":app", ":wear", ":shared")`, et figer le catalogue de versions (ajouter les alias de plugins `android-library`, `ksp`, `hilt`, `kotlin-serialization`, `ktlint`, `detekt`, `android-junit5` et les versions correspondantes, vérifiées compatibles AGP 9.4.1 / Kotlin 2.2.20 ; supprimer `composeMaterial3` explicite au profit du BOM). Ne crée pas encore le code source du module.
      Design : §1.1, §1.2 (points 1, 7), §16 D-11. Exigences : Ex. 43.1.
      Files: `settings.gradle.kts`, `gradle/libs.versions.toml`, `build.gradle.kts`
      Verify: `./gradlew projects` liste `:app`, `:wear`, `:shared` ; `./gradlew help` réussit.

- [x] 2. Créer le module `shared` (plugin `com.android.library`, namespace `com.smartrecipes.shared`, `minSdk 26`, `buildFeatures.buildConfig = true`, `jvmToolchain(17)` + `compileOptions` Java 17) avec un `build.gradle.kts` lisant `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `GOOGLE_WEB_CLIENT_ID` depuis `local.properties` et les exposant en `BuildConfig` (chaîne vide si absent). Ajoute une classe `SupabaseConfig` (`config/`) avec `requireValid()`.
      Design : §1.2 (points 2, 6, 8), §2.5. Exigences : Ex. 38.4, Ex. 43.1.
      Files: `shared/build.gradle.kts`, `shared/src/main/AndroidManifest.xml`, `shared/src/main/kotlin/com/smartrecipes/shared/config/SupabaseConfig.kt`
      Verify: `./gradlew :shared:assembleDebug` réussit ; `BuildConfig.SUPABASE_URL` est généré.

- [x] 3. Renommer les modules `app` et `wear` : `applicationId` commun `com.smartrecipes` ; namespaces `com.smartrecipes.mobile` et `com.smartrecipes.wear` ; renommer les packages Kotlin `com.example.androidwearoshello[.wear]`. `wear` : `minSdk` 30, remplacer `compose-material` par `compose-material3`, conserver `uses-feature android.hardware.type.watch` et la meta-data `standalone=true`. Remplacer `kotlinOptions.jvmTarget` par `jvmToolchain(17)` dans les trois modules. Les deux modules dépendent de `:shared`.
      Design : §1.2 (points 3, 5, 6), §16 D-1, D-12. Exigences : Ex. 12.1, Ex. 34 (standalone).
      Files: `app/build.gradle.kts`, `wear/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `wear/src/main/AndroidManifest.xml`, sources renommées de `app` et `wear`
      Verify: `./gradlew assembleDebug` réussit pour `:app` et `:wear` ; même `applicationId`.

- [x] 4. Configurer la signature partagée (`app` et `wear`) : bloc `signingConfigs.release` lisant `keystore.properties` racine (ajouté à `.gitignore`), échec explicite si absent en release, debug non affecté. Activer `android:allowBackup="false"` et `dataExtractionRules`. Ajouter Hilt (`@HiltAndroidApp`), ktlint et detekt aux trois modules. Réécrire le `README.md` (template → SmartRecipes) en documentant le prérequis applicationId + signature commune et la config `local.properties`.
      Design : §1.2 (point 4), §8 (allowBackup). Exigences : Ex. 12.2, Ex. 12.3.
      Files: `app/build.gradle.kts`, `wear/build.gradle.kts`, `.gitignore`, `README.md`, `app/.../SmartRecipesApp.kt`, `wear/.../SmartRecipesWearApp.kt`, détekt/ktlint config
      Verify: `./gradlew assembleDebug check` réussit (debug) ; `./gradlew check` exécute ktlint/detekt sans erreur.

## Bloc 1 — Module shared : domaine, modèles, use cases (SDD §10.3 étape 1)

- [x] 5. Créer les enums et modèles immuables du domaine (`domain/model/`) : `Visibility`, `Origin`, `Difficulty`, `DietFlag`, `UnitCode`, `Dimension`, `Aisle`, `UnitSystem`, `SyncStatus` ; `Recipe`, `Ingredient`, `Step`, `RecipeCollection`, `ShoppingList`, `ShoppingItem`, `UserRecipeState`, `CookEvent`, `DeviceSession`, `Profile`, `UserPreferences`, `ImportDraft` ; types d'identifiants. `FeatureFlags.COMMUNITY_ENABLED = false`.
      Design : §2.3, §2.4, §3.1. Exigences : Ex. 44.5, Ex. 45.
      Files: `shared/src/main/kotlin/com/smartrecipes/shared/domain/model/*.kt`, `shared/.../config/FeatureFlags.kt`
      Verify: `./gradlew :shared:compileDebugKotlin` réussit.

- [x] 6. Implémenter `DeterministicIds` (UUID v5, SHA-1 via `MessageDigest`) avec `userRecipeState(ownerId, recipeId)` et `collectionRecipe(collectionId, recipeId)`, et son test `DeterministicIdsTest` vérifiant les trois vecteurs fixes de design §4.3.
      Design : §4.3. Exigences : Ex. 1 (idempotence des états).
      Files: `shared/.../config/DeterministicIds.kt`, `shared/src/test/kotlin/.../DeterministicIdsTest.kt`
      Verify: `./gradlew :shared:test` — `DeterministicIdsTest` passe (vecteurs `python.org`, userRecipeState, collectionRecipe).

- [x] 7. Implémenter la normalisation des quantités et unités (`domain/normalization/`) : `UnitCatalog` (table fr+en de §10.4), `QuantityParser` (décimaux, fractions Unicode/ASCII, lettres fr/en, plages, non quantifiable), `UnitConverter`, `QuantityFormatter`, `IngredientNameNormalizer`, avec tests paramétrés (≥ 40 cas).
      Design : §10.4. Exigences : Ex. 16.1 à 16.4, Ex. 26.3, Ex. 26.4.
      Files: `shared/.../domain/normalization/{UnitCatalog,QuantityParser,UnitConverter,QuantityFormatter,IngredientNameNormalizer}.kt`, tests associés
      Verify: `./gradlew :shared:test` — tests de normalisation passent.

- [x] 8. Implémenter `TimerDetector` (regex fr/en, formes composées `1 h 30`, plages → borne haute, bornes 1 s..24 h), `UrlNormalizer` (§10.2) et `TitleSimilarity` (Jaro-Winkler sur titres normalisés), avec tests.
      Design : §10.2, §10.4. Exigences : Ex. 16.6, Ex. 16.7, Ex. 20.3.
      Files: `shared/.../domain/normalization/{TimerDetector,UrlNormalizer,TitleSimilarity}.kt`, tests associés
      Verify: `./gradlew :shared:test` — tests passent.

- [x] 9. Implémenter `RecipeNormalizer` (orchestre §10.2 étape 4 : découpe des ingrédients bruts, conversion vers le système préféré, `normalized_name`, détection des minuteurs, nettoyage des tags/titres) à partir d'un `ParsedRecipe` du domaine, avec tests.
      Design : §10.2 (étape 4), §10.4. Exigences : Ex. 16.1 à 16.7.
      Files: `shared/.../domain/normalization/RecipeNormalizer.kt`, `shared/.../domain/model/ParsedRecipe.kt`, test associé
      Verify: `./gradlew :shared:test` — `RecipeNormalizerTest` passe.

- [x] 10. Implémenter les politiques du domaine : `VisibilityPolicy` (IMPORTED jamais PUBLIC, flag faux → seul PRIVATE, FORKED selon `ForkEvidence.isSubstantiallyModified`), `RecipeValidator` (bornes de §3.4), `WatchWritePolicy` (tableau §3.3), avec tests exhaustifs.
      Design : §3.2, §3.3, §3.4. Exigences : Ex. 44.4, Ex. 46 (droit d'auteur), Ex. 17.5, Ex. 34.7, Ex. 34.8.
      Files: `shared/.../domain/policy/{VisibilityPolicy,RecipeValidator,WatchWritePolicy,ForkEvidence}.kt`, tests associés
      Verify: `./gradlew :shared:test` — tests de politiques passent.

- [x] 11. Implémenter la logique métier pure restante : `ShoppingListMerger` (fusion §11.6), `AisleClassifier` (dictionnaire `shared/src/main/resources/aisles_fr_en.json`), `FridgeMatcher` (§11.2), `TimerStateMachine` (transitions pures §12.2), `TrustedClock` (strictement croissant), avec tests (exemples chiffrés de §11.6).
      Design : §11.2, §11.6, §12.2, §7.6. Exigences : Ex. 16.8, Ex. 23, Ex. 29.1 à 29.5.
      Files: `shared/.../domain/{shopping,fridge,timer,time}/*.kt`, `shared/src/main/resources/aisles_fr_en.json`, tests associés
      Verify: `./gradlew :shared:test` — `ShoppingListMergerTest`, `AisleClassifierTest`, `FridgeMatcherTest` passent.

- [x] 12. Déclarer toutes les interfaces de dépôts (`domain/repository/`) et les signatures des use cases (`domain/usecase/{recipe,importing,library,collection,shopping,cooking,account,sync}/`) sans implémentation data, et ajouter le test Konsist « `domain` sans import `android.*` ».
      Design : §2.2, §2.3, §14 (architecture). Exigences : Ex. 43.3.
      Files: `shared/.../domain/repository/*.kt`, `shared/.../domain/usecase/**/*.kt`, `shared/src/test/.../architecture/DomainPurityKonsistTest.kt`
      Verify: `./gradlew :shared:test` — test Konsist de pureté du domaine passe.

## Bloc 2 — Room : cache local + file d'écritures (SDD §10.3 étape 2)

- [x] 13. Créer `SmartRecipesDatabase` (version 1, `exportSchema = true`) avec les entités synchronisées (une par table, colonnes snake_case, pas de `@ForeignKey`), les `TypeConverter` (listes JSON, `Instant`→`Long`), et les entités locales `PendingWriteEntity`, `PendingUploadEntity`, `SyncCursorEntity`, `ImportJobEntity`, `TimerEntity`, plus `RecipeFts` (`@Fts4`) et `recipe_fts_map`.
      Design : §7.1, §7.2. Exigences : Ex. 1.6, Ex. 1.7, Ex. 2.8, Ex. 2.9.
      Files: `shared/.../data/local/{SmartRecipesDatabase.kt,entity/*.kt,converter/*.kt}`, schéma exporté
      Verify: `./gradlew :shared:assembleDebug` génère la base ; schéma JSON exporté présent.

- [x] 14. Écrire les DAO (lecture avec filtre `deleted_at IS NULL`, écriture, FTS) et le `LibraryQueryBuilder` (`@RawQuery` à paramètres liés), avec tests Robolectric + `MigrationTestHelper` : DAO, FTS, requêtes de bibliothèque (filtres combinés, tris).
      Design : §7.1, §11.1. Exigences : Ex. 5.5, Ex. 21, Ex. 22, Ex. 23.
      Files: `shared/.../data/local/dao/*.kt`, `shared/.../data/local/LibraryQueryBuilder.kt`, tests Room
      Verify: `./gradlew :shared:test` — tests DAO/FTS/requêtes passent.

- [x] 15. Implémenter `LocalWriter` (transaction Room : modifie l'entité, pose `updated_at` via `TrustedClock`, insère/fusionne `pending_writes`), `PendingWriteQueue` (coalescence par `(table,row_id)`, conservation de `seq`, UPSERT/PATCH/ENSURE_THEN_PATCH), le registre `SyncTable` (op imposée par table) et le refus d'une op interdite (`IllegalArgumentException`). Tests : coalescence, conservation `seq`, refus UPSERT sur `profiles`.
      Design : §7.2. Exigences : Ex. 2.1 à 2.3, Ex. 2.5.
      Files: `shared/.../data/sync/{LocalWriter,PendingWriteQueue,SyncTable}.kt`, tests associés
      Verify: `./gradlew :shared:test` — tests de la file passent.

## Bloc 3 — Supabase : Auth, schéma SQL, RLS, migrations (SDD §10.3 étape 3)

- [x] 16. Initialiser `supabase/` (`config.toml` avec `verify_jwt` par fonction) et écrire les migrations d'extensions et de fonctions communes `…0001_extensions_common.sql` : extensions, `tg_sync_columns` (LWW + curseur), `tg_recipes_protect`. Test pgTAP du trigger LWW (plus ancien et égal ignorés, plus récent appliqué, borne +5 min ; UPDATE sans `updated_at` hors `server_write` → inchangé).
      Design : §4.1, §4.2, §5.4. Exigences : Ex. 3.1 à 3.3, Ex. 3.6.
      Files: `supabase/config.toml`, `supabase/migrations/20260301000001_extensions_common.sql`, `supabase/tests/lww_trigger.test.sql`
      Verify: `supabase db reset` applique la migration ; `supabase test db` — `lww_trigger` passe.
      **État :** migrations appliquées et pgTAP vert en local (`supabase test db`, 36/36, 2026-11-03).

- [x] 17. Écrire les migrations des tables `…0002` (profiles, user_preferences, trigger `handle_new_user`) et `…0003` (recipes, ingredients, steps) avec contraintes CHECK, triggers (`recipes_protect`, `recipes_sync`), index, contraintes `recipes_imported_never_public` et `recipes_v1_private_only`. Tests pgTAP : contraintes, `origin` immuable.
      Design : §4.3, §3.2 (défense en profondeur). Exigences : Ex. 3.1, Ex. 17.3, Ex. 17.4, Ex. 46.
      Files: `supabase/migrations/20260301000002_profiles_preferences.sql`, `…0003_recipes_ingredients_steps.sql`, `supabase/tests/constraints.test.sql`
      Verify: `supabase db reset` ; `supabase test db` — `constraints` passe (IMPORTED/PUBLIC refusé, V1 PRIVATE, origin immuable).
      **État :** migrations appliquées et pgTAP vert en local (`supabase test db`, 36/36, 2026-11-03).

- [x] 18. Écrire les migrations `…0004` (collections, collection_recipes), `…0005` (shopping_lists, shopping_items), `…0006` (user_recipe_state, cook_events + trigger `tg_cook_events_count`) avec triggers de sync, index et contraintes.
      Design : §4.3. Exigences : Ex. 24, Ex. 25, Ex. 29, Ex. 30.
      Files: `supabase/migrations/20260301000004_collections.sql`, `…0005_shopping.sql`, `…0006_user_state_cook_events.sql`
      Verify: `supabase db reset` applique sans erreur ; `supabase test db` reste vert.
      **État :** migrations appliquées et pgTAP vert en local (`supabase test db`, 36/36, 2026-11-03).

- [x] 19. Écrire les migrations `…0007` (device_sessions, device_link_codes), `…0008` (ai_import_quota, ai_global_usage) et `…0009_search.sql` (`refresh_recipe_search`, triggers de recherche, fonction `search_recipes` avec `unaccent` qualifié à deux arguments et `operator(extensions.%)`). Test pgTAP `search.test.sql` (recette + ingrédient accentués, « creme », trigramme).
      Design : §4.3, §4.4. Exigences : Ex. 21.
      Files: `supabase/migrations/20260301000007_devices.sql`, `…0008_ai_quota.sql`, `…0009_search.sql`, `supabase/tests/search.test.sql`
      Verify: `supabase db reset` ; `supabase test db` — `search` passe.
      **État :** migrations appliquées et pgTAP vert en local (`supabase test db`, 36/36, 2026-11-03).

- [x] 20. Écrire `…0010_functions.sql` (`consume_ai_quota`, `refund_ai_quota`, `redeem_device_link_code`, `revoke_device_session`, `register_device_session` avec `execute` révoqué/accordé selon §4.6), `…0011_cron.sql` (purge 90 j, pg_cron), `…0012_realtime.sql` (publication). Tests pgTAP : quota, codes appareil, `register_device_session` (connexion→déconnexion→reconnexion), `revoke_device_session` (suppression `auth.sessions`, D-6), `deterministic_ids.test.sql`.
      Design : §4.3, §4.5, §4.6, §4.7, §16 D-6. Exigences : Ex. 8, Ex. 9.8, Ex. 11.8, Ex. 11.10, Ex. 19.5.
      Files: `supabase/migrations/20260301000010_functions.sql`, `…0011_cron.sql`, `…0012_realtime.sql`, `supabase/tests/{quota,device_sessions,deterministic_ids}.test.sql`
      Verify: `supabase test db` — `quota`, `device_sessions`, `deterministic_ids` passent.
      **État :** migrations appliquées et pgTAP vert en local (`supabase test db`, 36/36, 2026-11-03).

- [x] 21. Écrire `…0013_rls.sql` (RLS activée + policies par opération et par table, privilèges de colonnes `profiles`/`device_sessions`) et `…0014_storage.sql` (bucket `recipe-images` privé, policies Storage), plus `seed.sql`. Tests pgTAP : `rls_enabled` (toute table `public` a `relrowsecurity`), `rls_isolation` (isolation A/B, écriture refusée `42501`), `profiles` (UPSERT refusé, PATCH accepté), `user_recipe_state` (INSERT ON CONFLICT DO NOTHING n'écrase pas).
      Design : §5.1, §5.2, §5.3. Exigences : Ex. 38.1, Ex. 38.2, Ex. 38.3.
      Files: `supabase/migrations/20260301000013_rls.sql`, `…0014_storage.sql`, `supabase/seed.sql`, `supabase/tests/{rls_enabled,rls_isolation,profiles}.test.sql`
      Verify: `supabase test db` — tous les tests pgTAP passent (suite complète verte).
      **État :** migrations appliquées et pgTAP vert en local (`supabase test db`, 36/36, 2026-11-03).

- [x] 22. Implémenter côté `shared` l'accès Supabase (`data/remote/`) : `SupabaseClientFactory`, DTO kotlinx.serialization (colonnes explicites, mapping `group_name`↔`group`), `PostgrestDataSource`, `FunctionsDataSource`, `StorageDataSource`, `RealtimeDataSource` ; et `data/auth/` : `EncryptedSessionManager` (Tink AEAD + Keystore), `TinkAeadProvider`, `InstallationId`. DI Hilt `SupabaseModule`, `DatabaseModule`. Tests : sérialisation des DTO, `EncryptedSessionManager` (round-trip, échec de déchiffrement).
      Design : §2.5, §8, §4.1 (group_name), §5.3. Exigences : Ex. 9.2, Ex. 38.4.
      Files: `shared/.../data/remote/**/*.kt`, `shared/.../data/auth/*.kt`, `shared/.../di/{SupabaseModule,DatabaseModule}.kt`, tests associés
      Verify: `./gradlew :shared:test` — tests DTO et session passent ; `:shared:assembleDebug` réussit.
      **État :** Reste : `PostgrestDataSource.searchRecipes` (RPC `search_recipes`), à faire avec la tâche 34.

## Bloc 4 — Moteur de synchronisation (SDD §10.3 étape 4)

- [x] 23. Implémenter `Merger` (règle LWW pure §7.4 : local plus récent, distant plus récent, égalité → serveur gagne, suppression distante, écriture en attente sur ligne supprimée) et les implémentations de dépôts (`data/repository/`) exposant des `Flow` Room. Tests unitaires exhaustifs du `Merger`.
      Design : §7.4, §2.2. Exigences : Ex. 3.3 à 3.8, Ex. 5.3, Ex. 5.4.
      Files: `shared/.../data/sync/Merger.kt`, `shared/.../data/repository/*.kt`, `shared/src/test/.../MergerTest.kt`
      Verify: `./gradlew :shared:test` — `MergerTest` couvre les cas d'égalité et de suppression.

- [x] 24. Implémenter `SyncEngine` (pull incrémental paginé 500, curseur `synced_at`, fenêtre de recouvrement 2 min, Mutex, resync complète > 80 j, anti-résurrection 90 j), `SyncCursorStore` et `PushWorker` (lots de 100, isolement d'un rejet, classification des erreurs §7.3, refresh de session). Tests Robolectric : pagination, curseur inchangé en échec, recouvrement idempotent, lot avec une ligne rejetée, `ENSURE_THEN_PATCH`.
      Design : §7.2, §7.3, §7.4. Exigences : Ex. 2.4 à 2.7, Ex. 3.4, Ex. 3.5, Ex. 4.4, Ex. 4.6, Ex. 4.7.
      Files: `shared/.../data/sync/{SyncEngine,PushWorker,SyncCursorStore}.kt`, `shared/.../di/SyncModule.kt`, tests associés
      Verify: `./gradlew :shared:test` — tests `SyncEngine`/`PushWorker` passent.
      **État (2026-11-04) :** branché sur Supabase côté téléphone. Vérifié sur émulateur contre le projet hébergé : à l'ouverture, `SyncWorker` → SUCCESS, les 3 recettes locales en attente sont arrivées sur le serveur, le pull des 11 tables passe sans erreur ni rejet, la sync périodique est planifiée. Puis, données de test créées dans l'app et retrouvées sur le serveur : recette + 3 ingrédients + 2 étapes, collection + lien, « Ma liste » + 4 articles, cochage (PATCH) ; suppressions de la collection et des articles reçues en tombstones (le serveur a aussi supprimé le lien par cascade). Aucun push rejeté. Pas encore vérifié en conditions réelles : ENSURE_THEN_PATCH (pas d'UI favori/progression), réception de modifications faites sur un autre appareil.
      - Push : `SupabaseRemoteWriter` (UPSERT groupé par jeu de colonnes, tombstones en UPDATE, PATCH, ENSURE_THEN_PATCH en deux requêtes, classes d'erreur §7.3, `synced_at` jamais envoyé).
      - Pull : `PostgrestRemoteGateway` (filtre `(synced_at, id)`, curseur exact en microsecondes entre deux pages) et `RoomMergeApplier` (upsert/suppression Room par table, FTS, abandon de l'écriture perdante). `device_sessions` n'est pas tirée.
      - `SyncCoordinator` : un seul passage à la fois, push jusqu'à vider la file puis pull, `SyncStatusStore` mis à jour.
      - App : `PushWorker`/`SyncWorker`, `SyncScheduler` (push unique `KEEP` + backoff 30 s, sync périodique 6 h), `SyncTriggers` (connexion → sync, déconnexion → annulation, écriture en file → push, premier plan → sync si > 30 s).
      - Corrigé au passage : `RecipeRepositoryImpl.save` n'enregistrait ni les ingrédients ni les étapes (ni en local, ni dans la file).
      - Tests : `SupabaseSyncMappingTest`, `SyncCoordinatorTest`, `RecipeRepositorySaveRoomTest`.
      - Reste : relecture de la ligne serveur après un rejet définitif ou un LWW ignoré, `attempts` / « bloquée » (≥ 20), resynchronisation complète à 80 jours, sync de la montre (tâche 45), Realtime (tâche 25).

- [ ] 25. Implémenter `RealtimeSync` (abonnement `ON_START`/désabonnement `ON_STOP`, canal `user:{uid}`, merge sans avancer le curseur, backoff), `PeriodicSyncWorker` (6 h téléphone / 12 h montre), `SyncStatusStore` (`StateFlow<SyncStatus>`, `Pending(count)`, `Offline`, `Error(cause)`), `UnsentWritesVault` + `SignOutCoordinator` + `LocalDataWiper`. Tests : `TrustedClock` croissant, `SignOutCoordinator`/vault (push réussi/échec, réinjection, autre utilisateur, expiration), `InstallationId` conservé après wipe.
      **Audit N1 (2026-12-09) : Manque réel : en direct, seul le foyer (N10) ; les changements de ses propres recettes faits sur un autre appareil arrivent au prochain retour dans l'application. Montre : pas de sync périodique (au lancement et au premier plan seulement). Jugé peu utile avant publication → N19.**
      Design : §7.5, §7.6, §7.7, §7.8, §7.9. Exigences : Ex. 4.1 à 4.3, Ex. 4.5, Ex. 4.8, Ex. 6.1 à 6.5, Ex. 11.2.
      Files: `shared/.../data/sync/{RealtimeSync,PeriodicSyncWorker,SyncStatusStore,UnsentWritesVault,SignOutCoordinator,LocalDataWiper}.kt`, tests associés
      Verify: `./gradlew :shared:test` — tests sync périodique / vault passent.
      **État (2026-11-04) :** Partiel. Fait : `SyncStatusStore` (alimenté par `SyncCoordinator`), `UnsentWritesVault`, `SignOutCoordinator`, `LocalDataWiper`, sync périodique 6 h du téléphone (`SyncWorker` périodique, voir tâche 24). Reste : `RealtimeSync`, sync périodique 12 h de la montre, annulation des workers par `LocalDataWiper`.

- [ ] 26. Implémenter l'auth téléphone (`AuthRepository` : Credential Manager Google avec nonce, e-mail/mot de passe, reset) et l'écran de connexion `app` (bibliothèque navigation Compose à routes typées, pilotage par `SessionStatus`), avec le squelette d'app `app` (`MainActivity`, `SmartRecipesApp` `Configuration.Provider`, thème M3). Tests Compose : écran de connexion (validation locale, messages génériques).
      **Audit N1 (2026-12-09) : Bouton Google fait le 2026-12-09 (P17). Manque réel : « Mot de passe oublié » dans l'écran de connexion (rien dans l'interface) → N15.**
      Design : §8, §2.2, §13.1. Exigences : Ex. 31.1 à 31.4, Ex. 32.
      Files: `app/.../auth/*.kt`, `app/.../navigation/*.kt`, `app/.../ui/theme/*.kt`, `app/.../MainActivity.kt`, `shared/.../data/repository/AuthRepositoryImpl.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : e-mail/mot de passe, écran de connexion, squelette d'app, navigation pilotée par la session. Reste : bouton Google (Credential Manager + nonce ; `AuthRepositoryImpl.signInWithGoogle` existe), réinitialisation du mot de passe dans l'UI.

## Bloc 5 — Import texte + Edge Function `parse-recipe` (SDD §10.3 étape 5)

- [x] 27. Créer le socle Edge Functions (`functions/_shared/` : `auth.ts`, `errors.ts`, `log.ts`, `supabase-admin.ts`, `rate-limit.ts`, `deno.json`) et `parse-recipe` (validation zod, `consume_ai_quota`/`refund_ai_quota`, appel Gemini contraint par schéma JSON `schema.ts`, prompt `prompt.ts`, `gemini.ts`), branche TEXT uniquement d'abord. Tests `deno test` : validation d'entrée, schéma zod, remboursement du quota, codes d'erreur, absence de secret dans `console`.
      Design : §6.1, §6.2 (branche TEXT, Gemini, schéma, prompt), §16 D-4. Exigences : Ex. 15, Ex. 19.5 à 19.8, Ex. 38.
      Files: `supabase/functions/_shared/*.ts`, `supabase/functions/parse-recipe/{index,prompt,schema,gemini}.ts`, `supabase/functions/parse-recipe/*_test.ts`
      Verify: `deno test` (dans `supabase/functions`) — tests `parse-recipe` TEXT passent.

- [x] 28. Implémenter côté téléphone l'import texte : `ImportRepository`/`FunctionsDataSource.parseRecipe`, `ImportWorker` (file d'imports `import_jobs`, parallélisme ≤ 3, mapping `ImportError`), use cases `StartTextImport`, détection de doublons (§10.2 étape 6), écran « Importer » (coller un texte ≥ 20 car.). Tests : mapping d'erreurs, détection de doublons.
      Design : §10.1, §10.2, §13 (erreurs). Exigences : Ex. 13.3, Ex. 13.7, Ex. 19.1 à 19.4, Ex. 20.1, Ex. 20.8.
      Files: `app/.../importing/{ImportWorker.kt,ImportViewModel.kt}`, `app/.../ui/importing/*.kt`, `shared/.../data/repository/ImportRepositoryImpl.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État (2026-11-04) :** vérifié en réel sur le projet hébergé (import texte → Gemini → écran de validation). Corrigé :
      - le téléphone envoyait `"url": null` / `"image": null`, refusés par zod (`.optional()`) : tout import finissait en `INVALID_INPUT` (`FunctionsDataSource.FUNCTIONS_JSON`, `explicitNulls = false`) ;
      - délais : 40 s côté client (requête et lecture OkHttp, 10 s par défaut) ; texte > 20 000 caractères signalé avant l'envoi.
      Robustesse ajoutée :
      - repli local `LocalRecipeTextParser` (rubriques fr/en, métadonnées, sections, sans rubrique) si l'IA échoue, bandeau « Analyse simplifiée » ;
      - `parse-recipe` : modèles découverts par ListModels (cache 1 h) puis noms de repli, nouvel essai sans schéma strict sur 400, réponse nettoyée champ par champ (`sanitize.ts`), arrêt immédiat si clé refusée ou région non prise en charge, raison et trace des essais dans `hint` et les journaux ;
      - titre manquant accepté (saisi à la validation).
      Reste : un import a pris ≈ 20 s (essais successifs) ; mesurer le modèle retenu et raccourcir la chaîne.

## Bloc 6 — Écran de validation (SDD §10.3 étape 6)

- [x] 29. Implémenter l'écran de validation (`app/.../validation/`) : formulaire complet pré-rempli éditable, « Enregistrer » désactivé si `RecipeValidator` échoue (titre vide), bandeau `confidence < 0,6`, dialogue d'abandon, use case `SaveImportedRecipe` (`origin = IMPORTED`, `visibility = PRIVATE`, compression + envoi image, `LocalWriter`). Tests Compose : enregistrer désactivé si titre vide, dialogue d'abandon.
      Design : §10.3, §10.6. Exigences : Ex. 17.1 à 17.6, Ex. 18.5 à 18.9.
      Files: `app/.../validation/*.kt`, `app/.../importing/{ImageCompressor,ImageUploader}` (ou `shared/.../data/image/*`), `shared/.../domain/usecase/importing/SaveImportedRecipe.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.

## Bloc 7 — Import URL (SDD §10.3 étape 7)

- [x] 30. Étendre `parse-recipe` à la branche URL : `fetchPage` (timeout 4 s, 2 Mo, 5 redirections revalidées, anti-SSRF), extraction `jsonld.ts`/`microdata.ts`/`opengraph.ts`, mappage déterministe `extract.ts` (sans IA, sans quota), domaines réseaux sociaux, replis Open Graph. Tests `deno test` : JSON-LD, `@graph`, microdata, Open Graph Instagram, blog sans JSON-LD, SSRF (IP privées, redirection).
      Design : §6.2 (branches URL, JSON-LD, microdata, Open Graph, réseaux sociaux), §16 D-9. Exigences : Ex. 14.1 à 14.4, Ex. 14.8 à 14.10, Ex. 15.9.
      Files: `supabase/functions/parse-recipe/{extract,jsonld,microdata,opengraph}.ts`, pages HTML de test, `*_test.ts`
      Verify: `deno test` — tests d'extraction URL passent.
      **État :** `deno test` vert (2026-11-03).

- [x] 31. Implémenter côté téléphone l'import URL : validation http(s) (`UrlNormalizer`), coller un lien, détection du presse-papiers (`onWindowFocusChanged`, SHA-256 déjà proposé), bannière « Importer le lien copié ? ». Tests : validation d'URL, non-reproposition.
      Design : §10.1 (presse-papiers), §10.2. Exigences : Ex. 13.5, Ex. 13.6, Ex. 13.12, Ex. 13.13.
      Files: `app/.../importing/{ClipboardDetector.kt}`, `app/.../ui/importing/*.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État (2026-11-04) :** Fait. Source « Lien web » dans l'écran d'import (validation http(s), messages d'erreur propres au lien), bandeau « Importer le lien copié ? » lu à l'ouverture de l'écran. Tests `ImportUiStateTest`. Limite : les hachages déjà proposés sont gardés en mémoire (`ImportDraftHolder`), pas persistés ; un lien peut être reproposé après redémarrage de l'app.

## Bloc 8 — OCR ML Kit (SDD §10.3 étape 8)

- [x] 32. Implémenter l'import image/OCR : `OcrProcessor` (ML Kit Text Recognition v2, concaténation, repli image jointe si < 300 car.), `DocumentScannerLauncher` (ML Kit Document Scanner, sans permission caméra), branche `OCR` de `ImportWorker`, galerie `PickMultipleVisualMedia(≤10)`, extension `OCR` de `parse-recipe` (partie `inline_data`). Tests : OCR vide → `OCR_EMPTY`, repli image. `deno test` branche OCR.
      **Audit N1 (2026-12-09) : fait. Remplacé par la lecture des photos par l'IA (vision) puis par ML Kit sur le téléphone (O1). Scanner de documents abandonné (le sélecteur et l'appareil photo suffisent).**
      Design : §10.1, §10.2 (étape 1), §6.2 (OCR). Exigences : Ex. 13.4, Ex. 13.8 à 13.11, Ex. 14.5 à 14.7, Ex. 18.2.
      Files: `app/.../importing/{OcrProcessor,DocumentScannerLauncher}.kt`, `supabase/functions/parse-recipe/*` (OCR), tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` et `deno test` passent.
      **État (2026-11-04) :** Fait autrement que prévu, à valider. Les images sont lues directement par Gemini (vision) au lieu d'un OCR ML Kit sur l'appareil : meilleure lecture des mises en page, de l'écriture manuscrite et des recettes sur plusieurs captures, sans dépendance ML Kit. Écran d'import : « Prendre en photo » (appareil photo du système via `FileProvider`, sans permission) et « Captures d'écran » (sélecteur de photos, 6 au plus), vignettes numérotées dans l'ordre, retrait. `ImportImageStore` réduit chaque image (côté long ≤ 2048 px, court ≤ 1536 px, rotation EXIF, JPEG 82) dans le stockage privé ; la cuisson `IMAGES` envoie `kind = OCR` + `images[]` à `parse-recipe` ; images supprimées quand la recette est prête ou la cuisson supprimée, gardées si elle rate (relance). `parse-recipe` : `images` (≤ 6, ≤ 2 Mo chacune, JPEG/PNG/WebP), texte facultatif pour OCR, images placées avant la consigne, délais 35 s / 50 s, `image_url` mis à null. Tests `ImportUiStateTest` (réduction, sous-échantillonnage) et `deno test` branche OCR (4 tests). Reste : pas d'analyse locale de repli sans IA (ML Kit), pas de scanner de documents (recadrage auto).

## Bloc 9 — Intent de partage Android (SDD §10.3 étape 9)

- [x] 33. Implémenter `ShareReceiverActivity` (`ACTION_SEND` text/plain et image/*, `ACTION_SEND_MULTIPLE` image/*, copie des `Uri` dans le cache privé, routage URL vs texte vs image), notifications d'import (canal `imports`), écran « Imports en cours » (repli sans `POST_NOTIFICATIONS`). Tests : routage du contenu partagé.
      **Audit N1 (2026-12-09) : fait. `ShareReceiverActivity` (tâche 51), carte de cuisson, notification de fin, page de la cuisson (`kitchen/{jobId}`).**
      Design : §10.1, §2.3. Exigences : Ex. 13.1 à 13.4, Ex. 20.9 à 20.11.
      Files: `app/.../ShareReceiverActivity.kt`, `app/src/main/AndroidManifest.xml`, `app/.../importing/ImportNotifications.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : `ShareRouter` (+ tests). Reste : `ShareReceiverActivity`.
      Cuisson (2026-11-04) : l'import ne fait plus attendre l'utilisateur. « Lancer la cuisson » crée une tâche locale (`import_jobs`, `CookingJobRepository`) et un `CookRecipeWorker` (WorkManager) analyse en arrière-plan (IA, repli local pour un texte), enregistre la recette puis marque la tâche prête. Carte « En cuisson… » avec marmite animée dans la bibliothèque, page `kitchen/{jobId}` (durée, aperçu, relancer/supprimer si ratée), fenêtre « Votre recette est prête ! » (Voir), notification système si l'application est en arrière-plan (permission demandée au premier lancement). L'écran de validation n'est plus utilisé : la recette se corrige avec « Modifier ». Vérifié sur émulateur (2 cuissons, ≈ 4 s côté Gemini).

## Bloc 10 — Bibliothèque et recherche (SDD §10.3 étape 10)

- [x] 34. Implémenter la bibliothèque téléphone : `ObserveLibrary` (filtres combinés, tris), liste/grille (choix DataStore, miniatures Coil via `RecipeImageFetcher`), recherche hybride (FTS Room immédiat + RPC `search_recipes` après 300 ms), « Mon frigo ». `RecipeImageFetcher` (Fetcher + Keyer Coil, URL signées). Tests Compose + use cases.
      **Audit N1 (2026-12-09) : fait. Grille ou liste, filtres par étiquettes et tris, images par `RecipeImageLoader` (au lieu de Coil), « Mon frigo » (tâche 53). La recherche serveur `search_recipes` n'est pas appelée : la recherche locale suffit.**
      Design : §11.1, §11.2, §5.3 (images). Exigences : Ex. 20.1 à 20.5, Ex. 21.1 à 21.6, Ex. 22, Ex. 23, Ex. 24.
      Files: `app/.../library/*.kt`, `app/.../fridge/*.kt`, `shared/.../data/image/RecipeImageFetcher.kt`, `shared/.../domain/usecase/library/*.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : `ObserveLibrary` + liste simple, `LibraryQueryBuilder`, `FridgeMatcher`. Reste : filtres/tris dans l'UI, grille, Coil + `RecipeImageFetcher`, recherche hybride, « Mon frigo ».

- [x] 35. Implémenter favoris, historique, notes personnelles (`ToggleFavorite`, `MarkCooked` + incrément optimiste local, `SetPersonalRating`, `SetPersonalNotes`) via `user_recipe_state` (id déterministe, `ENSURE_THEN_PATCH`). Tests use cases.
      Design : §11.3. Exigences : Ex. 24.1 à 24.6.
      Files: `shared/.../domain/usecase/{recipe,cooking}/*.kt`, `app/.../recipe/*` (actions), tests
      Verify: `./gradlew :shared:test :app:testDebugUnitTest` réussit.
      **État :** Logique et tests faits ; branchement à la fiche : tâche 37.

## Bloc 11 — Collections (SDD §10.3 étape 11)

- [ ] 36. Implémenter les collections : CRUD (nom, emoji/couleur, couverture), réordonnancement `position` fractionnaire, appartenance multiple (id UUID v5, ré-ajout idempotent), appui long / sélection multiple, collections intelligentes (`smart_filter`, préréglages). Tests use cases + Compose.
      **Audit N1 (2026-12-09) : Fait : collections, recettes dedans, création depuis une étiquette (S32), livre PDF (S21). Manque réel : « Ajouter à une collection » depuis la fiche d'une recette → N13. Ordre des collections, couleur ou couverture choisie, collections intelligentes : non faits, à décider → P19.**
      Design : §11.4. Exigences : Ex. 25.1 à 25.11.
      Files: `app/.../collections/*.kt`, `shared/.../domain/usecase/collection/*.kt`, `shared/.../data/repository/CollectionRepositoryImpl.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État (2026-11-04) :** Partiel. Fait : onglet Collections (grille, création nom + emoji), écran d'une collection (recettes, ajout/retrait via une feuille de sélection, renommage, suppression sans toucher aux recettes), use cases `CreateCollection`/`RenameCollection`/`DeleteCollection`/`ObserveCollectionMemberships`. Tests `CollectionSummaryTest`. Reste : réordonnancement, appui long / sélection multiple, couverture, couleur, collections intelligentes, « Ajouter à une collection » depuis la fiche recette.

## Bloc 12 — Fiche recette et mode cuisine (SDD §10.3 étape 12)

- [ ] 37. Implémenter la fiche recette téléphone : image, infos, ingrédients par groupe, étapes, source cliquable (`CustomTabsIntent`), notes, historique, ajustement des portions + bascule unités (`QuantityFormatter`), édition complète (`origin` inchangé), création manuelle (`origin = CREATED`), partage texte/PDF (`TextExporter`, `PdfExporter`). Tests Compose + exporters.
      **Audit N1 (2026-12-09) : Fait : image, édition, favori, suppression (S1), « réalisée N fois », portions et arrondi au ½ (50), minuteurs d'étape (S20). Manque réel : partage en texte, source cliquable (seul le nom s'affiche) → N12 ; notes personnelles et note sur 5 (logique faite, aucun écran) → N14 ; quantités toujours métriques (préférence `unitSystem` jamais réglable) → N16 ; PDF d'une seule recette (le livre d'une collection existe) → N20.**
      Design : §11.5, §10.5. Exigences : Ex. 26, Ex. 27.1, Ex. 28.1, Ex. 28.5.
      Files: `app/.../recipe/*.kt`, `app/.../editor/*.kt`, `app/.../export/{TextExporter,PdfExporter}.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État (2026-11-04) :** Partiel. Fait : fiche (onglets ingrédients/étapes, ingrédients cochables), ajustement des portions avec quantités recalculées, création manuelle (`origin = CREATED`), `EditRecipe`. Reste : image (Coil), bascule d'unités, édition dans l'UI, source cliquable, notes, historique, favori, partage texte/PDF, suppression d'une recette. Fait le 2026-11-04 : éditeur commun à la création et à la modification (`RecipeEditorScreen`, bouton « Modifier » sur la fiche), ingrédients et étapes en listes de lignes (poignée de déplacement, suppression, Entrée ou collage de plusieurs lignes, puces et numéros retirés, sections « Pâte : »), lignes analysées par `QuantityParser` (quantité, unité, nom) et minuteurs détectés dans les étapes ; une ancienne ligne non analysée l'est au prochain enregistrement. Tests `RecipeEditorLogicTest`. Reste aussi : arrondi au ½ des quantités sans unité mises à l'échelle (« 3,8 » œufs), même éditeur sur l'écran de validation d'un import.

- [x] 38. Implémenter le mode cuisine téléphone (`CookingScreen` : une étape par page, `FLAG_KEEP_SCREEN_ON`, ingrédients de l'étape mis en évidence, cases d'ingrédients, `UpdateCookingProgress` anti-rebond 2 s, « Envoyer sur la montre » `StartCookingOnWatch`) et les minuteurs téléphone (`PhoneCookingTimerService` foreground `specialUse`, `PhoneTimerScheduler` AlarmManager, `TimerAlarmReceiver`, `BootReceiver`, canaux de notification). Tests : `TimerStateMachine`, anti-rebond, reprise après boot.
      **Audit N1 (2026-12-09) : fait. Envoi sur la montre fait (W1, W2, S20). Reste mineur : alarme exacte si le processus est tué (le service au premier plan garde le minuteur ; permission « au démarrage » déclarée sans récepteur) → N20.**
      Design : §12.1, §12.2, §11.5 (envoi montre), §16 D-5. Exigences : Ex. 27.2 à 27.9, Ex. 28.2.
      Files: `app/.../cooking/*.kt`, `app/.../timers/*.kt`, `app/src/main/AndroidManifest.xml` (permissions), tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État (2026-11-04) :** Partiel. Fait : mode cuisine en panneau (`CookingPanel`, feuille aux 2/3 de l'écran au-dessus de la fiche, une étape par page avec balayage, segments d'avancement cliquables, ingrédients de l'étape, écran maintenu allumé), `CookingSessionManager` (singleton : recette en cours, étape enregistrée via `UpdateCookingProgress` anti-rebond 2 s, « Reprendre · étape N/M » sur la fiche, même après réinstallation), minuteurs en temps absolu qui continuent en changeant d'étape ou d'écran (plusieurs à la fois, pause, +1 min, arrêt), mini-barre au-dessus de la navigation sur tous les écrans, service au premier plan `KitchenTimerService` (`specialUse`, notification avec décompte système et boutons), alarme de fin (canal `timer_alarm`, son d'alarme + vibration, « +1 min » / « Arrêter »). Tests `CookingClockTest`. Vérifié sur émulateur (minuteur gardé en changeant d'étape et d'onglet, notification, alarme). Reste : envoi sur la montre, alarme exacte `AlarmManager` si le processus est tué, `BootReceiver`.

## Bloc 13 — Liste de courses (SDD §10.3 étape 13)

- [ ] 39. Implémenter la liste de courses téléphone : `GenerateShoppingList` (sélection recettes + portions, `ShoppingListMerger`, `AisleClassifier`), affichage groupé par rayon, cochage (PATCH `is_checked`), ajout/édition/suppression manuels, « déjà dans le placard » (`in_pantry` + `pantry_staples`), plusieurs listes, partage texte. Tests use cases + Compose.
      **Audit N1 (2026-12-09) : Fait : portions (S9), placard (S22), modification d'un article (S12), planning (S14), ordre des rayons (S17), liste partagée du foyer (S28). Manque réel : partage de la liste en texte → N12. Plusieurs listes : non fait, à décider → P19.**
      Design : §11.6. Exigences : Ex. 29.1 à 29.5, Ex. 30.1 à 30.9.
      Files: `app/.../shopping/*.kt`, `shared/.../domain/usecase/shopping/*.kt`, `shared/.../data/repository/ShoppingRepositoryImpl.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État (2026-11-04) :** Partiel. Fait : onglet Courses sur une liste par défaut « Ma liste » (`EnsureShoppingList`), ajout de recettes avec cumul sur les lignes existantes (`AddRecipesToShoppingList`), article manuel classé par rayon, cochage, suppression, « Retirer » les articles cochés, affichage par rayon. Tests `ShoppingUseCasesTest`, `ShoppingGroupingTest`. Reste : choix des portions à l'ajout (portions de la recette utilisées), « déjà dans le placard » / `pantry_staples`, plusieurs listes, partage texte, édition d'un article.
      Rangement IA (2026-11-04) : fonction `tidy-shopping-list` (Gemini via le moteur partagé `_shared/gemini.ts`, une unité du quota IA, remboursée en cas d'échec) qui regroupe doublons et variantes, nettoie les noms (produit à acheter, sans préparation), additionne les quantités et range par rayon ; chaque article d'entrée revient exactement une fois. Côté téléphone : rangement automatique après « Ajouter des recettes » et bouton « Ranger avec l'IA » (`TidyShoppingList`, articles cochés et manuels exclus ; échec = liste inchangée). Tests Deno `tidy.test.ts`, Kotlin `TidyShoppingListTest`. Non essayé sur appareil (la liste de l'émulateur est la vraie liste de l'utilisateur).

## Bloc 14 — Compte, préférences et RGPD (SDD §10.3 étape 14)

- [x] 40. Implémenter l'écran compte/préférences (profil pseudo+avatar, unités, langue via `AppCompatDelegate`, portions, régimes, collections intelligentes, option presse-papiers), l'indicateur de sync + « Synchroniser maintenant », et le RGPD : `GdprExporter` (JSON paginé, images référencées + URL signée 7 j), suppression de compte (`delete-account`, confirmation « SUPPRIMER », `LocalDataWiper`), politique de confidentialité (HTML local fr/en). Tests : export, préférences.
      **Audit N1 (2026-12-09) : fait. Écran Compte complet (pseudo, langue, foyer, régimes, IA, prix, export, suppression du compte, pages légales). Reste mineur : indicateur de sync et « Synchroniser maintenant » → N20.**
      Design : §13.1, §13.2, §7.8. Exigences : Ex. 31.5, Ex. 32, Ex. 33.1 à 33.8, Ex. 65.
      Files: `app/.../account/*.kt`, `app/.../settings/*.kt`, `app/.../sync/*.kt`, `app/.../export/GdprExporter.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : `GdprExporter`, `DeleteAccountCoordinator`, dépôts préférences/profil, HTML de la politique. Reste : écran compte/préférences.

- [x] 41. Écrire l'Edge Function `delete-account` (parcours récursif du Storage `listAll`, suppression par lots, `auth.admin.deleteUser`, idempotence). Tests `deno test` : parcours Storage simulé 3 niveaux > 1000 objets.
      Design : §6.5. Exigences : Ex. 33.3, Ex. 33.4, Ex. 63 (suppression cloud + images).
      Files: `supabase/functions/delete-account/index.ts`, `supabase/functions/delete-account/*_test.ts`
      Verify: `deno test` — test de `delete-account` passe.
      **État :** `deno test` vert (2026-11-03).

## Bloc 15 — Wear OS (SDD §10.3 étape 15)

- [x] 42. Écrire les Edge Functions `create-device-session` et `redeem-device-session` (§6.3, §6.4) : génération du code opaque 60 s (hash SHA-256 stocké), limite de fréquence 3/min 10/h, `redeem_device_link_code` + `generateLink` → `token_hash`, `Cache-Control: no-store`, jamais de code/`token_hash` en log. Tests `deno test` : usage unique, expiration, limite, absence de secret en log.
      Design : §6.3, §6.4, §16 D-2. Exigences : Ex. 8.1 à 8.11, Ex. 38.
      Files: `supabase/functions/create-device-session/index.ts`, `supabase/functions/redeem-device-session/index.ts`, `*_test.ts`
      Verify: `deno test` — tests des deux fonctions passent.
      **État :** `deno test` vert (2026-11-03).

- [x] 43. Implémenter le contrat Data Layer et l'auth montre côté téléphone : `wear.xml` (capacités), `AuthRequestListenerService` + `WatchAuthWorker` + `WatchAuthCoordinator` + `WearMessenger` (`/auth/request`, `/auth/token`, `/auth/logout`, connexion automatique sur `CapabilityClient`), appel `create-device-session`, deep links `smartrecipes://open` et `auth`, écran « Appareils connectés » (liste `device_sessions`, « Déconnecter » → `revoke_device_session` + `/auth/logout`). Tests : `WatchAuthWorker` (non connecté, 429, OK), absence du code en log.
      Design : §9.1, §9.3, §9.5, §4.6. Exigences : Ex. 8.1, Ex. 10.1 à 10.6, Ex. 11.1, Ex. 11.7 à 11.10, Ex. 64.
      Files: `app/.../wearauth/*.kt`, `app/src/main/res/values/wear.xml`, `app/src/main/AndroidManifest.xml` (deep links, service), `app/.../devices/*.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Tests unitaires verts ; non vérifié sur appareil (Edge Functions à déployer, émulateurs appairés).

- [x] 44. Implémenter l'auth montre côté `wear` : `WatchAuthManager` (machine à états §9.2), `WatchAuthListenerService`, `PhoneMessenger`, échange `redeem-device-session` + `verifyOtp`, `register_device_session`, session autonome + renouvellement, écrans d'attente (un par état, bouton « Ouvrir sur le téléphone » via `RemoteActivityHelper`), `LocalDataWiper` montre. Tests : chaque transition §9.2, 3 relances max, timeout 15 s, message non sollicité, `/auth/logout`, `PersonalStateWriter`/`WatchWritePolicy`.
      Design : §9.2, §9.4, §9.5, §3.3. Exigences : Ex. 7, Ex. 9, Ex. 10.7 à 10.9, Ex. 11.3 à 11.6, Ex. 34.7, Ex. 34.8.
      Files: `wear/.../auth/*.kt`, `wear/.../ui/auth/*.kt`, `wear/.../MainActivity.kt`, `wear/.../SmartRecipesWearApp.kt`, tests
      Verify: `./gradlew :wear:assembleDebug :wear:testDebugUnitTest` réussit.
      **État :** Tests unitaires verts ; non vérifié sur appareil. Reste : déconnexion depuis la montre (§9.5 cas C), `last_seen_at` quotidien et contrôle `revoked_at` au pull (avec la tâche 45).

- [ ] 45. Implémenter la sync cloud et les écrans de consultation montre : squelette `wear` (thème Wear M3, `SwipeDismissableNavHost`), accueil (reprise, favoris, récentes, collections, recherche, courses), liste de recettes, fiche compacte (ingrédients cochables), recherche vocale + liste, lecture via dépôts en lecture seule injectés par Hilt. Tests Compose rond/carré (`@WearPreviewDevices`), sémantique TalkBack.
      **Audit N1 (2026-12-09) : Fait (W1) : accueil, liste, fiche, favoris, courses. Manque réel : recherche vocale et collections sur la montre → N18.**
      Design : §12.3 (navigation, fiche, recherche), §3.3 (lecture seule). Exigences : Ex. 71 à 73, Ex. 76 (reprise), Ex. 34.5, Ex. 34.6, Ex. 37.
      Files: `wear/.../ui/{home,recipe,search,collections}/*.kt`, `wear/.../navigation/*.kt`, `wear/.../theme/*.kt`, `wear/.../di/*.kt`, tests
      Verify: `./gradlew :wear:assembleDebug :wear:testDebugUnitTest` réussit.

- [ ] 46. Implémenter le mode cuisine montre et les minuteurs montre : `HorizontalPager` + couronne rotative, `FLAG_KEEP_SCREEN_ON`, mode ambiant (`AmbientLifecycleObserver`), `UpdateCookingProgress`, reprise (`cooking_active`), `WearCookingTimerService` (foreground `specialUse` + `OngoingActivity`), `WearTimerScheduler`, `WearTimerAlarmReceiver`, vibrations, `BootReceiver`. Tests : `TimerStateMachine` montre, reprise, aperçus ambiant.
      **Audit N1 (2026-12-09) : Fait (W1, W2) : mode cuisine, minuteurs, service, vibrations, reprise. Manque réel : mode ambiant, pages à la couronne, `OngoingActivity` → N18.**
      Design : §12.2 (montre), §12.3 (mode cuisine). Exigences : Ex. 74, Ex. 75, Ex. 76, Ex. 77.
      Files: `wear/.../ui/cooking/*.kt`, `wear/.../timers/*.kt`, `wear/.../ui/shopping/*.kt`, `wear/src/main/AndroidManifest.xml` (permissions), tests
      Verify: `./gradlew :wear:assembleDebug :wear:testDebugUnitTest` réussit.

- [x] 47. Implémenter la Tile et la complication montre : `MainTileService` (`SuspendingTileService` Horologist, ProtoLayout M3, lecture Room, puces reprise/courses/favoris, `LaunchAction`, `last_viewed_recipe_id`, `freshnessIntervalMillis`), `TimerComplicationService` (`SHORT_TEXT`/`RANGED_VALUE`, `TimeDifferenceComplicationText`). Mise à jour après pull/minuteur. Tests disponibles + `docs/manual-tests.md`.
      **Audit N1 (2026-12-09) : fait. Fait par S20 (tuile « Cuisine en cours » et complication « Minuteur Faitout »).**
      Design : §12.2 (complication), §12.4. Exigences : Ex. 78, Ex. 79.
      Files: `wear/.../tile/MainTileService.kt`, `wear/.../complication/TimerComplicationService.kt`, `wear/src/main/AndroidManifest.xml`, `docs/manual-tests.md`, tests
      Verify: `./gradlew :wear:assembleDebug check` réussit.

## Bloc 16 — Finalisation

- [ ] 48. Vérification d'intégration finale : `./gradlew assembleDebug check` (ktlint, detekt, Konsist, tous les tests JVM/Robolectric/Compose) + `supabase test db` + `deno test` tous verts. Compléter la liste de contrôle bout-en-bout `docs/manual-tests.md` (connexion auto montre, hors ligne, minuteurs, Tile, scénarios Ex. 7 à 11) et vérifier les budgets de performance (démarrage < 2 s, import < 10 s, Ex. 39).
      **Audit N1 (2026-12-09) : `check` vert à chaque commit. Manque réel : `docs/manual-tests.md` (liste de contrôle avant publication) et mesure des budgets (démarrage, import) → N17.**
      Design : §14, §17. Exigences : Ex. 39, Ex. 40, Ex. 41, Ex. 42, Ex. 43.
      Files: `docs/manual-tests.md`, corrections éventuelles transverses
      Verify: `./gradlew assembleDebug check` && `supabase test db` && `deno test` réussissent intégralement.
      **État :** Partiel (2026-11-03). Fait : `assembleDebug check` vert, `deno test` 23/23, `supabase test db` 36/36. Reste : `docs/manual-tests.md`, budgets de performance.

## Bloc 17 — Évolutions demandées le 2026-11-04

> Mode **IA avancée** (`heavyAiTask`) : réglage qui active les fonctions IA lourdes, ajoutées par-dessus
> l'analyse des imports. Activé par défaut pour l'instant ; il deviendra l'offre payante. Toute l'UI
> suit ce réglage (boutons masqués quand il est désactivé), et les fonctions serveur consomment le
> quota IA comme `parse-recipe`.

- [x] 49. Mode IA avancée : réglage `heavyAiTask` (préférence locale, activée par défaut), interrupteur dans Compte, `AiModeRepository` observable ; les écrans masquent les fonctions IA lourdes quand il est désactivé. Edge Function `recipe-ai` (actions `illustrate`, `ask`, `enrich`, `nutrition`) sur le moteur Gemini partagé, quota consommé et remboursé en cas d'échec. Tests `deno test` par action.
      **Audit N1 (2026-12-09) : fait. `recipe-ai` déployée (v13).**
      Files: `shared/.../domain/ai/*.kt`, `app/.../account/AccountScreen.kt`, `supabase/functions/recipe-ai/*`, tests
      **État (2026-11-04) :** Fait, non vérifié sur appareil. `AiMode` (préférence locale, activée par défaut), interrupteur « IA avancée » dans Compte ; `recipe-ai` (illustrate via les modèles Gemini « image » découverts, ask, enrich, nutrition) + `RecipeAi` / `FunctionsRecipeAi`. `deno test` 8 tests. `recipe-ai` pas encore déployée.

- [x] 50. Affichage des ingrédients : unité non reconnue (« pot », « pots ») gardée avec la quantité (« 3 pots de farine ») au lieu d'être collée au nom ; quantités sans unité mises à l'échelle arrondies au ½ (« 4 œufs », pas « 3,8 »). Étiquettes de régime tirées de l'import conservées. Tests `QuantityFormatter` / mise à l'échelle.
      **Audit N1 (2026-12-09) : fait**
      Files: `shared/.../domain/normalization/*.kt`, `shared/.../data/repository/ImportRepositoryImpl.kt`, `app/.../detail/RecipeDetailScreen.kt`, tests
      **État (2026-11-04) :** Fait. `Ingredient.customUnit` (colonne `unit` en texte libre, anciennes lignes « farine, pots » réparées à la lecture), unités libres reconnues à la saisie (« 3 pots de farine »), accord singulier/pluriel, ½ sous 10, `IngredientText` ; l'éditeur affiche les quantités des recettes importées ; régimes de l'IA conservés. Tests `IngredientDisplayTest`.

- [x] 51. « Partager → SmartRecipes » (complète la tâche 33) : `ShareReceiverActivity` (`ACTION_SEND` texte/lien/image, `ACTION_SEND_MULTIPLE` images), routage `ShareRouter`, cuisson lancée directement sans ouvrir l'application (confirmation brève puis retour à l'application d'origine), écran de connexion si nécessaire. Tests : routage.
      **Audit N1 (2026-12-09) : fait**
      Files: `app/.../share/ShareReceiverActivity.kt`, `AndroidManifest.xml`, tests
      **État (2026-11-04) :** Fait, non vérifié sur appareil. Carte « La recette est en cuisson » puis retour automatique à l'application d'origine. Tests `ShareIntentsTest`.

- [x] 52. Photos des recettes : `RecipeImageRepository` (envoi WebP dans le bucket privé `recipe-images/{uid}/{recipeId}.webp` + miniature, téléchargement authentifié avec cache disque et mémoire), photo d'une recette depuis l'appareil photo ou la galerie (fiche et éditeur), image de la page pour un import de lien, couverture choisie parmi les images d'un import photo. Cartes de la bibliothèque et fiche avec l'image. En mode IA avancée : illustration générée par Gemini (dessin simple, façon logo, selon la recette) pour une recette sans photo, à la demande et après un import. Tests : chemins, redimensionnement.
      **Audit N1 (2026-12-09) : fait. Reste mineur : photo depuis l'éditeur (elle se choisit sur la fiche) → N20.**
      Files: `shared/.../data/image/*.kt`, `app/.../ui/components/RecipeImage.kt`, `app/.../detail/*`, `app/.../library/*`, tests
      **État (2026-11-04) :** Fait, non vérifié sur appareil. `RecipePhotos` (WebP 1600 px + miniature 480 px, `{uid}/{recipeId}/…`), `RecipeImageLoader` (mémoire + disque, téléchargement authentifié), photo de la fiche (appareil photo, galerie, illustration IA, retrait), image de la page pour un import de lien, illustration automatique après un import sans photo (IA avancée). Pas encore dans l'éditeur.

- [x] 53. Bibliothèque et « Mon frigo » (complète la tâche 34) : recherche plein texte (FTS Room : titre, ingrédients, tags), filtres combinés (favoris, temps, difficulté, régimes, étiquettes, réalisées), tris, grille ou liste ; écran « Mon frigo » (ingrédients saisis en puces, recettes classées par ingrédients manquants, liste des manquants, « ajouter les manquants aux courses »). Tests use cases.
      **Audit N1 (2026-12-09) : fait**
      Files: `app/.../library/*`, `app/.../fridge/*`, `shared/.../domain/usecase/library/*.kt`, tests
      **État (2026-11-04) :** Fait, non vérifié sur appareil. Filtres = étiquettes des recettes (plus de filtres codés en dur) : Gemini pose 4 à 10 étiquettes à la cuisson avec un vocabulaire commun (`_shared/tags.ts` : type de plat, ingrédient principal, régimes, « rapide », cuisine, occasion, technique) et reprend les étiquettes déjà employées (`known_tags`) ; « rapide » et régimes déduits sans IA ; recettes lues en JSON-LD étiquetées aussi. Puces d'étiquettes combinables, feuille « Étiquettes et tri », étiquetage des anciennes recettes (IA avancée), recherche multi-mots, grille ou liste, favori sur la fiche ; étiquettes modifiables dans l'éditeur. « Mon frigo » : puces gardées, suggestions, manquants ajoutés aux courses. Tests `LibraryFilteringTest`, `deno test` étiquettes. FTS Room non utilisé (recherche locale suffisante). `parse-recipe` à redéployer.
      Ajout (2026-11-04, IA avancée) : photo du frigo ou des placards (appareil photo ou jusqu'à 4 photos de la galerie) → `recipe-ai` « pantry » (Gemini vision) remplit la liste ; aliments douteux en orange, chaque puce se corrige ou se retire. Si aucune recette ne convient (au plus 2 manquants et 60 % des ingrédients), « Inventer » : `recipe-ai` « generate » crée une recette (format ParsedRecipe, étiquettes du vocabulaire) qui cuit en arrière-plan (`CookingSource.GENERATED`) et arrive dans la bibliothèque. Tests `deno test` (4), `GeneratedRecipeInputTest`.

- [x] 54. Planning de la semaine : 7 jours, une ou plusieurs recettes par jour avec le nombre de personnes, « Créer la liste de courses » (fusion `GenerateShoppingList` puis rangement IA si disponible). Plan stocké sur l'appareil. Tests : construction de la liste.
      **Audit N1 (2026-12-09) : fait**
      Files: `app/.../planning/*`, `shared/.../domain/usecase/planning/*.kt`, tests
      **État (2026-11-04) :** Fait, non vérifié sur appareil. Bouton calendrier dans Courses, semaine lundi–dimanche, personnes par repas, liste créée puis rangée par l'IA. Tests `WeekPlanTest`.

- [x] 55. Fonctions IA lourdes (mode IA avancée) : assistant dans le mode cuisine (« Je n'ai pas de beurre ? », question libre sur l'étape en cours, réponse courte), estimation nutritionnelle par personne sur la fiche, étiquettes et régimes proposés pour une recette créée à la main. Tests : contrats `recipe-ai`.
      **Audit N1 (2026-12-09) : fait. `recipe-ai` déployée.**
      Files: `app/.../cooking/CookingAssistant*.kt`, `app/.../detail/*`, `supabase/functions/recipe-ai/*`, tests
      **État (2026-11-04) :** Fait, non vérifié sur appareil. Assistant dans le panneau de cuisine (questions proposées, réponse courte), carte IA avancée de la fiche (nutrition par personne, étiquettes). Dépend du déploiement de `recipe-ai`.

- [x] 56. Cuisine sur la montre (avance la tâche 46) : le téléphone publie la recette en cours (étape, texte, minuteurs en temps absolu) par la Data Layer ; la montre affiche l'étape et les minuteurs avec décompte, étape précédente/suivante, pause/+1 min/arrêt renvoyés au téléphone ; s'ouvre quand la cuisine commence. Tests : sérialisation du contrat.
      **Audit N1 (2026-12-09) : fait. Remplacé et étendu par W1 (`KitchenEngine`).**
      Files: `shared/.../wearcooking/*.kt`, `app/.../wear/WearCookingPublisher.kt`, `wear/.../cooking/*.kt`, tests
      **État (2026-11-04) :** Fait, compilé et testé (contrat, correspondance), non vérifié sur montre. Le téléphone publie `/cooking/state` à chaque changement ; la montre affiche l'écran cuisine dès qu'une recette cuit (à l'ouverture de l'application : pas de lancement automatique). Tests `WearCookingCodecTest`, `WearCookingMapperTest`.

## Bloc 18 — Communauté (conception : `community.md`)

> Recettes publiques en **copie** de la recette privée, vérifiées par l'IA **et** 3 relecteurs avant
> d'être montrées ; les non vérifiées seulement sur recherche explicite. Plats regroupés en familles
> (une carte par plat, variantes accessibles depuis la recette officielle ou depuis une recette
> privée). Limite de publication selon la confiance (5 par semaine → 30 par jour). Tout est gratuit.

- [x] C1. Schéma, règles et fonctions de base : `profiles.role` / `trust`, `community_config` (paliers, seuils, relecteurs), familles, variantes, versions, avis, étoiles, signalements, événements ; RLS (lecture seule, aucune écriture directe) ; fonctions `community_submit_version` (rôle service), `community_review`, `community_rate`, `community_report`, `community_save`, `community_record`, limites (`community_my_quota`), éligibilité des relecteurs, familles proches d'un titre, masquage administrateur. Tests pgTAP.
      **Audit N1 (2026-12-09) : fait. En production.**
      Files: `supabase/migrations/20261104000001_community.sql`, `supabase/tests/community.test.sql`
      Verify: `supabase db reset --local` puis `supabase test db`.
      **État (2026-11-04) :** Fait en local : migration appliquée, `supabase test db` 74/74 (dont 38 nouveaux : publication, limites par palier, revue IA, avis pondérés et administrateur, éligibilité, étoiles après ajout ou cuisine, signalements, visibilité, compte supprimé, pseudo). Appliqué en production le 2026-11-04 (8 tables sous RLS, 17 fonctions, configuration) ; compte du propriétaire passé administrateur.

- [x] C2. Edge Function `community-publish` : lit la recette privée, contrôle la limite, revue IA (qualité, contenu complet, droits) et rattachement à une famille (`community_family_candidates` puis Gemini), copie de la photo dans le bucket public `community-images`, appel de `community_submit_version`. Tests `deno test`.
      **Audit N1 (2026-12-09) : fait. En production.**
      Files: `supabase/functions/community-publish/*`, `supabase/functions/_shared/errors.ts`, `supabase/migrations/20261104000002_community_publish.sql`, `supabase/tests/community_publish.test.sql`
      **État (2026-11-04) :** Fait en local. Entrée `{recipe_id, forked_from_variant_id?, updated_at?}`. Contrôles avant l'IA : pseudo (`PSEUDO_REQUIRED`), recette de l'utilisateur (`NOT_FOUND`), copie serveur à jour (`NOT_SYNCED`), 3 ingrédients et 2 étapes (`CONTENT_INCOMPLETE`), limite (`PUBLISH_LIMIT` + `retry_after_s`). Un appel Gemini : score, raisons pour l'auteur, plat (choisi parmi les titres proches, ou nouveau nom générique, réutilisé s'il existe déjà), étiquettes publiques du vocabulaire (les étiquettes personnelles ne sont pas publiées) ; pas de quota IA personnel. Photo + miniature copiées dans `community-images/v/{uuid}` (jamais le fichier d'un autre, seulement si la revue passe, nettoyées si la soumission échoue). Migration : bucket public, `next_at` dans la limite, statut `SUPERSEDED`. `deno test` 10 nouveaux (79 au total), `supabase test db` 84/84, essai bout-en-bout sur la pile locale (Gemini simulé) 14/14. Déployé en production le 2026-11-04 (migration appliquée : bucket public, `SUPERSEDED`, `next_at` ; fonction démarrée, répond `UNAUTHORIZED` sans session). Revue IA pas encore essayée avec Gemini réel (au premier « Publier », C3) ; l'app doit synchroniser la recette avant d'appeler.

- [x] C3. App : pseudo public, « Publier » sur la fiche, statut de la publication, publications restantes, « Variantes » depuis une recette privée.
      **Audit N1 (2026-12-09) : fait. Migration et fonctions en production.**
      Files: `supabase/migrations/20261104000003_community_app.sql`, `supabase/tests/community_app.test.sql`, `shared/.../domain/community/*`, `shared/.../data/community/*`, `shared/.../di/CommunityModule.kt`, `app/.../community/{CommunityMessages,PseudoDialog}.kt`, `app/.../detail/RecipeCommunity.kt`, `app/.../account/AccountScreen.kt`
      **État (2026-11-05) :** Fait, testé en local, non déployé. RPC `community_set_pseudo` (format, mots réservés, unicité sans casse, horloge du téléphone en avance tolérée), `community_my_publication`, `community_recipe_variants`. Réglages : « Pseudo public ». Fiche : carte « Communauté » (statut, avis 1/3, remarques de l'IA, publications restantes ou date de la prochaine, « Publier » / « Mettre à jour la version publique » / « Renvoyer », « Variantes ») ; premier « Publier » : pseudo + règles ; les modifications en attente sont envoyées avant la publication. Le serveur garde la date de modification de la recette publiée (`source_updated_at`) pour savoir si elle a changé.

- [x] C4. App : onglet Communauté — Rechercher (barre, filtres, ~30 catégories, « non vérifiées » sur demande), fiche publique, ajouter à mes recettes, noter (après ajout ou cuisine), signaler, variantes. RPC `community_search`, `community_variants`.
      **Audit N1 (2026-12-09) : fait. En production.**
      Files: `supabase/migrations/20261104000004_community_browse.sql`, `supabase/tests/community_browse.test.sql`, `app/.../community/{CommunityScreen,PublicRecipeScreen,PublicContentItems,CommunityCards,CommunitySaver,CommunityViewModels}.kt`, `app/.../photos/RecipeImageLoader.kt`, `app/.../ui/navigation/Navigation.kt`
      **État (2026-11-05) :** Fait, testé en local, non déployé. Recherche plein texte des versions (titre, étiquettes, ingrédients, description ; préfixes, sans accents), filtres (étiquette, 30 min, facile, ★ 4+, non vérifiées), une carte par plat ; accueil : les 30 catégories (configuration serveur) non vides. Fiche publique (photo publique, plat et variantes, auteur, étoiles, badges, source) ; « Ajouter à mes recettes » = copie `FORKED` « D'après @pseudo » + photo recopiée + lien serveur (`community_saves`) : la copie retrouve ses variantes et, republiée, rejoint le plat d'origine ; note après l'ajout ; signalement (5 raisons + précisions). Onglet « Communauté » entre Courses et Réglages.

- [x] C5. App : Découvrir (pour vous d'après mes étiquettes, populaires du jour et de la semaine, nouveautés) et « À vérifier ». RPC `community_discover`.
      **Audit N1 (2026-12-09) : fait. En production.**
      Files: même migration et écrans que C4, `app/.../community/ReviewScreen.kt`
      **État (2026-11-05) :** Fait, testé en local, non déployé. Pour vous (6 étiquettes les plus présentes dans ma bibliothèque, hors mes plats et ceux déjà ajoutés), populaires aujourd'hui / cette semaine, nouvelles vérifiées. « À vérifier » (si éligible, avec le nombre en attente) : une recette à la fois sans l'auteur, « Oui, cohérente » / « Non » + raisons / « Passer ».

- [x] C6. Tâche planifiée (horaire) : popularité, scores, variante officielle (avec marge), confiance des utilisateurs ; écran administrateur (signalements, masquage).
      **Audit N1 (2026-12-09) : fait. En production (tâche horaire active).**
      Files: `supabase/migrations/20261104000005_community_scores.sql`, `app/.../community/AdminScreen.kt`
      **État (2026-11-05) :** Fait, testé en local, non déployé. `community_refresh_scores` toutes les heures (pg_cron, :07) : popularité (vue 1, ajout 5, cuisine 8, note 3), score (IA, étoiles bayésiennes, approbations, confiance de l'auteur, signalements), variante officielle changée seulement au-delà de 0,05 d'écart, confiance 0,05–0,95 (départ 0,3, éléments plafonnés). Administration (Réglages, administrateur seulement) : signalements et recettes masquées, masquer / rétablir, changer de plat. Tests : `supabase test db` 127/127 (30 nouveaux pour C4–C6), essai bout-en-bout local avec de vrais comptes de test et les paramètres exacts de l'app 27/27, `./gradlew assembleDebug check` vert (tests `CommunityDtosTest`, `CommunityBrowseDtosTest`, `CommunityMessagesTest`). Déployé en production le 2026-11-05 (migrations 3 à 5, `community-publish` ; 15 fonctions, 30 catégories, tâche horaire exécutée avec succès à 10 h 07 UTC). Premier essai sur téléphone : « ça a l'air de marcher ».

## Bloc 19 — Sélection, suppression et partage privé par fichier (demandé le 2026-11-05)

- [x] S1. Bibliothèque : appui long (ou « Sélectionner ») → mode sélection (cases sur les vignettes, « Tout », retour pour quitter) ; actions **Supprimer** (confirmation ; recettes et photos, sur tous les appareils ; ce qui est publié reste dans la Communauté), **Publier** (pseudo et règles d'abord, une recette après l'autre, les recettes déjà publiées sans changement sont sautées, arrêt possible, bilan par recette ; la limite de publication arrête la suite), **Exporter**. Fiche recette : menu « ⋮ » avec « Exporter (partage privé) » et « Supprimer ».
      **Audit N1 (2026-12-09) : fait**
      Files: `app/.../library/{LibraryScreen,LibraryActions,LibrarySelection,LibraryFiltersSheet}.kt`, `app/.../files/RecipeFileActions.kt`, `app/.../detail/RecipeDetailScreen.kt`, `app/.../photos/{RecipePhotos,RecipeImageLoader}.kt`
      **État (2026-11-05) :** Fait, essayé sur émulateur contre la pile locale : sélection (appui long, « Sélectionner », « Tout »), suppression d'une et de plusieurs recettes (confirmation, message, tombstone reçu par le serveur), menu « ⋮ » de la fiche, publication (pseudo et règles, progression, bilan ; la publication elle-même n'a pas été essayée en local, sans fonctions ni Gemini). L'onglet « Communauté » tient sur une ligne.

- [x] S2. Fichier de recettes `.smartrecipes` : archive ZIP avec `recipes.json` (`format: "smartrecipes/recipes"`, `version: 1`, contenu des recettes sans identifiants, propriétaire ni historique) et les photos (`photos/n.webp`). Export : feuille « Partager… » (messagerie, e-mail, Drive) ou « Enregistrer sur le téléphone ». Import : Importer → « Fichier de recettes », ou « Ouvrir avec / Partager → SmartRecipes » depuis une autre application ; aperçu des recettes à cocher (celles déjà présentes, même titre et mêmes ingrédients, sont décochées), puis ajout en recettes privées `IMPORTED` (photos envoyées ensuite en arrière-plan). Lecture bornée (taille du fichier, des photos, nombre de recettes) et champs nettoyés selon les contraintes de la base.
      **Audit N1 (2026-12-09) : fait**
      Files: `shared/.../data/export/RecipeArchive.kt`, `shared/src/test/.../RecipeArchiveTest.kt`, `app/.../files/{RecipeFiles,ExportSheet,RecipeFileScreen}.kt`, `app/.../importing/{ImportScreen,ImportViewModel,ShareRouter}.kt`, `app/.../share/ShareReceiverActivity.kt`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/import_paths.xml`
      **État (2026-11-05) :** Fait. Tests : `RecipeArchiveTest` (8 : aller-retour avec photo, nouveaux identifiants, fichiers refusés, version plus récente, photo trop lourde, champs nettoyés, empreinte, nom de fichier), `ShareIntentsTest` (fichier partagé ou ouvert). Essayé sur émulateur : export de 2 recettes et d'une recette avec photo (`photos/1.webp` dans l'archive), enregistrement dans Téléchargements sous le nom `.smartrecipes`, import par le sélecteur et par « Ouvrir avec » (aperçu, recettes déjà présentes décochées, recette importée `IMPORTED` et sa photo reçues par le serveur), fichier invalide refusé avec un message clair. Pas encore essayé : la feuille « Partager… » vers une vraie messagerie, sur téléphone.
- [x] S3. Pas de limite IA pour l'administrateur : `consume_ai_quota` compte ses appels mais ne le bloque ni par la limite quotidienne ni par le garde-fou global (`supabase/migrations/20261105000001_admin_ai_quota.sql`, `supabase/tests/ai_quota_admin.test.sql`, 5 tests). Déployé en production le 2026-11-05.
- [x] S4. Cuisson par l'IA quand l'application passe en arrière-plan (signalé le 2026-11-05 : « Cuisson ratée » et recette en double).
      Causes :
      - supabase-kt remettait la session « en chargement » dès la sortie de l'application, donc l'analyse partait sans utilisateur (`Unauthorized`, « Veuillez vous reconnecter ») ;
      - un échec après l'enregistrement (photo de la page, illustration, notification) rendait « ratée » une recette déjà enregistrée, et « Relancer la cuisson » la créait une seconde fois.

      Corrections :
      - `enableLifecycleCallbacks = false` (`SupabaseClientFactory`) ;
      - `CookingRun` : tâche déjà terminée non refaite, recette enregistrée sous l'identifiant de la tâche (une relance l'écrase), seules l'analyse et l'enregistrement peuvent échouer, coupure réseau retentée 4 fois ;
      - tâche WorkManager accélérée (processus gardé actif hors de l'application).

      Tests : `CookingRunTest` (6). Reproduit puis vérifié sur émulateur : retour à l'accueil pendant la cuisson, recette prête, notification, une seule recette sur le serveur.
- [x] S5. Écran Importer, clavier ouvert : l'écran ne glisse plus (`windowSoftInputMode="adjustResize"`) et les sources s'effacent pendant la saisie ; le champ et « Lancer la cuisson » restent au-dessus du clavier (vérifié sur émulateur).
- [x] S6. Campagne d'essais de résistance et d'interface (2026-11-05), sur émulateur contre la pile locale.
      Outils :
      - faux Gemini qui suit les schémas JSON et sait simuler lenteur, erreurs 500 et 429, réponse illisible ;
      - `GEMINI_BASE_URL` pour les fonctions locales ;
      - pilote d'interface et parcours d'utilisateur (`tools/resilience`).

      Essayé : connexion, éditeur, fiche (portions, favori, étapes), mode cuisine et minuteur, rotation, courses, export de 314 recettes, hors ligne (création, cuisson par analyse locale, synchronisation au retour), tour de tous les écrans hors ligne, arrêt du processus (éditeur, cuisson), IA en panne, Doze, conflit entre deux appareils (la modification la plus récente gagne), 3 000 gestes au hasard (monkey), 300 recettes de plus.

      Corrigé :
      - plantage à l'ouverture d'une fiche hors ligne (`async` dans `RecipeCommunityViewModel.refresh`) ;
      - saisie de l'éditeur perdue au retour arrière (confirmation) et à l'arrêt du processus (`EditorDraftStore`) ;
      - recette jamais synchronisée si un champ dépassait les bornes de la base (`RecipeBounds`, titre limité à 200) ;
      - import limité à 200 recettes d'un fichier qui en contenait 314 (limite commune de 1 000, refus plutôt que troncature, miniatures au-delà de 20 recettes) ;
      - « 2 gousse » et « 0 gousse » (accord, ¼ au minimum) ;
      - panneau de cuisine presque vide en paysage ;
      - bouton « Importer » sans libellé pour TalkBack ;
      - article de courses « 2 citrons » non découpé.

      Tests : `QuantityFormatterTest`, `ShoppingUseCasesTest`, `EditorDraftStoreTest`, `RecipeBoundsTest`, `RecipeArchiveTest`.

      Pas encore couvert par les parcours : publication et vérification dans la Communauté, montre, session expirée.
      Outil d'essai (S1, S2) : propriétés Gradle `-PSUPABASE_URL` / `-PSUPABASE_ANON_KEY`, HTTP vers `localhost` en débogage seulement, `http://` gardé par `SupabaseClientFactory.normalizeUrl` ; `seed.sql` corrigé (jetons GoTrue à `''`, sinon connexion impossible).

## Bloc 20 — « Mon frigo » suit le compte (demandé le 2026-11-05)

- [x] F1. « Mon frigo » enregistré dans le compte : effacé du téléphone à la déconnexion, retrouvé à la connexion suivante (y compris sur un autre appareil).
      **Audit N1 (2026-12-09) : fait. Migration `fridge_items` en production.**
      Files: `supabase/migrations/20261105000002_fridge_items.sql`, `supabase/tests/fridge_items.test.sql`, `shared/.../data/repository/AccountRepositories.kt`, `shared/.../data/local/SmartRecipesDatabase.kt`, `app/.../fridge/*`, `app/.../auth/AuthRepositoryImpl.kt`, tests
      **État (2026-11-05) :** Fait, compilé et testé (JVM), non vérifié sur appareil ; migration NON déployée et test pgTAP non lancé (pas de Docker sur ce PC).
      - Colonne `user_preferences.fridge_items` (200 aliments au plus), distincte de `pantry_staples` qui retire des produits des listes de courses.
      - Room version 2 (`MIGRATION_1_2`, colonne `fridge_items`) ; `PreferencesRepository.updateFridge` lit et écrit dans la même transaction ; chaque UPSERT reprend les valeurs de la ligne locale qu'il ne change pas (la file ne garde que le dernier UPSERT d'une ligne).
      - Déconnexion : l'ancienne liste du téléphone est versée dans le compte, push borné à 5 s, puis `clearLocalCopy()` (ligne locale supprimée, curseur `user_preferences` remis à zéro pour que le pull suivant la relise).
      - Ordre de mise en production : la migration AVANT l'application (l'application lit `fridge_items` ; sans la colonne, le pull des préférences échoue).
      Tests : `PreferencesFridgeRoomTest`, `DatabaseMigrationTest`, `FridgeEntriesTest`, `fridge_items.test.sql`.

## Bloc 21 — Montre autonome et cuisine partagée (demandé le 2026-11-06)

- [x] W1. La montre fonctionne sans l'application téléphone (recettes, favoris, courses, cuisine) et partage en direct avec le téléphone la recette en cours, l'étape et les minuteurs. Avance les tâches 45 et 46.
      **Audit N1 (2026-12-09) : fait. Échange en direct montre-téléphone à vérifier avec les deux appareils.**
      Files: `shared/.../kitchen/*` (`KitchenEngine`, `KitchenTimers`, `KitchenSync`, `KitchenDataLayerBridge`), `shared/.../data/sync/SyncTable.kt` (`PulledTables`), `shared/.../data/local/dao/RecipeDao.kt`, `app/.../cooking/CookingSessionManager.kt`, `app/.../wear/PhoneKitchenSync.kt`, `wear/.../{cooking,sync,ui}/*`, `wear/.../MainActivity.kt`, manifestes, tests
      **État (2026-11-06) :** Fait ; montre vérifiée sur une Pixel Watch 4 (sync autonome de 48 recettes, fiche, cuisine, minuteur et service, reprise après redémarrage, courses). Échange en direct avec le téléphone non vérifié sur appareils (nouvelle application téléphone à installer, qui demande d'abord la migration F1).
      - Moteur de cuisine commun téléphone/montre (`KitchenEngine`) : chaque changement porte une révision (ms) ; chaque appareil publie son état dans la Data Layer (`/kitchen/state`, un élément par appareil) et adopte celui de l'autre s'il est plus récent (le dernier geste gagne, pas d'écho, état de plus de 12 h ignoré). Remplace `/cooking/state` + `/cooking/command` (téléphone maître).
      - Sans l'autre appareil : chacun cuisine seul ; l'étape reste partagée par `user_recipe_state` (carte « Reprendre » à l'accueil de la montre).
      - Montre : sync Supabase propre (au lancement, au retour au premier plan, push dès qu'une écriture est en file) ; tables tirées limitées à recettes, collections, courses, états et `cook_events` (pas `user_preferences`).
      - Écrans : accueil (en cours / reprendre, mes recettes, favoris, réalisées récemment, courses), liste, fiche compacte (favori, ingrédients cochables, étapes, « Cuisiner »), mode cuisine (écran allumé, minuteur d'étape, préc./suiv., terminer), liste de courses cochable. Navigation par pile + balayage retour.
      - Minuteurs montre : service de premier plan `specialUse`, vibration toutes les 5 s pendant 60 s au plus, notification de fin (autorisation demandée après la connexion).
      - Correctif commun : `RecipeDao.observeAll/observeById` suivent aussi `ingredients` et `steps` (au premier sync, la fiche restait vide).
      - Reste : recherche vocale, collections, mode ambiant, couronne en pagination, Tile et complication (tâches 45 à 47).
      Tests : `KitchenEngineSyncTest`.
- [x] W2. Montre : démarrage rapide, cuisine lancée sur le téléphone, minuteurs lisibles (demandé le 2026-11-07).
      **Audit N1 (2026-12-09) : fait**
      Files: `wear/build.gradle.kts`, `wear/.../SmartRecipesWearApp.kt`, `wear/.../MainActivity.kt`, `wear/.../cooking/{WatchCookingNotifier,WatchCookingScreen}.kt`, manifeste montre
      **État (2026-11-07) :** Fait ; démarrage et notification vérifiés sur la Pixel Watch 4, réception d'une recette lancée sur le téléphone non encore vérifiée (application téléphone à mettre à jour).
      - Démarrage : 8 s → 0,8–1,3 s (build `localRelease`). `kotlin-reflect` (tiré par postgrest-kt) retiré de la montre : il faisait passer chaque `typeOf` de Ktor par la réflexion complète (~3,5 s). Client Supabase et clé Tink construits hors du thread principal, dès le démarrage du processus.
      - Build `localRelease` : release (non débogable) signée avec la clé de debug, installable par-dessus le build debug.
      - Recette lancée sur le téléphone, application montre fermée : notification « Cuisine en cours » (titre, étape, texte de l'étape), mise à jour à chaque étape sans nouvelle alerte ; montre en veille : ouverture directe du mode cuisine (intention plein écran).
      - Minuteurs : carte avec anneau de progression, grand décompte, boutons icônes (pause, +1 min, arrêt), rouge une fois terminé.
- [x] I1. Image d'une recette au choix : dessin de l'IA ou photo libre de droits (demandé le 2026-11-07).
      **Audit N1 (2026-12-09) : fait. `recipe-ai` (keywords) déployée.**
      Files: `app/.../photos/{FreeImages,CoverChoice,RecipePhotos}.kt`, `app/.../detail/{FreeImagePicker,RecipeExtras,RecipeDetailScreen,RecipeDetailViewModel}.kt`, `app/.../account/{AccountScreen,CoverSetting}.kt`, `app/.../kitchen/Kitchen.kt`, tests
      **État (2026-11-07) :** Fait, tests et `check` verts ; non vérifié sur le téléphone.
      - Photos uniquement CC0 ou domaine public (Openverse, sans clé d'API, 20 résultats par page au plus en anonyme). Seuls les mots de recherche partent vers Openverse.
      - Titre français traduit en mots anglais (dictionnaire culinaire, expressions comme « pommes de terre »), puis requête raccourcie jusqu'à trouver des images ; recherche modifiable.
      - Fiche : « Photo libre de droits » dans la feuille Photo et en raccourci sur une recette sans image (à côté de « Illustrer ») ; grille, puis confirmation avec auteur et licence.
      - Compte › Recettes : image d'office des imports sans photo, « Photo libre de droits » (par défaut, coût de l'IA) ou « Dessin IA » (repli sur le dessin si rien n'est trouvé, en IA avancée).
      - Mots-clés (2026-11-07, après retour : « traduction catastrophique ») : `recipe-ai` action `keywords` (Gemini, d'après le titre et les ingrédients, sens du plat et non mot à mot) ; dictionnaire local seulement en repli (hors ligne, quota). La grille fusionne la requête précise et la générale (jusqu'à 40 photos) ; « Plus de photos » charge la page suivante ; une recherche saisie en français passe aussi par le dictionnaire. Déploiement de `recipe-ai` à faire (accord du propriétaire).
      Tests : `FoodQueryTest`, `recipe-ai.test.ts` (keywords).
- [x] L1. Application en anglais et en français, prête pour d'autres langues (demandé le 2026-11-07).
      **Audit N1 (2026-12-09) : fait. Reste mineur : analyse locale de secours pensée pour le français, langue de la montre non suivie → N20.**
      Files: `shared/.../i18n/{AppLanguage,UiText,ContentDefaults}.kt`, `res/values*/strings_*.xml` (shared, app, wear), `res/xml/locales_config.xml`, `app/.../account/LanguageSetting.kt`, tous les écrans
      **État (2026-11-07) :** Fait, `check` vert ; non vérifié sur appareils.
      - Anglais dans `values/` (repli de toute langue non traduite), français dans `values-fr/` ; un fichier par domaine (`strings_detail.xml`, `strings_community.xml`…). ~1 000 textes extraits (téléphone, montre, module partagé), pluriels en `<plurals>`, dates et heures au format de la langue.
      - Messages produits hors de l'écran (ViewModel, worker, logique partagée) : `UiText` (ressource + arguments), résolu à l'affichage dans la langue courante.
      - Langue choisie dans Réglages › Langue (langue du téléphone, English, Français) : langue par application d'Android 13+ (aussi dans Paramètres › Langues des applications), `attachBaseContext` avant.
      - Contenu demandé au serveur (recettes analysées ou inventées, réponses de l'IA, étiquettes, rangement des courses) dans la langue de l'application (`AppLocale.contentLanguage`) ; quantités et unités aussi (« 1.5 kg », « 2 tbsp », « of flour »). Textes enregistrés (« Sans titre », « Ma liste »…) : `ContentDefaults`.
      - Ajouter une langue : voir l'en-tête de `AppLanguage` (entrée, `values-xx/`, `locales_config.xml`, `locale` acceptés côté serveur).
      - Reste : la montre suit sa propre langue système (pas de synchronisation du choix du téléphone) ; l'analyse locale de secours (`LocalRecipeTextParser`) reste pensée pour le français.
      Tests : `CommunityMessagesTest` (fr/en, Robolectric), `QuantityFormatterTest` (anglais).

## Bloc 22 — Coût de l'IA, sans compte, application légère (demandé le 2026-11-07)

- [x] C1. Coût de l'IA mesuré et réduit ; DeepSeek possible pour les tâches texte.
      **Audit N1 (2026-12-09) : fait. En production.**
      Files: `supabase/functions/_shared/{ai,usage,deepseek,gemini,gemini-image}.ts`, `supabase/migrations/20261107000001_ai_cost.sql`, tous les appelants de l'IA
      **État (2026-11-07) :** Code fait ; tests Deno verts (88) ; migration et fonctions déployées en production le 2026-11-07.
      - Chaque appel passe par `callAiJson` : niveau `light` (Flash-Lite) pour étiquettes, questions, enrichissement, nutrition, mots-clés, courses, dessin SVG ; `standard` (Flash) pour l'analyse, l'invention, le frigo, la relecture Communauté. Modèles découverts plus récents (plus chers) en dernier recours.
      - Jetons et coût estimé enregistrés dans `ai_usage` (vue `ai_cost_per_user_month`, purge planifiée) ; illustrations IA limitées à `AI_DAILY_IMAGE_LIMIT` (3/jour, SVG au-delà).
      - DeepSeek (`deepseek-v4-flash`) inactif tant que le propriétaire n'a pas ajouté `DEEPSEEK_API_KEY` ; repli ou choix via `AI_TEXT_PROVIDER`.
      - Estimation : ~0,12 $/mois pour un utilisateur occasionnel, ~0,45–0,50 $ pour un régulier ; les illustrations font ~2/3 du coût.
- [x] G1. Application utilisable sans compte (invité).
      **Audit N1 (2026-12-09) : fait. En production.**
      Files: `app/.../auth/{AuthRepositoryImpl,AccountPrompt}.kt`, `ui/navigation/Navigation.kt`, `account/AccountScreen.kt`, `supabase/functions/merge-guest/`, `supabase/migrations/20261107000002_guest_mode.sql`, `supabase/config.toml`
      **État (2026-11-07) :** Code fait, `check` vert ; non vérifié sur téléphone ; migration et fonctions déployées en production le 2026-11-07 ; connexion anonyme activée en production le 2026-11-07.
      - Au premier lancement, connexion anonyme Supabase en arrière-plan ; bibliothèque, imports, Communauté (lecture), courses, frigo, cuisine sans compte. IA : 5 appels/jour pour un invité (20 avec compte).
      - Compte demandé (`AccountPrompt`) pour publier, noter, signaler, relier une montre ; refusé aussi côté serveur (`ACCOUNT_REQUIRED`).
      - Connexion depuis l'invité : `merge-guest` transfère recettes, photos, courses et frigo vers le compte, puis la copie locale est relue. Déconnexion : nouvel invité. Invités inactifs supprimés après 180 jours.
- [x] O1. Photos de recette lues sur le téléphone (ML Kit, modèle fourni par les services Google Play).
      **Audit N1 (2026-12-09) : fait**
      Files: `app/.../importing/OnDeviceOcr.kt`, `kitchen/Kitchen.kt`
      **État (2026-11-07) :** Fait, `check` vert ; non vérifié sur téléphone.
      - Texte net (≥ 120 caractères, 6 lignes, surtout des lettres) : import par le texte, photos jamais envoyées ; sinon (manuscrit, flou, pas de services Google Play) : analyse des images par l'IA comme avant. Le frigo reste sur l'IA (ML Kit ne reconnaît pas les aliments).
      Tests : `OcrQualityTest`.
- [x] R1. Téléchargement plus léger : R8 (code et ressources) sur `release` et `localRelease`, téléphone et montre.
      **Audit N1 (2026-12-09) : fait. Reste : publier en App Bundle, avec la clé de publication (propriétaire, publication).**
      **État (2026-11-07) :** Téléphone 27,8 Mo (debug) → 5,1 Mo ; montre 52 Mo → 5,1 Mo, vérifiée sur la montre. Release téléphone non vérifiée sur appareil. Reste : publier en App Bundle.
- [ ] F2. « Mon frigo » : bouton « Essayer avec une photo d'exemple » (`assets/fridge_example.jpg`, masqué tant que la photo n'est pas fournie par le propriétaire).
      **Audit N1 (2026-12-09) : Attend la photo d'exemple du propriétaire.**
- [ ] E1. Envoyer la liste de courses à une enseigne (Leclerc, Auchan, U…) : reporté par le propriétaire.
      **Audit N1 (2026-12-09) : Reporté par le propriétaire.**
- [x] S7. Branche de publication sans la Communauté (demandé le 2026-12-03, refait le 2026-12-07 sur Faitout) : `FeatureFlags.COMMUNITY_IN_APP = false` masque l'onglet, le pseudo et les auteurs masqués du compte, la carte Communauté de la fiche (sans appel au serveur), « Publier » dans la sélection de la bibliothèque et la page « Règles de la communauté ». L'entrée « Administration » reste pour l'administrateur (signalements de l'IA). Le code et le serveur ne changent pas ; la branche `communautaire` la garde visible.
- [x] S8. Illustration des recettes par l'IA retirée (rendu jugé laid) : raccourci « Illustrer » de la photo, choix dans la feuille Photo, illustration automatique à l'import et réglage « Image des recettes importées » (`CoverChoice`). Sans photo sur la page importée, une photo libre de droits est cherchée. L'action `illustrate` de `recipe-ai` reste déployée mais n'est plus appelée.
- [x] S9. « Ajouter aux courses » sur la fiche, sous les ingrédients : les ingrédients cochés (déjà à la maison) ne sont pas ajoutés, les quantités suivent le nombre de personnes affiché, un article déjà présent est complété (`AddRecipesToShoppingList`). Textes FR/EN. Tests : `RecipeShoppingTest` (4).
- [x] S10. L'analyse d'une recette continue quand l'application est fermée : `CookRecipeWorker` passe en service de premier plan (`setForeground`, type `dataSync`). Avant, la notification ne servait qu'à Android 11 et avant. À vérifier sur le téléphone ; le type `dataSync` est à déclarer dans la Play Console.
- [x] S11. « Améliorer avec l'IA » (recette analysée sur le téléphone) remplace aussi le titre par celui de l'IA (`withAiReading`) ; avant, le titre lu sur le téléphone (souvent la première ligne du texte) restait. Tests : `WithAiReadingTest` (+1).
- [x] S12. Liste de courses : appui long sur un article pour le modifier. Une seule saisie, préremplie (« 200 g farine »), relue comme un ajout à la main (`ManualEntry.parse`) ; le rayon est recalculé si le nom change ; l'article devient « manuel ». Vibration, libellé TalkBack, textes FR/EN. Tests : `ShoppingUseCasesTest` (+3).
- [x] S13. Builds du cloud installables à côté de celle du PC : `-Papp.idSuffix=.cloud` donne « Faitout (cloud) » (`io.github.loic_lemarchand.faitout.cloud`). La clé de debug du cloud n'est pas celle du PC et Android refusait la mise à jour. Jamais pour une publication.
- [x] S14. La liste de courses suit le planning (2026-12-07, priorité 2 de l'étude des fonctionnalités) : une fois la liste créée depuis le planning d'une semaine, ajouter ou retirer un repas ou changer les portions met la liste à jour (après 0,8 s sans autre changement), message « Liste de courses mise à jour ». Seule la différence avec ce que le planning avait mis est appliquée (`PlanShopping`, `SyncPlanShopping`, contribution gardée par semaine dans `WeekPlan.shopping`) : appuyer deux fois ne double plus rien, les articles cochés ne changent pas (complément sur une nouvelle ligne s'il en faut plus), les articles saisis à la main non plus, la part ajoutée depuis une fiche reste. Le rangement automatique par l'IA après création est retiré de ce bouton (il renommait les articles et empêchait le suivi ; « Ranger avec l'IA » reste sur la liste). Tests : `SyncPlanShoppingTest` (8), `WeekPlanTest` (+1).
- [x] S15. « Ce soir ? » en tête de la bibliothèque (2026-12-07, priorité 3 de l'étude) : jusqu'à 6 propositions tirées de la bibliothèque (`CookAgain`) : recettes déjà faites il y a au moins 2 semaines (favoris puis bonnes notes d'abord) et jusqu'à 2 recettes enregistrées depuis plus d'une semaine et jamais cuisinées. Ordre stable dans la journée, différent d'un jour à l'autre. Masqué pendant une recherche, un filtre ou une sélection. Tests : `CookAgainTest` (6).
- [x] S16. Étiquettes déduites sans IA et régimes du foyer (2026-12-07, #8 de l'étude) : les recettes analysées sur le téléphone reçoivent type de plat et ingrédients principaux (`AutoTags`, même vocabulaire que l'IA ; aucun régime déduit). « Mon foyer › Régimes et allergies » dans le compte (`UserPreferences.dietFlags`, suivi avec le compte) et filtre « Pour mon foyer » dans la bibliothèque : masque les recettes dont un ingrédient contredit un régime (`DietRules`, mêmes listes que `_shared/diet.ts`), avec le nombre de recettes masquées. Tests : `DietRulesTest` (3), `AutoTagsTest` (4).
- [x] S17. Ordre des rayons de mon magasin (2026-12-07, #9) : bouton « Ordre des rayons » sur la liste, chaque rayon monte ou descend d'une place, « Ordre par défaut ». Gardé sur l'appareil (`AisleOrder`). Tests : `ShoppingGroupingTest` (+2).
- [x] S18. Nutrition de la semaine (2026-12-07, #11) : carte dans le planning, total par personne des repas prévus et part de l'énergie des protéines, glucides et lipides comparée aux repères (10–20 %, 40–55 %, 35–40 %). Les recettes non estimées le sont à la demande (IA avancée) ; les estimations sont gardées sur l'appareil (`AiResultsCache`) et refaites si la recette change. Tests : `WeekNutritionTest` (2).
- [x] S19. Widget d'écran d'accueil « Ce soir » (2026-12-07, #14) : repas prévu aujourd'hui dans le planning (sinon une idée de « Ce soir ? »), nombre d'articles à acheter et les 4 premiers par rayon. Toucher le repas ouvre la fiche, le reste ouvre l'application. Mis à jour à chaque changement du planning, de la bibliothèque ou de la liste (`TonightWidget.watch`) et toutes les 3 heures. Widget Android classique (RemoteViews), sans nouvelle bibliothèque ; crème et brun de Faitout, version sombre. Tests : `TonightContentTest` (3).
- [x] S20. Minuteurs depuis les étapes, écran verrouillé et montre (2026-12-07, #5 ; tâche 47) : sur la fiche, la durée d'une étape (enregistrée ou lue dans le texte) lance le minuteur d'un toucher. Notification du minuteur publique sur l'écran verrouillé et « Live Update » d'Android 16 (`setRequestPromotedOngoing`, texte court : temps restant en pause, « Terminé »). Montre : tuile « Cuisine en cours » (recette, étape, temps restant rafraîchi chaque minute) et complication « Minuteur Faitout » (texte court, décompte tenu par le cadran), redessinées à chaque changement de la cuisine. Bibliothèques Wear tiles 1.5.0, protolayout 1.3.0, complications 1.2.1. Tests : `KitchenGlanceTest` (3). À vérifier sur la montre.
- [x] S21. Livre de recettes imprimable (2026-12-07, #15) : « Livre de recettes (PDF) » dans le menu d'une collection. PDF A4 fait sur le téléphone (PdfDocument) : page de titre, une recette par page (photo, repères, ingrédients groupés, étapes numérotées), numéros de page ; partage ou impression. Tests : `CookbookTextTest` (1).
- [x] S22. Mon frigo comme placard (2026-12-07, #6) : ce qui est dans Mon frigo n'est pas ajouté à la liste (fiche, liste, planning ; message « N déjà dans Mon frigo »), et « Vider les cochés » range les achats dans Mon frigo. Même rapprochement des noms que la recherche Mon frigo (`Pantry`, `FridgeMatcher.isAvailable`). Interrupteur « Mon frigo dans les courses » sous « Mon foyer » (actif par défaut, réglage de l'appareil). Tests : `PantryTest` (3).
- [x] S23. « Proposer la semaine » (2026-12-07, #7) : bouton du planning, remplit les jours vides à partir d'aujourd'hui avec des plats de la bibliothèque, sans IA (`WeekPlanner`) : favoris, bonnes notes, Mon frigo, recettes pas faites récemment ; ingrédient principal varié d'un jour à l'autre ; régimes du foyer respectés ; desserts, sauces, boissons écartés. Portions du foyer (`defaultServings`). « Annuler » dans le message. Tests : `WeekPlannerTest` (5).
- [x] S24. Cuisine mains libres (2026-12-07, #10) : micro dans le mode cuisine ; « suivant », « retour », « répète », « minuteur » (FR/EN, `VoiceCommands`) ; étape lue à voix haute à chaque changement. Reconnaissance sur l'appareil quand Android la propose ; l'écoute s'arrête pendant la lecture. Permission micro demandée au premier usage. Tests : `VoiceCommandsTest` (3). À vérifier sur le téléphone.
- [x] S25. Import depuis d'autres applications et fiches papier (2026-12-07, #12) : le bouton « Fichier de recettes » lit aussi un export Paprika (`.paprikarecipes`, `.paprikarecipe`) et un tableur CSV (colonnes par leur nom, `,` ou `;`) ; chaque recette part en cuisson comme un texte structuré (analyse sur le téléphone d'abord). Option « Une recette par photo » pour une pile de fiches. Tests : `ForeignRecipesTest` (4).
- [x] S26. Recettes depuis les vidéos (2026-12-07, #1) : vidéo partagée à Faitout ou choisie dans l'import : jusqu'à 6 images clés différentes, lues sur le téléphone, puis import photo (`VideoFrames`) ; rien n'est téléchargé depuis TikTok ou Instagram. YouTube (serveur, `parse-recipe/youtube.ts`) : description complète et sous-titres (français, puis anglais ; publiés avant automatiques), même anti-SSRF. **Fonction à déployer, avec l'accord du propriétaire.** Tests : `VideoFramesTest` (3), `youtube.test.ts` (6). Reste à décider : quota gratuit (3 par mois dans l'étude) quand l'abonnement existera ; vérifier les conditions de TikTok et Instagram.
- [x] S27. Batch cooking (2026-12-07, #13) : bouton du planning (2 repas ou plus) : les étapes des recettes de la semaine en un seul ordre, sans IA (`BatchCooking`) : préchauffage (une fois), préparations, cuissons longues (les plus longues d'abord), cuissons, assemblage, conservation ; chaque recette garde l'ordre de ses étapes ; minuteur d'un toucher, cases à cocher. Tests : `BatchCookingTest` (4).
- [x] S28. (codé et mis en production le 2026-12-08, voir `partage-foyer.md` §13 ; essai à deux téléphones : P14 ; reste : mise à jour en direct des changements des autres membres, N10) Partage du foyer (#4) : conception proposée le 2026-12-07 (`partage-foyer.md`), rien de codé ; réponses du propriétaire reçues le 2026-12-07 (fin de `partage-foyer.md` : partage gratuit, familles et groupes, invitation par code et lien) ; conception à revoir avant de coder. Docker installé. Demande des migrations en production (tables foyer et membres, invitations, règles d'accès de la liste et du planning, planning synchronisé) : accord du propriétaire et essais pgTAP (Docker, PC) nécessaires.
- [x] S29. Prix estimés, phase 1 (2026-12-07, `prix-estimes.md`). Fait : catalogue embarqué `ingredient_prices_fr.json` (`PriceCatalog` : mots-clés, exclusions, « œ » = « oe »), estimateur pur (`CostEstimator` : masse, volume avec densité, pièces, gousses, boîtes, unités « pot », « verre »…, fourchettes, portions, couverture, rien sous 60 %), fiche recette (« ≈ 2,40 € par portion · ≈ 9,60 € pour 4 », couverture, feuille de détail avec source et mois, « Je paie plutôt… » gardé sur l'appareil et prioritaire), liste de courses (« ≈ 38 € · 4 articles non estimés » et, **sous la liste, le texte demandé : estimation d'après des moyennes nationales, variable selon le magasin et la région**), mention des sources sous les mentions légales. Script `tools/prices/build-prices.mjs` (Insee SDMX, Open Prices : 8 prix / 3 contributeurs, 5 par contributeur, sans remises ni bio, aberrants retirés, médiane ; garde-fous 80 % et ×2) et `mapping.json` (100 ingrédients). Tests : `CostEstimatorTest` (7), `build-prices.test.mjs` (7, Node). ~~**Reste à faire sur le PC** : compléter les `idbank` Insee de `mapping.json`, lancer le script (réseau fermé dans le cloud), vérifier les catégories Open Prices sans résultat.~~ **Fait sur le PC le 2026-12-07** : script lancé, 112 ingrédients chiffrés sur 148 (voir S33). Tant que le script n'a pas tourné, le fichier ne contient aucun prix et rien ne s'affiche. Choix par défaut en attendant le propriétaire : gratuit, pas de tri « les moins chers » dans la bibliothèque. Licence ODbL du fichier : à décider avec la publication du dépôt.
- [x] S30. Communauté rétablie (décision du propriétaire, 2026-12-07) : `FeatureFlags.COMMUNITY_IN_APP = true` (voir S7). Pas de branche `communautaire` : la créer n'est plus utile.
- [x] S31. Limites gratuites visibles et étiquetage de l'IA (2026-12-07, promesses de l'étude). Quota d'IA du jour gardé sur l'appareil (`AiQuotaMeter`) : compte renvoyé par `parse-recipe`, +1 à chaque appel de `recipe-ai`, zéro après un refus « quota atteint » ; jour UTC, sans limite (administrateur) détecté quand le compte dépasse la limite ; aucune requête de plus au serveur, aucune migration. Affiché sur l'écran d'import et dans Compte › IA avancée : « IA : 17 analyses restantes aujourd'hui sur 20 », en rouge à 3 ou moins, heure de remise à zéro quand il n'en reste plus. Étiquettes « IA » (AI Act) : recette importée et mise en forme par l'IA (avec « Signaler »), réponses de l'assistant, nutrition d'une recette, étiquettes ajoutées par l'IA ; déjà présents : recette inventée, illustration, Mon frigo, nutrition de la semaine. Tests : `AiQuotaMeterTest` (4).
- [x] S32. (fait le 2026-12-08 : copie ponctuelle ; complété le même jour à la demande du propriétaire : aussi depuis l'onglet Collections (« + » › « Remplir avec une étiquette », la collection s'ouvre ensuite) et en touchant une étiquette sur la fiche d'une recette (« Voir ces recettes » filtre la bibliothèque, « Créer la collection » ; `TagActions.kt`, `LibraryTagRequest`), les trois chemins passant par `CreateCollectionWithRecipes` (tests `CreateCollectionWithRecipesTest`, `CollectionNameForTagTest`), recommandée par une recherche sur les autres applications ; bouton « Créer une collection avec ces N recettes » sous les étiquettes choisies de la bibliothèque, nom proposé d'après les étiquettes, note « Les recettes étiquetées plus tard n'y seront pas ajoutées », message « Ouvrir ». Plus tard, en option : collection « Auto » qui suit l'étiquette, avec « Figer ») Créer une collection à partir d'une étiquette (demandé le 2026-12-07, pour plus tard) : proposer, depuis une étiquette (filtre de la bibliothèque ou liste des étiquettes), « Créer une collection » qui y range les recettes portant cette étiquette. Rien de conçu ni de codé. À préciser avec le propriétaire : copie ponctuelle ou collection qui suit l'étiquette (recettes ajoutées ensuite).
- [x] S33. Session sur le PC du 2026-12-07 (commits `25d0f63`, `c1b282b`) :
      - changement de compte sans déconnexion : file envoyée avec la session du compte précédent, reste mis de côté, copie locale effacée (`AccountSwitchPolicy`, `AuthRepositoryImpl.fromGuest`) ;
      - listes de courses en double fusionnées dans la première (`EnsureShoppingList`, `ShoppingRepository.deleteList`, PATCH autorisé sur `shopping_lists`) : corrige « Ajouter aux courses » sans effet puis le plantage ;
      - prix de chaque ingrédient (fiche et liste), total partiel « Au moins ≈ X € » sous 60 % de couverture, réglage « Mes prix par rapport à la moyenne » (−50 à +50 %, `PriceAdjust`, carte dans Compte) ;
      - catalogue des prix : 112 ingrédients chiffrés sur 148 (Insee + Open Prices), synonymes anglais, apostrophes typographiques, épices ignorées ; source « Estimation web » (`PriceSource.WEB`) ; script `--web` (Gemini, clé du propriétaire), `--prompt` et `--import` (recherche faite par le propriétaire dans un chat) ;
      - `parse-recipe` v22 (YouTube) déployée en production ; Docker Desktop 4.102.0 installé.
      Tests : `AccountSwitchPolicyTest`, `ShoppingListMergeRoomTest` (Room réel), `ShoppingUseCasesTest`, `SyncTableTest`, `CostEstimatorTest`, `build-prices.test.mjs` (12).

## Bloc 23 — Tout ce qui reste ouvert (mis à jour le 2026-12-08 ; lu par la revue de nuit)

> **Vue d'ensemble pour le propriétaire (2026-12-14) : `docs/demarches.md`** — ce que Loïc peut faire
> maintenant, ce qui attend une étape, ce que Claude fait seul ou avec son feu vert.
>
> Liste unique des choses à faire. Toute demande isolée (conversation, passation, `CLAUDE.md`) est
> recopiée ici. **[seul]** = faisable sans le propriétaire ; **[propriétaire]** = attend une action ou
> une décision de sa part (ne pas le faire à sa place, seulement le préparer).
>
> Les cases des blocs 2 à 22 ont été vérifiées dans le code le 2026-12-09 (N1) : chacune porte une ligne
> « Audit N1 ». Celles restées ouvertes renvoient aux tâches N12 à N20 et P19 ci-dessous.

### Faisable seul
- [x] N1. (fait le 2026-12-09, en journée avec le propriétaire : les passages de nuit restaient bloqués sur une demande d'autorisation ; 31 cases cochées, 10 restent ouvertes : 8 avec leurs manques réels, reportés en N12 à N20 et P19, plus F2 et E1 qui attendent le propriétaire) **[seul]** Audit des cases non cochées des blocs 2 à 22 : pour chacune, vérifier dans le code, cocher ce qui est fait (avec la date de l'audit), et écrire sous la ligne ce qui manque réellement. Ensuite, dans les passages suivants de la même nuit : ajouter au bloc 23 une tâche [seul] par manque réel trouvé, puis **entamer** ces manques un par un (du plus utile pour la publication au moins utile), selon les règles habituelles (vert avant commit, rien en production, pas de décision produit). Le propriétaire veut voir au matin la liste « fait / manquait / entamé ».
- [x] N2. (fait le 2026-12-08 : `partage-foyer.md` §13) **[seul]** S28, revoir la conception `partage-foyer.md` avec les réponses du propriétaire (fin du fichier) : familles et groupes (type), recettes partagées d'un groupe (règles d'accès sur `recipes`), partage gratuit (plus de lien avec l'offre Famille), invitation par code **et** par lien (App Links : proposer un domaine, ne pas trancher), boîte de dialogue « repartir à vide ? » au départ, planning synchronisé pour les familles seulement. Puis découper en tâches dans ce bloc.
- [x] N3. (fait le 2026-12-08 : 49 cas pgTAP verts, `bash tools/db-local/run.sh` → 189 essais) **[seul, après N2]** S28, migration et essais pgTAP **en local** (`supabase start`, `supabase test db` ; Docker doit être démarré, voir P2). Jamais en production.
- [x] N4. (fait le 2026-12-08 : 21 mots invariables ajoutés ; anciennes clés stockées réparées à la lecture par `IngredientNameNormalizer.repair` — recettes, articles de la liste, contributions du planning ; rien n'est réécrit en base ; reste « san » (ancien « sans »), non réparé car « san marzano ») **[seul]** Noms d'ingrédients mal normalisés vus en production : « champignon de paris » → « champignon de pari », « frais » → « frai », « doux » → « dou », « sans » → « san », « tous » → « tou » (`IngredientNameNormalizer.singularize` coupe le « s »/« x » final). Ajouter des exceptions (mots invariables) avec tests ; attention : les noms normalisés sont stockés (`normalized_name`), vérifier l'effet sur les rapprochements (courses, Mon frigo, prix) et ne rien réécrire en base.
- [ ] N5. **[seul]** Prix : catégories Open Prices encore sans résultat (potiron, fenouil, radis, ananas, herbes en bouquet, sucre glace, pâte feuilletée, levure, tofu, canard, dinde…) : chercher d'autres catégories avec `--dry-run` (réseau public, aucune donnée d'utilisateur) ; écrire le fichier seulement si les garde-fous passent.
- [ ] N6. **[seul]** Parcours d'interface non couverts par les tests : publier et relire dans la Communauté, la montre, une session expirée.
- [x] N7. (fait le 2026-12-08) **[seul]** S28 lots B, C, D : sync des foyers et du planning, écrans Famille et groupes, invitation par lien `smartrecipes://join`.
- [x] N8. (tranché le 2026-12-08 : site gratuit sur Cloudflare Pages, page `/join/<code>` faite ; App Links : W2 du bloc 24) S28 : lien d'invitation `https://`.

- [x] N12. (fait le 2026-12-09 : « Partager en texte » dans le menu de la fiche, « Partager la liste » sous la liste de courses, source cliquable, ou domaine affiché si la recette n'a qu'une adresse ; `PlainTextShare`, `SourceLink` ; tests `PlainTextShareTest` (3), `RecipeExtrasN1Test`) **[seul]** (audit N1, tâches 37 et 39) Partager une recette en texte (titre, portions, ingrédients,
      étapes, source) depuis le menu de la fiche, et la liste de courses en texte (articles à acheter par rayon) ;
      source de la recette cliquable (ouvre la page d'origine).
- [x] N13. (fait le 2026-12-09 : menu « ⋮ » › « Ajouter à une collection », feuille à cocher et création d'une collection qui contient la recette ; `RecipeCollectionsSheet` ; test `RecipeExtrasN1Test`) **[seul]** (audit N1, tâche 36) « Ajouter à une collection » depuis la fiche d'une recette (cocher ou
      décocher les collections, en créer une).
- [x] N14. (fait le 2026-12-09 : carte « Mes notes » sur la fiche, 5 étoiles (toucher la même étoile la retire) et texte libre de 10 000 caractères au plus, suivis avec le compte ; test `RecipeExtrasN1Test`) **[seul]** (audit N1, tâches 35 et 37) Notes personnelles et note sur 5 sur la fiche (`SetPersonalNotes`,
      `SetPersonalRating` existent, aucun écran ne les appelle).
- [x] N15. (fait le 2026-12-09 : lien « Mot de passe oublié ? » sous le mot de passe, fenêtre avec l'adresse préremplie, même message qu'un compte existe ou non ; `resetPasswordForEmail` vers `SiteLinks.PASSWORD_RESET` ; page `/app/reset` du site (flux implicite, lien expiré ou invalide expliqué, jeton retiré de l'adresse, déconnexion après l'enregistrement ; sert aussi à la réinitialisation lancée depuis la console) ; tests `LoginViewModelTest` (+3), `LoginScreenTest` (+1), Deno `web/shared/password_test.ts` (2). **Ne marche pour de vrais utilisateurs qu'avec un SMTP externe : P20**) **[seul]** (audit N1, tâche 26) « Mot de passe oublié ? » dans l'écran de connexion
- [x] N21. (fait le 2026-12-09) Validation de l'adresse obligatoire à la création d'un compte par e-mail (décision du propriétaire, D-14) : après « Créer un compte », message « Vérifiez vos e-mails » avec l'adresse ; connexion avant validation expliquée (`email_not_confirmed`) ; lien de l'e-mail vers la page `/app/confirmed` du site (`SiteLinks.EMAIL_CONFIRMED`) au lieu du « Site URL » localhost ; tests `LoginViewModelTest` (+1), Deno `confirmationLinkState`. Les e-mails ne partent vers de vrais utilisateurs qu'avec P20.
- [x] N22. (fait le 2026-12-09) Lier un compte Google après coup (Compte › Connexion › « Lier un compte Google ») : jeton Google natif envoyé à Auth avec `link_identity` et la session (`GoogleLinker`), adresse Google liée affichée ensuite, « Continuer avec Google » ouvre alors ce compte ; compte Google déjà utilisé par un autre compte expliqué ; tests `GoogleLinkTest` (4). **Demande P21 en production.** Rappel : un compte Google ayant la même adresse que le compte e-mail est déjà rattaché d'office par Supabase à la première connexion Google.
- [x] N23. (fait le 2026-12-09) Une adresse = un compte (demande du propriétaire). Compte e-mail puis « Continuer avec Google » de même adresse : Supabase relie d'office, l'application l'annonce (« Compte Google relié »). Compte créé avec Google puis essai par e-mail (mot de passe refusé, ou « Créer un compte » sur une adresse déjà inscrite) : l'écran renvoie vers Google, puis l'application propose d'ajouter un mot de passe. Compte › Connexion : « Ajouter / Changer le mot de passe ». `SignInMethods` (métadonnée `has_password`), `SignUpOutcome` ; tests `SignInMethodsTest` (6), `LoginViewModelTest` (+1). Note : « Créer un compte » sur une adresse déjà inscrite le dit (Supabase le laisse voir).
- [x] N24. (fait le 2026-12-09 ; migration `20261209120000_sign_in_hint` appliquée en production avec l'accord du propriétaire, vérifiée : null pour une adresse inconnue) Messages clairs quand l'adresse appartient à un compte créé avec Google : connexion par mot de passe (« Cette adresse correspond à un compte créé avec Google, qui n'a pas de mot de passe… ») et « Créer un compte ». Fonction `sign_in_hint(email)` (security definer, ne renvoie que 'google' ou null). Compte à mot de passe : « E-mail ou mot de passe incorrect. » ; adresse déjà inscrite par mot de passe : « Un compte existe déjà… « Mot de passe oublié ? » ». Tests `LoginViewModelTest` (+2).
      (`resetPasswordForEmail`, redirection vers `https://smartrecipes.pages.dev/app/reset`) : la page web du
      nouveau mot de passe est à faire avec W4 ; le « Site URL » d'Auth est à régler avec le propriétaire (P15).
- [ ] N16. **[à décider, voir P19]** (audit N1, tâche 37) Unités ; précisé le 2026-12-09 : le mode « IMPERIAL » de `QuantityFormatter` n'écrit que des fractions, sans convertir g → oz ni ml → cups ; utile seulement pour un public américain. Unités : la préférence `unitSystem` existe mais rien ne la règle ni ne
      la lit (quantités toujours métriques) ; réglage dans Compte et bascule sur la fiche (`QuantityFormatter`).
- [x] N17. (fait le 2026-12-09 : `docs/manual-tests.md`, 37 essais en 7 parties, budgets compris ; les mesures restent à faire sur le téléphone) **[seul]** (audit N1, tâche 48) `docs/manual-tests.md` : liste de contrôle avant publication (téléphone,
      montre, hors ligne, invité, Google, foyer, suppression de compte) et budgets à mesurer (démarrage < 2 s,
      import < 10 s).
- [x] N18. (codé le 2026-12-21 avec W18, à vérifier sur la montre) (audit N1, tâches 45 et 46) Montre : recherche
      vocale, collections, mode ambiant, `OngoingActivity` des minuteurs. Les étapes se tournent d'un balayage ;
      la couronne fait défiler le texte de l'étape.
- [ ] W18. **[codé le 2026-12-21, à vérifier sur la montre]** Refonte et optimisation de l'application Wear OS
      (demandé le 2026-12-21).
      Files: `wear/.../{WatchNavigation,MainActivity,WearTheme}.kt`, `wear/.../ui/*`, `wear/.../cooking/*`,
      `shared/.../kitchen/KitchenEngine.kt`, `RecipeDao`, `RecipeRepositoryImpl`, `.github/workflows/apk.yml`
      - Écrans : accueil (recette en cours et minuteur d'abord, icônes), recherche (voix, clavier), collections,
        fiche (nombre de personnes, toucher une étape = cuisiner à partir de là), cuisine en pages avec « Suivante »
        sous l'étape, page des minuteurs, alerte plein écran à la fin d'un minuteur, courses par rayon, tuile
        avec raccourcis quand rien ne cuit. Navigation `SwipeDismissableNavHost`.
      - Fluidité : bibliothèque lue en 3 requêtes au lieu de 2 par recette (téléphone aussi), listes calculées hors
        du thread principal, plus de redessin de tout l'écran deux fois par seconde pendant un minuteur, une seule
        synchronisation au lancement.
      - Batterie : écran allumé 2 min après le dernier geste (au lieu de toute la recette, Ex. 35.6 adapté), puis
        mode ambiant avec l'étape ; le moteur dort jusqu'à la prochaine fin de minuteur.
      - Fiabilité : alarme système à l'échéance (écran éteint, la sonnerie pouvait arriver en retard) ; « +1 min »
        arrête la vibration, aussi depuis l'autre appareil ; tuile et complication relisent la cuisine en cours
        quand l'application a été fermée par le système.
      Tests : `KitchenEngineSyncTest` (+3), `WatchLibraryTest`, `WatchScreenshotTest` (captures dans la pré-version).
- [ ] N19. **[seul]** (audit N1, tâche 25) Ses propres recettes en direct d'un appareil à l'autre (Realtime, comme
      le foyer en N10) et sync périodique de la montre. Peu utile avant publication.
- [ ] N20. **[seul]** (audit N1) Petits restes : alarme exacte d'un minuteur si le processus est tué (et retirer
      la permission « au démarrage » si inutile), indicateur de sync et « Synchroniser maintenant » dans Compte,
      PDF d'une seule recette, photo depuis l'éditeur, analyse locale de secours en anglais, langue de la montre.
- [ ] B1. **[seul, commencé le 2026-12-14]** Offre payante « Faitout Premium » (conception : `offre-payante.md`).
      Décision du propriétaire (2026-12-14) : abonnement, formules mensuelle et annuelle. Codé sur la branche
      `claude/project-thread-311ohl`, **coupé par défaut** (`FeatureFlags.PREMIUM_BILLING = false`) : migration
      `20261214070000_play_billing.sql` + pgTAP `play_billing.test.sql` (11, non lancés : pas de Docker en cloud),
      Edge Function `verify-purchase` (12 tests, lancés avec Node), `AI_ADVANCED_ACCESS=premium` dans `recipe-ai`
      (+1 test), application : `premium/` (Play Billing 9.2.1, écran d'offre, `AiMode` lié au droit),
      `PremiumPlansTest` (6). **Non compilé** (dl.google.com inaccessible en cloud) : `./gradlew assembleDebug check`
      et `bash tools/db-local/run.sh` à lancer sur le PC. Reste : RTDN (Pub/Sub), case de
      renonciation au droit de rétractation avec les CGV. Mise en route par le propriétaire : `offre-payante.md` §4.
  - 2026-12-14 : compilé et testé sur le PC (app : 0 échec ; Deno : 143). État sur le site fait : ligne « Faitout Premium » dans Compte (`web/shared/premium.ts`, 5 tests ; `my_premium`, cachée si la fonction n’est pas encore en production ou si l’offre est coupée et le compte sans abonnement ; abonné : renouvellement ou fin d’accès, « Gérer dans Google Play » ; en attente ; suspendu ; terminé ou pas abonné : « Ouvrir Google Play »), et message « compris dans Faitout Premium » quand `recipe-ai` refuse avec `advanced_ai_premium`. Le site ne vend rien. `PREMIUM_BILLING` du site à passer à `true` en même temps que celui de l’application.

- [x] R1. **[seul, 2026-12-14]** Revue utilisateur (demandée par le propriétaire : utiliser l'app comme une vraie
      personne et corriger sans attendre). Rapport : `docs/revue-utilisateur-2026-12-14.md` (15 corrections : boucle
      sur une adresse inconnue du site, « Se connecter » une fois connecté, champ date géant, pluriels, menu « ⋯ »,
      « Mise en place » au début de la cuisine, fiche sans photo moins haute dans l'app…). Branche
      `claude/project-thread-3jpueh`. Reste : 3 critiques listées dans le rapport, essai sur le téléphone.

- [ ] AI1. **[seul, 2026-12-19]** Assistant du mode cuisine actionnable (demandé par le propriétaire : « l'IA me
      donne un temps de cuisson, je dois pouvoir lancer un minuteur » ; et une meilleure intégration du chat).
      Branche `claude/project-thread-mxy9fc` (partie de `claude/project-thread-3jpueh`). `recipe-ai` « ask » renvoie
      `{ answer, actions }` (action `timer` : secondes + libellé, 3 au plus, borne basse d'une plage) et reçoit
      `history` (4 échanges) pour les questions de suite ; +3 tests Deno. Application : `AssistantReply`
      (`shared/domain/ai`), repli si la fonction en production ne renvoie pas encore `actions` (première durée de
      la réponse, `TimerDetector`) ; la conversation remplace l'étape dans le panneau (bulles, suggestions posées
      d'un geste, « Réessayer », « Nouvelle conversation »), bouton « Cuisson des pâtes · 10:00 » qui lance le
      minuteur de l'étape de la question et revient à l'étape ; +6 tests. **Non compilé** en cloud (dl.google.com).
  - 2026-12-19 (choix du propriétaire) : catalogue commun des actions `supabase/functions/_shared/actions.ts`
      et en-tête `accepts` dans la requête (l'app annonce les types qu'elle sait afficher ; le serveur fixe et
      vérifie le format). Contrat : `docs/contrat-ia.md`. Gestes ajoutés : remplacer un ingrédient (recette ou
      copie), ajouter aux courses, voir l'étape N, passer à N personnes, préchauffer le four. Minuteurs libres
      avec libellé (`KitchenTimer.label`, aussi sur la montre) : ils ne remplacent plus celui de l'étape.
      Deno : 152 ; +9 tests Kotlin. **Non compilé** en cloud.
      Reste : compilation et essai sur le PC, déploiement de `recipe-ai` (feu vert, sur la base
      `feat/mijote-ia-locale-nano`), gestes sur le site (`accepts` non envoyé : aucun geste pour l'instant),
      geste 6 (réponse lue à voix haute) non retenu pour l'instant.
  - 2026-12-21 : fusionné dans main (PR 7), compilé par GitHub Actions. `recipe-ai` v16 déployée en production
      (feu vert du propriétaire) depuis cette branche, commit c6568c9 = main + `_shared/ai.ts`, `workersai.ts`,
      `model-guard.ts` de `feat/mijote-ia-locale-nano` ; code en ligne vérifié identique au dépôt (26 fichiers).
      PR 10 fusionnée.
  - 2026-12-21 (demandé par le propriétaire) : gestes sur le site (`web/shared/assistant.ts`, conversation avec
      historique dans `Cooking.tsx`, minuteurs libres avec libellé dans `kitchen.tsx`, nombre de personnes du
      panneau) ; remplacement d'ingrédient avec étapes réécrites par l'IA (`steps` dans l'action `substitute`,
      application et site). `recipe-ai` v17 déployée (feu vert), PR 11 fusionnée.
  - 2026-12-24 (demandé par le propriétaire : « poser une question sur une recette à l'IA sans la démarrer ») :
      « Une question sur cette recette ? » sur la fiche (application : feuille `RecipeAssistantSheet`, même
      conversation que le panneau de cuisine ; site : `Assistant` exporté de `Cooking.tsx`). Question sans
      `step_index` ; gestes : minuteur libre, personnes de la fiche, « Commencer à l'étape N ». Prompt `ask` sans
      étape : recette pas encore commencée. Reste : déployer `recipe-ai` (feu vert), essai sur téléphone.
- [ ] C1. **[seul]** Bugs signalés le 2026-12-19 (communauté, nombre de personnes, œufs en grammes).
  Branche `claude/project-thread-hunl41`. Causes vues dans la base de production (lecture seule) :
  les 22 recettes publiques ont le compte de Loïc pour auteur, donc `mine = true` et la fiche publique
  n'avait aucun bouton (ni ajouter, ni donc cuisiner) ; « Spaghetti au beurre à l'ail » et des imports
  n'ont pas de `servings`, d'où pas de sélecteur ; des imports donnent les œufs au poids (« 200 g d'œufs »).
  Fait : bouton « Ajouter une copie à mes recettes » sur ses propres recettes (application et site),
  « Pour combien ? » sur la fiche d'une recette sans nombre de personnes (enregistré avec la recette),
  œufs pesés affichés avec leur nombre « 4 œufs (200 g) » (`EggCount`, fiche, cuisine, montre, PDF).
  **Non compilé** en cloud (dl.google.com bloqué). Reste : compilation et essai sur le PC.
- [ ] IM1. **[seul, 2026-12-21]** Importer plusieurs recettes d'une même source (demandé par le propriétaire : « que
  cela soit détecté et que l'app ouvre un menu […] on ne limite pas l'input »). Branche `claude/project-thread-zk3qjc`.
  - Serveur (`parse-recipe/several.ts`) : requête `multi: true` → `choices` (titre + lien, passage du texte ou images)
    au lieu de `recipe` ; `only` = titre de la recette choisie. Sans `multi`, réponse inchangée (anciennes versions, site).
    Pages : plusieurs fiches schema.org ou `ItemList` sans IA ; sinon l'IA lit la page avec ses liens. Texte : 400 000
    caractères (au lieu de 20 000), par morceaux de 60 000.
  - Application : statut de cuisson `CHOICE`, menu (`ChoiceContent.kt`) ouvert de lui-même depuis la bibliothèque,
    sinon fenêtre ou notification ; chaque recette cochée devient une cuisson. `RecipeTextSplitter` : texte bien présenté
    ou message de plusieurs liens repérés sans IA. 30 photos par import (lots de 6), 12 images par vidéo ; exports
    Paprika/CSV : même menu.
  - Reste : **[propriétaire]** essai sur téléphone et sur le site, connecté.
  - 2026-12-21, retour de Loïc : sur une page à trois fiches (deux sauces, un plat), seule la première, décrite en
    JSON-LD, était importée. Corrigé côté serveur (`cards.ts`) : fiches WP Recipe Maker, Tasty et Mediavine lues sans IA ;
    sinon, plusieurs titres « Ingrédients » font vérifier la page par l'IA. En production depuis le 2026-12-21 (v25, accord de Loïc).
  - Site (2026-12-21, demandé par le propriétaire) : même menu (`cuissons.tsx`, `web/shared/several.ts` avec les cas
    Kotlin) pour le lien, le texte, les photos, la vidéo et les exports Paprika/CSV ; chaque recette cochée devient une
    cuisson. 400 000 caractères, 30 photos par lots de 6, 12 images par vidéo. Essayé sur maquette, pas connecté.
  - 2026-12-21, Loïc : « l'IA locale importe toujours une seule recette ». Confirmé : l'analyse du téléphone fondait deux
    recettes en une quand la seconde portait un nom de sous-préparation (« Crème brûlée », « Pâtes… », « Sauce… »), quand
    les étapes étaient numérotées sans rubrique, ou quand la seconde n'avait pas de rubriques. Les deux premiers cas
    ouvrent maintenant le menu sans IA ; au moindre doute, l'IA en ligne tranche (`RecipeTextSplitter`, `several.ts`).
- [ ] UI2. **[seul, 2026-12-19]** Refonte de l'interface de la Communauté (demandée par le propriétaire), au style
  de UI1 (palette papier, `Polish.kt`), nourrie par la revue `/mnt/project-files/revues/revue-communaute-2026-12-19.md`.
  Branche `claude/project-thread-8558fi` (main 629a8e7 + C1 fusionné). Fait : une seule page au lieu des onglets
  Rechercher / Découvrir (recherche en pilule, filtres régime / 30 min / facile / ★ 4 / non vérifiées, « Pour vous »
  en grandes cartes, sélections sans doublons, catégories), grille de résultats avec tri (pertinence, note, rapidité)
  et « Chercher aussi parmi les non vérifiées » quand rien ne sort, bouton « Publier » (choisir une de ses recettes) ;
  fiche publique au gabarit de la fiche privée (photo 340 dp, portions réglables, étapes en frise, note en étoiles
  directement, une seule entrée « Autres versions de ce plat », partager le lien du site, signaler / masquer dans
  « ⋯ ») ; « À vérifier » sans les votes déjà donnés et Oui / Non de même poids ; carte Communauté de la fiche privée
  avec « Voir la fiche publique ». Textes d'aide rendus exacts sur « Vérifiée ». **Non compilé** en cloud.
  Reste (hors interface ou plus gros, d'après la revue) : page auteur, « Mes publications », note proposée après
  la cuisson (événement COOK jamais envoyé), « Cuisiner » direct depuis la fiche publique, écran de première visite.

### Attend le propriétaire
- [ ] P1. **[propriétaire]** Vérifier sur le téléphone (APK release du 2026-12-07) : changement de compte ; prix sous chaque ingrédient et total (partiel « Au moins ≈ ») sur la fiche ; total de la liste ; réglage « Mes prix par rapport à la moyenne » ; analyse qui continue appli fermée ; « Améliorer avec l'IA » qui remplace le titre ; minuteurs, écran verrouillé, « Live Update » ; tuile et complication de la montre ; mains libres ; widget « Ce soir » ; livre PDF ; batch cooking ; limites d'IA et étiquettes « IA » ; Communauté. Déjà confirmé : la liste de courses marche (2026-12-07).
- [x] P2. (fait le 2026-12-07, Docker Desktop 4.102.0) **[propriétaire]** Docker Desktop : premier lancement et acceptation de ses conditions, redémarrage de session si demandé (nécessaire pour N3).
- [x] P3. (fait le 2026-12-08 : 23 prix acceptés, 135 ingrédients chiffrés sur 148 ; restent sans prix : radis, basilic (1 source), mirin, tofu, sauce tonkatsu, oignon nouveau, shiitake, matcha, katsuobushi, umeboshi, pâte de haricot rouge, vin de Shaoxing, tahini — un nouveau `--prompt` les redemande) **[propriétaire]** Prix par un chat : `node tools/prices/build-prices.mjs --prompt`, coller la question dans un chat avec recherche web, puis donner la réponse à Claude (`--import`, puis script sans option, compilation, APK).
- [x] P4. (fait le 2026-12-08 avec l'accord du propriétaire : migration appliquée en production, version `20261208054442` ; fichier renommé pour correspondre) S28 en production.
- [ ] P14. **[propriétaire]** S28 : installer le nouvel APK et essayer à deux téléphones avec deux comptes (créer une famille, inviter, liste et planning communs, quitter avec copie ou à vide ; un groupe et une recette partagée).
- [x] N9. (fait le 2026-12-08, demande du propriétaire) Courses : bouton « Vider la liste » en bas de la liste, avec confirmation (« pour toute la famille » si la liste est partagée) ; les articles cochés vont dans Mon frigo si le réglage est actif. À essayer sur le téléphone.
- [x] N10. (fait le 2026-12-08 : écrans Courses et Planning relus à l'ouverture, puis toutes les 15 s dans une famille tant qu'ils sont affichés, et « tirer pour actualiser » (`LiveRefresh`, `LiveRefreshBox`, `SyncCoordinator.refresh`) ; seules les tables de la famille sont relues ; reste possible plus tard : canal Realtime) **[seul]** S28 : les changements des autres membres (liste, planning) n'arrivent qu'au prochain sync (retour dans l'application, après une écriture, toutes les 6 h). À faire : sync à l'ouverture des écrans Courses et Planning, « tirer pour actualiser », puis canal Realtime de la liste de la famille (`partage-foyer.md` §6.5).
- [x] N11. (fait le 2026-12-08, demande du propriétaire) Collections : la vignette montre les photos des 4 recettes les plus cuisinées de la collection (mosaïque de 1 à 4 photos, titre sur un dégradé) au lieu de l'emoji ; choix refait à chaque lancement de l'application (`CollectionCovers`, tests `CollectionCoversTest`). Sans photo : teinte et emoji comme avant. À essayer sur le téléphone.
- [ ] P5. **[propriétaire]** Rappel demandé : idée d'un deuxième palier payant « premium » (groupes, plus de liberté dans l'IA). Rien à décider avant qu'il en reparle.
- [ ] P6. **[propriétaire]** (2026-12-14 : forme décidée, abonnement mensuel + annuel ; code en B1 ; restent les prix et `offre-payante.md` §4) Offres payantes et Play Billing, limite de 3 vidéos par mois (quand l'abonnement existera), texte Play Store « Vos recettes vous appartiennent », conditions de TikTok et Instagram.
- [x] P7. (remplacé par P17, fait le 2026-12-09) **[propriétaire]** Bouton de connexion Google : code prêt, client OAuth Android à créer pour l'App ID Faitout.
- [ ] P8. **[propriétaire]** Play Console : déclarer le service de premier plan de type `dataSync` (analyse appli fermée) avant publication.
- [ ] P9. **[propriétaire]** Recette de test « Gâteau au yaourt de Mamie » dans sa bibliothèque : lui demander avant de la supprimer.
- [ ] P10. **[propriétaire]** Licence ODbL du fichier des prix : à décider avec la publication du dépôt (`prix-estimes.md` §8).
- [x] P11. (2026-12-08 : copie ponctuelle faite ; une collection qui suit l'étiquette reste possible si le propriétaire la veut) **[propriétaire]** S32 (collection depuis une étiquette) : copie ponctuelle ou collection qui suit l'étiquette ? La conception peut être préparée seul, sans trancher.
- [ ] P12. **[propriétaire]** Recettes de L'Académie du Goût (extraction sous contrat, programme hors du dépôt : `C:\Users\loic4\Desktop\academie-du-gout`) : leur intégration à Faitout n'est pas décidée. Ne pas toucher au programme d'extraction ni à son rythme.
  2026-12-12 : décision de remplir la Communauté avec ces recettes, reformulées par Claude dans le chat (sans
  API d'IA). Analyse de l'échantillon : `C:\Users\loic4\Desktop\academie-du-gout-reformulees\ANALYSE.md`
  (21 % des recettes extraites ont des étapes tronquées par l'extraction ; intertitres d'ingrédients perdus).
  Consigne du propriétaire (2026-12-12, soir) : ne garder que les recettes intactes (le scraping est corrigé
  ailleurs), trier les plus courantes et essentielles, les reformuler un peu plus classiquement en gardant leur
  esprit, détailler les étapes ; une centaine ce soir ; relecture, retouche et publication depuis la console.
  Fait le 2026-12-12 : **lot-01 = 102 recettes** dans `academie-du-gout-reformulees\lot-01` (brouillons dans
  `brouillons/01.txt` à `12.txt`, construits et vérifiés par `tools/communaute-lot/construire.ts`, voir son README).
  Choix par défaut appliqués faute de réponse : français seulement ; aucune photo publiée (celle de la source est
  copiée pour comparer) ; `source_name` « L'Académie du Goût », lien vers la page, « D'après une recette de X »
  quand l'auteur est un chef ; auteur = l'administrateur qui publie (pas de quota, publication VERIFIED).
  Écartées à la lecture car tronquées : galettes de sarrasin, ratatouille, gratin de légumes d'été, lapin aux
  pommes, escalope milanaise, risotto aux Saint-Jacques, soufflé au fromage, brioche Hokkaido, haricots noirs ;
  écartées car trop techniques : tomates mozzarella (siphon), crêpe soufflée, pain perdu Grolet, crème Chiboust.
  Console : page « Lots à relire » (`web/admin/src/pages/Lots.tsx`, Chrome ou Edge : ouvre le dossier du lot,
  retouche écrite dans le fichier, « Publier » par la fonction `admin`, actions `community_candidates` et
  `community_import` dans `supabase/functions/admin/community.ts`). Fonction `admin` v3 déployée et console
  poussée le 2026-12-12 (accord du propriétaire). 2026-12-13 (demande du propriétaire) : plus de fenêtre de
  confirmation, sélection multiple (Maj+clic) et actions groupées (publier, écarter, remettre à relire),
  raccourcis clavier (touche « ? »), plat « automatique » (même nom ou très proche, sinon nouveau plat) retenu
  dans le fichier. Photos : lot publié sans photo ; le propriétaire voudrait des photos non libres, refusé
  (droit d'auteur) ; pistes : photos libres CC BY/BY-SA créditées, autorisation écrite de L'Académie du Goût
  pour ses photos, images IA. Reste : relire et publier le lot depuis la console.
- [ ] P13. **[propriétaire]** Recherche web automatique `--web` (Gemini) : vérifier les conditions de « Grounding with Google Search » (conservation des résultats) avant tout usage ; le propriétaire préfère pour l'instant passer par un chat (P3).
- [ ] UI3. **[seul, 2026-12-21]** Étiquettes et nutrition de la fiche recette (« la partie de l'IA avancée […] va être à
  revoir »), branche `claude/project-thread-ufe20m`. La carte « IA avancée », qui repoussait les ingrédients, disparaît.
  Étiquettes : sous le titre, repliées après 5 puces (« +4 »), régimes montrés s'ils ne sont pas contredits, puce
  « Proposer des étiquettes » / « Compléter » à la suite, ajout annulable (`RecipeTags.kt`). Nutrition : sous les
  ingrédients et le prix, calories, répartition de l'énergie, fibres et remarque (`NutritionCard.kt`), calories
  rappelées au-dessus du titre. L'estimation suit les ingrédients et les portions, plus la date de modification
  (ajouter une étiquette ou une photo la perdait et la faisait repayer). Même refonte sur le site. Écrans dessinés
  par `DetailScreenshotTest`, joints aux APK de la CI (`ecrans-telephone-….zip`).
- [ ] IM2. **[seul, 2026-12-22]** Quantités décalées d'une ligne à l'import d'un lien (demandé par le propriétaire,
  cuisses de canard à l'orange de petitsplatsentreamis.com). La page écrit le nom puis la quantité (« oranges – 3 ») et
  n'a pas de fiche schema.org exploitable ; `parse-recipe` mettait tout le texte bout à bout, et l'IA lisait
  « 4 oranges, 3 porto… ». Le texte envoyé garde maintenant une ligne par puce, ligne de tableau ou paragraphe
  (`parse-recipe/text.ts`), et la consigne interdit de prendre la quantité de la ligne voisine. Déployé le
  2026-12-22 (v26, puis v27 et v28 avec IM3). **[propriétaire]** Réimporter ce lien.
- [ ] IM3. **[seul, 2026-12-22]** Passe d'essai proche du réel de tous les imports, systématique dans la CI (demandée par
  le propriétaire). `parse-recipe/essais/pages.ts` : une page imitée par façon d'écrire une recette ; `essais.yml` les
  lance à chaque demande de fusion, avec tous les tests Deno (jamais lancés en CI jusque-là) et l'analyse sans IA du
  téléphone. Défauts trouvés et corrigés : entités et balises HTML dans les fiches, JSON-LD invalide, quantité après le
  nom dans une fiche, nom de l'auteur pris pour titre et étapes collées (microdata), grilles `<div>` et `<dl>`, pages en
  windows-1252, « c. à soupe » et « cuil. à soupe » non reconnus (application et site : nouvel APK nécessaire).
  `essais-ia.yml` rejoue les mêmes cas avec la vraie IA, par la fonction `ci-relay` (identité signée par GitHub, aucune
  clé dans GitHub) : 36 essais réussis sur 36, `parse-recipe` v28 déployée le 2026-12-23. Constat : Mammouth
  refuse tous les appels (budget à 0), chaque lecture passe donc par Gemini. **[propriétaire]** Recharger Mammouth ou
  s'en passer. Tout défaut
  d'import signalé = une page ajoutée dans `pages.ts` avant la correction.
- [ ] SQ1. **[seul, 2026-12-24]** Quantités des étapes liées à la liste d'ingrédients (demandé par le propriétaire : « il faut
  un placeholder avec la quantité réelle présente dans la liste d'ingrédients, pas un truc en dur »). `StepQuantities`
  (Kotlin) et `web/shared/stepQuantities.ts`, mêmes cas dans `shared/src/test/resources/step_quantities.json`.
  À l'affichage (fiche, mode cuisine et lecture à voix haute, montre, partage, livre, Communauté, site), la quantité
  citée est calculée depuis la liste pour le nombre de personnes choisi ; à l'enregistrement, elle suit une quantité
  modifiée. Le texte enregistré reste une phrase (pas de code dans les étapes) : rien à migrer. Dans le doute, le
  texte ne change pas. Pas fait : la séance de batch cooking, qui n'adapte aucune quantité au nombre de personnes.
- [ ] UI4. **[seul, 2026-12-24]** Page de la recette en cours refaite (demandé par le propriétaire : « agrandir largement la
  place que ça prend, repenser un peu l'interface »). Plein écran au lieu d'une feuille aux deux tiers ; texte de l'étape
  plus gros quand il est court ; minuteur et boutons agrandis ; ingrédients de l'étape en carte (quantité, nom) ; aperçu de
  l'étape suivante ; bouton « Ingrédients » (toute la liste et le nombre de personnes, la fiche n'étant plus visible
  derrière) ; téléphone couché en deux colonnes. Écrans dessinés par `CookingScreenshotTest`. Site : déjà en plein écran.
  Retour du 2026-12-24 : la recette démarrait pour le nombre d'origine, pas pour celui choisi sur la fiche (corrigé, et les
  deux restent liés) ; nombre de personnes modifiable directement sur l'écran, appli et site.
- [ ] FR1. **[code fait]** (demandé le 2027-01-01) « Ajouter aux courses » depuis une recette, application et site :
  les ingrédients cochés (déjà à la maison) sont rangés dans Mon frigo, les autres partent dans la liste ; tout
  coché = tout au frigo. Suit le réglage « Mon frigo dans les courses ». Reste : essai sur le téléphone.
- [ ] RV1. **[seul, 2026-12-31]** Atelier de la recette (demandé par le propriétaire : « une fonctionnalité de review de la
  recette ou de modification d'une recette à partir d'une discussion. Évidemment fonctionnalité premium »). Sur la fiche,
  « Avis et modifications avec l'IA » : discussion, changements montrés avant / après, annulables un par un, puis
  enregistrés dans la recette (rétablissable juste après) ou dans une copie. Serveur : `recipe-ai` « revise »
  (`docs/contrat-ia.md`), protégé comme l'IA avancée. Application : `RecipeRevisions` (partagé), `RecipeWorkshop.kt`.
  `recipe-ai` v19 en production le 2026-12-31. Restes : **[propriétaire]** essai sur le téléphone ; site web.
- [ ] UI1. **[propriétaire]** Refonte de l'interface du téléphone (demandée le 2026-12-13, branche
  `claude/project-thread-iyx4h6`, non fusionnée) : palette « papier » chaude, boutons pilule, barre d'onglets
  flottante, transitions, bibliothèque (en-tête d'accueil, cartes photo), fiche recette (photo haute, frise des
  étapes), en-têtes d'onglets en grand. Écrite sans compilateur (dépôt Maven de Google inaccessible depuis le
  cloud ce soir-là) : lancer `./gradlew ktlintFormat assembleDebug check`, essayer sur le téléphone, puis
  décider de la fusion. Le site web (`web/`) n'a pas été touché. 2026-12-14 : compilée sur le PC (APK livré) ;
  ajouts : connexion en dégradé, réglages avec pastilles d'icônes, planning avec pastille du jour, frigo.

- [ ] NR1. **[code fait ; déploiement : propriétaire]** (demandé le 2027-01-01) Notes de la recette, hors des étapes :
      conseils, astuces, variantes, conservation (`recipes.notes`, 4 000 caractères). Elles suivent la recette (fiche,
      éditeur, partage, fichier, livre PDF, Communauté, famille) et n'apparaissent pas pas à pas en cuisine ; « Mes
      notes » (`user_recipe_state.personal_notes`) restent privées. Import : analyse sans IA (`LocalRecipeNotes.kt` =
      `web/shared/localParse.ts`), fiches des sites et IA (`parse-recipe/notes.ts`, règle 6 de `prompt.ts`).
      **Ordre en production** : migration `20270101225142_recipe_notes.sql`, puis `parse-recipe`, `community-publish` et
      `admin`, puis seulement l'application et le site (sans la colonne, leur synchronisation des recettes échoue).
      Ne pas déployer `recipe-ai` depuis cette branche (PR 22). Reste : les « Note : … » déjà rangées dans la
      description d'anciennes recettes y restent ; rien sur la montre.
- [ ] EP1. **[code fait ; essai et fusion : propriétaire]** (demandé le 2027-01-01) Recettes épinglées « à faire » : bouton
      « Épingler » sur la fiche et dans la sélection, tableau « À faire » en tête de la bibliothèque, question « La
      désépingler ? » à « Terminer la recette » avec « Ne plus demander » (retient la réponse ; réglage de l'appareil dans
      les Réglages : demander, désépingler, garder). Application et site. Épingle synchronisée :
      `user_recipe_state.pinned_at`, Room version 6.
      **Ordre en production** : migration `20270101225137_pinned_recipes.sql` (appliquée le 2027-01-01, avec NR1), puis
      l'application et le site. Reste : rien sur la montre (une recette terminée à la montre garde son épingle).
- [ ] CS1. **[code fait ; essai : propriétaire]** (demandé le 2027-01-01, « Repas de fête, c'est absurde ») « Ce
      soir ? » logique, application, widget et site. Règles communes sans réseau (`TonightRules` =
      `web/shared/tonight.ts`) : plat ou soupe, repas de fête seulement les 24, 25 et 31 décembre, de saison, 90 min au
      plus du lundi au jeudi et 150 du vendredi au dimanche, régimes du foyer, copies d'un plat une seule fois,
      ingrédient principal varié. Puis l'IA choisit et dit pourquoi, une fois par jour et par appareil, parmi 36
      recettes de la bibliothèque et 24 plats de la Communauté (fonction `suggest`, une unité du quota, IA avancée
      seulement) ; sans réponse, les règles seules. Même fonction pour « Proposer la semaine » du planning (un plat
      adapté à chaque jour vide, vérifié et complété par `WeekPlanner`) et, une fois par semaine, pour « Pour vous » et
      « Cette semaine » de la Communauté (demandé le même jour). Le planning ne pioche que dans la bibliothèque.
      `suggest` v1 en production le 2027-01-01 (accord du propriétaire). Reste : essai sur le téléphone.

## Bloc 24 — Sites web : site public, espace connecté, console d'administration (demandé le 2026-12-08)

> Conception : `site-web.md` (décisions du propriétaire du 2026-12-08). Mise en ligne : `docs/site-web.md`.
> Code : `web/` (Vite + React + TypeScript, Deno en local). Remplace N8 (lien d'invitation https).

- [x] W1. (fait le 2026-12-08) Fondations `web/` (deux sites, client Supabase commun, polices et logo de
      l'application, en-têtes de sécurité Cloudflare) ; site public : accueil FR/EN, `/join/<code>`, pages
      légales reprises de `docs/site/` à la compilation. Tests Deno : `web/shared/invitation_test.ts` (4).
- [x] W3. (codé et essayé en local le 2026-12-08 ; en production le 2026-12-09) Console d'administration :
      migration `20261208231400_admin_web.sql` (`admin_require` = admin + aal2, journal non modifiable,
      tableau de bord, utilisateurs, Communauté, IA, journal ; jamais le contenu des recettes privées),
      pgTAP `admin_web.test.sql` (22) ; Edge Function `admin` (bloquer, débloquer, réinitialiser le mot de
      passe, supprimer ; CORS limité à `ADMIN_ORIGIN`), tests Deno (9) ; site `web/admin` (connexion +
      TOTP, déconnexion après 30 min, données fictives en local sans `.env.local`).
- [ ] P15. **[propriétaire]** Fait le 2026-12-09 : projets Pages `smartrecipes` (https://smartrecipes.pages.dev)
      et `mijote-console-hlj5kp` (https://mijote-console-hlj5kp.pages.dev), variables, chemins surveillés,
      aperçus de branches coupés (console), anciens déploiements supprimés. Supabase fait le 2026-12-09 :
      redirection `https://smartrecipes.pages.dev/app/**`, secrets `ADMIN_ORIGIN` et `SITE_URL` (CORS vérifié :
      console acceptée, autre origine refusée), TOTP activé. Reste : Access devant la console (par Zero Trust :
      pages.dev n'est pas une zone du compte). À savoir : le « Site URL » d'Auth vaut encore `http://localhost:3000`
      (valeur par défaut) : les liens des e-mails sans redirection y mènent ; à régler avec W4 (`/app/reset`).
- [x] P16. (fait le 2026-12-09 avec l'accord du propriétaire) Migration appliquée en production, version
      `20261208231400` (fichier renommé pour correspondre) ; fonctions `admin` (v1) et `delete-account` (v6,
      `errors.ts` partagé) déployées ; vérifié : `admin` → 403 sans administrateur, `delete-account` → 401.
- [ ] P17. Connexion Google (remplace P7). Partie propriétaire faite le 2026-12-09, sur le Gmail dédié à
      l'application (projet Google Cloud `mijote-517123`) : clients MijoteWeb (redirection
      `https://gddlqvgzoyixfzxctmyq.supabase.co/auth/v1/callback`) et MijoteAndroid
      (`io.github.loic_lemarchand.mijote`, SHA-1 debug `FF:6E:4B:D4:43:7B:76:B2:5E:DF:E1:9D:32:C6:2B:20:5A:53:5B:87`),
      écran d'accueil (liens du site) publié « En production », fournisseur Google activé dans Supabase (les deux
      identifiants), `GOOGLE_WEB_CLIENT_ID` de `local.properties` mis à jour. Bouton « Continuer avec Google » fait le 2026-12-09
      (`GoogleSignIn.kt` : Credential Manager, nonce SHA-256 ; tests `GoogleSignInTest`, `LoginViewModelTest`,
      `LoginScreenTest`). À essayer sur le téléphone avec l'APK debug (la SHA-1 debug est déclarée).
      Reste **[propriétaire]**, à la publication : 2ᵉ client Android avec la SHA-1 de la signature Play.
- [x] P18. (fait le 2026-12-09 : mijote.app.sr@gmail.com, choisie par le propriétaire ; région eu-west-1 remplie. Restent [NOM DU RESPONSABLE] et [ADRESSE POSTALE — facultative]) **[propriétaire]** Adresse de contact pour les pages légales (`[CONTACT_EMAIL]`, dont la page de
      suppression de compte exigée par Google Play).
- [ ] P23. **[propriétaire]** Nom « Faitout » (choisi le 2027-01-02, « Mijote » étant déposé par un tiers). Le dépôt est
      renommé ; restent hors du dépôt : clients OAuth Android au nouvel identifiant
      `io.github.loic_lemarchand.faitout` (et `.cloud`) et nom de l'écran de consentement Google, objet et texte des
      e-mails Supabase s'ils citent l'ancien nom, adresse de contact `mijote.app.sr@gmail.com`, projet Cloudflare de
      la console. À l'accord du propriétaire : redéployer `verify-purchase` et `parse-recipe`, puis l'audience de
      `ci-relay` (`mijote-essais-import`) en même temps que `relais.ts`. INPI : voir `docs/release.md` §3.
- [ ] P20. **[propriétaire, avant la publication]** SMTP externe dans Supabase (Authentication › Emails › SMTP Settings ; Brevo ou Resend, offre gratuite ; expéditeur : l'adresse de contact de P18 ; vous tapez vous-même le mot de passe SMTP). Sans lui, Supabase n'envoie les e-mails de confirmation d'inscription et de mot de passe oublié qu'aux membres de l'équipe du projet, 2 par heure (`docs/production-settings.md` §2, `release.md` n° 20).
- [x] P21. (fait le 2026-12-09 par Claude, à la demande du propriétaire ; vérifié après rechargement) **[propriétaire, production]** Supabase › Authentication › Sign In / Providers › « Allow manual linking » : activer (N22). `docs/production-settings.md` §2, n° 3 bis.
- [ ] P22. **[propriétaire, faisable maintenant]** (demandé le 2026-12-14) Domiciliation d'entreprise : contrat avec une société de domiciliation agréée, pour une adresse professionnelle publique (SIRET, mentions légales, statut « professionnel » DSA de Play Console) sans exposer le domicile. Préalable à la micro-entreprise (`release.md` n° 41 bis, `docs/demarches.md` A.8).
- [ ] P19. **[propriétaire]** (audit N1, tâches 36 et 39) À décider, non faits : ordre des collections, couleur ou
      couverture choisie, collections intelligentes (filtre enregistré) ; plusieurs listes de courses (une seule
      aujourd'hui, partagée avec le foyer) ; unités impériales (N16 : conversions oz, lb, cups à concevoir si l'application vise les États-Unis).
- [ ] W2. **[seul]** Partage d'une recette par lien (`site-web.md` §4) : migration + pgTAP, page `/r/<jeton>`,
      aperçu dans les messageries, bouton dans l'application, App Links (`/r/`, `/join/`) — empreinte de la
      clé de signature à demander au propriétaire.
- [ ] W4. **[seul]** Espace connecté, lecture : connexion, recettes, fiche, collections, liste, planning, famille.
- [ ] W5. **[seul]** Espace connecté, écriture : recettes (créer, modifier, importer), collections, liste,
      planning, compte (CORS des fonctions appelées par le site).
- [ ] W6. **[seul]** Site = application (`site-web.md` §3 bis), bibliothèque : tri, recherche (ingrédients), filtres, « Pour mon foyer », grille/liste, tout afficher, « Ce soir ? », sélection multiple, étiquetage, collection depuis un filtre.
  - 2026-12-09 : codé (`web/shared/library.ts`, `archive.ts`, `ids.ts` avec les cas des tests Kotlin ; écran `Library.tsx`), à vérifier connecté. Export `.smartrecipes` au même format que l'application ; liens collection-recette avec l'identifiant déterministe de l'application. Restent dans d'autres lots : « Publier » de la sélection (W15), bouton « Mon frigo » (W14), recettes en cuisson (W10). L'étiquetage IA attend CORS sur `recipe-ai` (déploiement à autoriser).
- [ ] W7. **[seul]** Site = application, fiche : favori, note, mes notes, ajouter aux courses, coût, photo, IA avancée, partage, export, communauté.
  - 2026-12-13 : codé (`web/shared/pricing.ts`, `shopping.ts`, `share.ts`, `freephotos.ts`, avec les cas de CostEstimatorTest, ShoppingListMergerTest, RecipeShoppingTest, PlainTextShareTest, PersonalNotes, WikiMatchTest ; écran `Recipes.tsx` + `RecipeParts.tsx`, données `detail.ts`, images `photos.ts`), à vérifier connecté. Favori, note et notes dans `user_recipe_state` (id déterministe) ; courses fusionnées dans LA liste ; prix saisis et réglage « par rapport à la moyenne » gardés dans le navigateur ; photo en WebP (Safari ne sait pas l'écrire : message) ; photo libre Wikipédia puis Openverse (CSP du site élargie à ces hôtes) ; signalement d'un résultat de l'IA (`report_ai_result`). **À déployer avec l'accord du propriétaire** : `recipe-ai` avec CORS (nutrition, étiquettes, illustration depuis le site). Restent dans d'autres lots : « Publier » et pseudo (W15), Mon frigo dans les courses (W11/W14), « Améliorer avec l'IA » (analyse locale, W10), clic sur une étiquette ou une variante (W6/W15).
- [ ] W8. **[seul]** Site = application, mode cuisine : minuteurs, alarme, reprise, assistant, mains libres, terminer.
  - 2026-12-13 : codé (`web/shared/kitchen.ts` avec les cas de TimerDetectorTest, StepIngredientsTest, VoiceCommandsTest, CookingClockTest ; panneau `Cooking.tsx`, état et mini-barre `kitchen.tsx`), vérifié sur une maquette sans compte, à vérifier connecté. Étape en grand (boutons, ← →, glisser), ingrédients de l'étape avec quantités aux portions, minuteurs en temps absolu gardés dans le navigateur (plusieurs, pause, +1 min), alarme (bips, titre de l'onglet, notification du navigateur si permise ; sur Android sans service worker : son seulement), écran allumé (Wake Lock), progression écrite dans `user_recipe_state` 2 s après le dernier changement et reprise (« Reprendre à l'étape N », même depuis le téléphone), « Terminer » = `cook_events` (device `PHONE` : la contrainte n'accepte que PHONE/WEAR) + `last_cooked_at`, assistant `recipe-ai` « ask » (mode IA avancée ; attend le déploiement de `recipe-ai` avec CORS), mains libres avec la reconnaissance vocale du navigateur (Chrome, Edge, Safari ; `Permissions-Policy` du site : micro autorisé pour le site lui-même).
- [ ] W9. **[seul]** Site = application, éditeur : saisie par lignes comme l'application.
  - 2026-12-13 : codé (`web/shared/quantity.ts` = QuantityParser, `web/shared/editor.ts` = LineListEditing + RecipeDraftMapper, avec les cas de QuantityParserTest et RecipeEditorLogicTest ; écran `RecipeEdit.tsx`), vérifié sur une maquette sans compte, à vérifier connecté. Une ligne par ingrédient ou par étape, collage de plusieurs lignes (puces et numéros d'étapes retirés), Entrée coupe la ligne, « Pâte : » = section, déplacer (glisser, flèches, Alt + ↑ ↓), supprimer, étiquettes une à une avec suggestions, saisie gardée dans l'onglet (sessionStorage) et « Abandonner les modifications ? » en quittant. Une ligne inchangée garde l'ingrédient d'origine ; une ligne modifiée est analysée (quantité, unité, nom) ; le minuteur d'une étape est lu dans son texte (plus de champ « minuteur »).
- [ ] W10. **[seul]** Site = application, import : texte, lien, images, vidéo, fichier, analyse simplifiée, cuissons.
  - 2026-12-13 : en partie codé (`Import.tsx`, `importing.ts`), vérifié sur une maquette sans compte. Fait : onglets Lien, Texte (`parse-recipe` TEXT), Photos (6 au plus, réduites en JPEG ; pages d'une recette, ou « une recette par photo » enregistrée directement), Vidéo (6 images extraites dans le navigateur, CSP `media-src blob:`), Fichier `.smartrecipes` (aperçu, doublons décochés, difficulté, régimes et photo gardés). Restent : analyse simplifiée sans IA (port de LocalRecipeTextParser), fichiers Paprika et CSV, recettes « en cuisson » (le site attend la réponse au lieu de créer une tâche).
  - 2026-12-14 : analyse simplifiée sans IA faite (`web/shared/localParse.ts`, port de LocalRecipeTextParser et AutoTags, avec les 15 cas de LocalRecipeTextParserTest). Texte collé : l'IA d'abord ; IA injoignable (indisponible, délai, réseau, quota) → analyse locale ; réponse inutilisable → seulement une analyse locale complète ; « aucune recette » reste final. L'éditeur montre « Analysée sans IA » et « Améliorer avec l'IA » (relance `parse-recipe` sur le texte d'origine). Vérifié sur une maquette sans compte. Restent : fichiers Paprika et CSV, recettes « en cuisson ».
  - 2026-12-14 : fichiers Paprika et CSV (`web/shared/foreign.ts`, cas de ForeignRecipesTest) et recettes « en cuisson » (`cuissons.tsx`) faits. Une cuisson à la fois, enregistrée directement ; texte, lien et fichier gardés dans le navigateur (reprise après rechargement), images en mémoire seulement (cuisson marquée interrompue). Boutons « Cuisiner en arrière-plan » (lien, texte), « une recette par photo » et fichiers d'autres applications passent par les cuissons ; fichiers : analyse locale d'abord (pas de quota), l'IA seulement si besoin. Liste en tête de la bibliothèque et de l'import (prête / ratée : relancer, supprimer). Vérifié sur une maquette sans compte.
- [ ] W11. **[seul]** Site = application, courses : ajouter des recettes, modifier, ordre des rayons, ranger avec l'IA, coût, partager.
  - 2026-12-13 : en grande partie codé (`web/shared/listing.ts` = ManualEntry, EditShoppingItem.editText, AisleOrder, PlainTextShare.shopping, avec leurs cas de test ; écran `Shopping.tsx`), vérifié sur une maquette sans compte. Fait : saisie « 500 g de farine » (quantité, unité, nom séparés), modifier un article (rayon recalculé si le nom change, article devenu manuel), ajouter des recettes (fusion dans LA liste, à leurs portions), ordre des rayons gardé dans le navigateur, nombre d'articles et coût estimé (détail et « Je paie plutôt… »), partager (feuille de partage du système, sinon copie dans le presse-papiers). Reste : « Ranger avec l'IA » (`tidy-shopping-list` n'a pas le CORS du site : à déployer avec l'accord du propriétaire), Mon frigo (articles retirés gardés, W14).
  - 2026-12-14 : « Ranger avec l'IA » fait (`applyTidy` dans `web/shared/listing.ts`, cas de TidyShoppingListTest ; `tidyList` dans `data.ts`), `tidy-shopping-list` ayant le CORS en production. Vérifié sur une maquette sans compte.
- [ ] W12. **[seul]** Site = application, planning : portions, proposer la semaine, liste de la semaine, nutrition, batch cooking.
  - 2026-12-13 : codé (`web/shared/planning.ts` = WeekPlanner, FridgeMatcher + Jaro-Winkler, PlanShopping, WeekNutrition, BatchCooking, avec les cas de WeekPlannerTest, FridgeMatcherTest, SyncPlanShoppingTest, WeekNutritionTest, BatchCookingTest ; `ids.ts` : `planWeekId` = UUID.nameUUIDFromBytes de WeekPlanStore, MD5 maison car WebCrypto n'a pas MD5 ; écran `Planning.tsx`, données `planData.ts`), vérifié sur une maquette sans compte, à vérifier connecté. Portions de chaque repas (− +), « Proposer la semaine » (jours vides à venir, annulable), « Créer la liste de courses » puis la liste suit le planning (`meal_plan_weeks`, même ligne et même contribution que l'application ; mise à jour 0,8 s après le dernier changement), nutrition de la semaine (estimations gardées dans le navigateur ; « Estimer » attend `recipe-ai` avec CORS), batch cooking (étapes par phase, cases, minuteurs du mode cuisine). Pas encore : Mon frigo retiré des courses de la semaine (W14).
  - 2026-12-14 : vérifié, « Mon frigo » est déjà retiré de la liste de la semaine (`inFridge` dans `planData.ts`) ; plus rien d'ouvert ici.
- [ ] W13. **[seul]** Site = application, collections : remplir avec une étiquette, livre PDF, collections intelligentes.
  - 2026-12-13 : codé, vérifié sur une maquette sans compte. Créer une collection remplie avec les recettes d'une étiquette (`Collections.tsx`), livre de recettes (`Cookbook.tsx`, `/app/collections/:id/book`) : page de titre puis une recette par page (photo, repères, ingrédients groupés, étapes), « Imprimer ou enregistrer en PDF » avec la mise en page `@media print` (A4). Collections intelligentes : l'application n'a pas d'écran pour elles (seulement la colonne `smart_filter` et le réglage `smart_collections_enabled`), rien à reprendre ; le site continue de les masquer.
- [ ] W14. **[seul]** Site = application, Mon frigo.
  - 2026-12-13 : codé (`web/shared/fridge.ts` = Pantry + saisie et suggestions de FridgeViewModel, avec les cas de PantryTest ; `matchFridge` dans `planning.ts` ; écran `Fridge.tsx`, onglet « Mon frigo », données `fridgeStore.ts`), vérifié sur une maquette sans compte. Aliments en puces gardés dans `user_preferences.fridge_items` (synchronisés avec l'application), suggestions tirées des ingrédients de la bibliothèque, correction d'un aliment, recettes classées par ingrédients manquants, « Ajouter les manquants aux courses ». Réglage « Mon frigo dans les courses » (navigateur, actif par défaut) : ce qui est dans le frigo ne part pas dans la liste (fiche, ajout de recettes, planning) et les articles cochés retirés y sont rangés. Restent dans l'application : photo du frigo et recette inventée par l'IA (fonctions sans CORS du site).
  - 2026-12-14 : photo du frigo (`recipe-ai` pantry, aliments douteux en orange) et recette inventée (`recipe-ai` generate, en cuisson comme dans l'application) faites ; visibles si l'IA avancée est activée sur l'appareil. Vérifié sur une maquette sans compte.
- [ ] W15. **[seul]** Site = application, communauté (dont vérification et administration).
  - 2026-12-14 : codé (`web/shared/community.ts` = CommunityBrowseDtos, publicContent, CommunityErrorMapper, BlockedAuthors, CommunityCopies.attribution, avec les cas de CommunityBrowseDtosTest et CommunityDtosTest ; données `communityData.ts` ; écrans `Community.tsx`, `PublicRecipe.tsx`, `Review.tsx`, `Publish.tsx`, onglet « Communauté »), vérifié sur une maquette sans compte. Rechercher (catégories, recherche après 350 ms, filtres 30 min / Facile / ★ 4 / Non vérifiées, « Tout voir »), Découvrir (pour vous, populaires, nouvelles, invitation « À vérifier »), fiche publique (ajouter à mes recettes = `community_save` + copie FORKED « D'après @pseudo » + photo recopiée, note après l'ajout, signaler, variantes, masquer l'auteur sur ce navigateur), « À vérifier » (oui / non + raisons / passer), « Publier » sur la fiche (pseudo et règles au premier envoi, limite affichée, renvoyer / mettre à jour). Administration : reste dans la console (`web/admin`). **[propriétaire]** `community-publish` et `tidy-shopping-list` ont maintenant le CORS du site dans la branche (`withSiteCors`) ; à déployer depuis le PC (les `_shared` de la production sont plus récents que la branche, comme pour `recipe-ai`). Sans ce déploiement, « Publier » sur le site affiche « Connexion nécessaire ».
- [ ] W16. **[seul]** Site = application, famille et groupes : créer, rejoindre, renommer, retirer, quitter, recettes de groupe.
  - 2026-12-13 : codé (`householdData.ts` = SupabaseHouseholdRepository + CommunityCopies.attribution ; écrans `Family.tsx` et `SharedRecipe.tsx`), vérifié sur une maquette sans compte. Créer une famille ou un groupe, rejoindre avec un code (champ prérempli depuis `/join/<code>` → « Rejoindre depuis le site » → `/app/family?code=…`, retour au même endroit après connexion Google), renommer (responsable, 40 caractères comme la base), retirer un membre, inviter (message à copier ou partager), quitter en gardant une copie ou à vide, recettes d'un groupe (partager une des miennes, retirer), recette d'un autre membre en lecture seule (`household_recipe`) avec « Copier dans mes recettes » (FORKED, « D'après @pseudo », sans photo) ; repas des autres membres au planning ouvrent cette page. Au passage : `useText` mémorisé (un effet qui dépendait de `t` se relançait en boucle).
- [ ] W17. **[seul]** Site = application, compte : pseudo, IA, langue, appareils, Google, mot de passe, régimes, prix.
  - 2026-12-13 : codé (`web/shared/account.ts` = SignInMethods.hasPassword, GoogleLinkError, règles du pseudo, avec les cas de SignInMethodsTest et GoogleLinkTest ; données `accountData.ts` ; écran `Account.tsx` dans l'ordre de l'application), vérifié sur une maquette sans compte. Connexion : lier un compte Google (`linkIdentity`, retour sur `/app/account`, erreurs « déjà utilisé » / « indisponible » lues dans l'adresse), ajouter ou changer le mot de passe (`has_password` comme l'application). Pseudo public (`community_set_pseudo`). Mon foyer : régimes (`user_preferences.diet_flags`), Mon frigo dans les courses, « Mes prix par rapport à la moyenne » (−50 à +50 %, navigateur). IA avancée (navigateur, comme chaque téléphone). Langue du site (navigateur, français, anglais). Montres connectées (`device_sessions`, « Déconnecter » = `revoke_device_session`), lien Famille et groupes. **[propriétaire]** La liaison Google demande « Allow manual linking » dans Supabase (Authentication › Sign In / Providers) ; sinon le site affiche « pas encore disponible ». Pas de quota d'IA affiché (le site ne garde pas le compte de l'application).
- [x] PL1. (demandé le 2027-01-01) Planning : menu de choix des recettes avec recherche, étiquettes et tri (feuille commune
      `RecipePickerSheet` : planning, courses, collections, Communauté ; `RecipePicker` sur le site) ; « Ajouter au planning »
      sur la fiche (`PlanRecipeSheet`, 14 jours). La liste de courses suit aussi ces ajouts (`PlanShoppingUpdater`).
