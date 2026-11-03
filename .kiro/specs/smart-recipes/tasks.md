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

- [ ] 25. Implémenter `RealtimeSync` (abonnement `ON_START`/désabonnement `ON_STOP`, canal `user:{uid}`, merge sans avancer le curseur, backoff), `PeriodicSyncWorker` (6 h téléphone / 12 h montre), `SyncStatusStore` (`StateFlow<SyncStatus>`, `Pending(count)`, `Offline`, `Error(cause)`), `UnsentWritesVault` + `SignOutCoordinator` + `LocalDataWiper`. Tests : `TrustedClock` croissant, `SignOutCoordinator`/vault (push réussi/échec, réinjection, autre utilisateur, expiration), `InstallationId` conservé après wipe.
      Design : §7.5, §7.6, §7.7, §7.8, §7.9. Exigences : Ex. 4.1 à 4.3, Ex. 4.5, Ex. 4.8, Ex. 6.1 à 6.5, Ex. 11.2.
      Files: `shared/.../data/sync/{RealtimeSync,PeriodicSyncWorker,SyncStatusStore,UnsentWritesVault,SignOutCoordinator,LocalDataWiper}.kt`, tests associés
      Verify: `./gradlew :shared:test` — tests sync périodique / vault passent.
      **État :** Partiel. Fait : `SyncStatusStore`, `UnsentWritesVault`, `SignOutCoordinator`, `LocalDataWiper`. Reste : `RealtimeSync`, `PeriodicSyncWorker`.

- [ ] 26. Implémenter l'auth téléphone (`AuthRepository` : Credential Manager Google avec nonce, e-mail/mot de passe, reset) et l'écran de connexion `app` (bibliothèque navigation Compose à routes typées, pilotage par `SessionStatus`), avec le squelette d'app `app` (`MainActivity`, `SmartRecipesApp` `Configuration.Provider`, thème M3). Tests Compose : écran de connexion (validation locale, messages génériques).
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

- [ ] 31. Implémenter côté téléphone l'import URL : validation http(s) (`UrlNormalizer`), coller un lien, détection du presse-papiers (`onWindowFocusChanged`, SHA-256 déjà proposé), bannière « Importer le lien copié ? ». Tests : validation d'URL, non-reproposition.
      Design : §10.1 (presse-papiers), §10.2. Exigences : Ex. 13.5, Ex. 13.6, Ex. 13.12, Ex. 13.13.
      Files: `app/.../importing/{ClipboardDetector.kt}`, `app/.../ui/importing/*.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : `UrlNormalizer`, `ClipboardDetector`, `ImportRepository.parseUrl`. Reste : champ « coller un lien » et bannière presse-papiers dans l'écran d'import.

## Bloc 8 — OCR ML Kit (SDD §10.3 étape 8)

- [ ] 32. Implémenter l'import image/OCR : `OcrProcessor` (ML Kit Text Recognition v2, concaténation, repli image jointe si < 300 car.), `DocumentScannerLauncher` (ML Kit Document Scanner, sans permission caméra), branche `OCR` de `ImportWorker`, galerie `PickMultipleVisualMedia(≤10)`, extension `OCR` de `parse-recipe` (partie `inline_data`). Tests : OCR vide → `OCR_EMPTY`, repli image. `deno test` branche OCR.
      Design : §10.1, §10.2 (étape 1), §6.2 (OCR). Exigences : Ex. 13.4, Ex. 13.8 à 13.11, Ex. 14.5 à 14.7, Ex. 18.2.
      Files: `app/.../importing/{OcrProcessor,DocumentScannerLauncher}.kt`, `supabase/functions/parse-recipe/*` (OCR), tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` et `deno test` passent.

## Bloc 9 — Intent de partage Android (SDD §10.3 étape 9)

- [ ] 33. Implémenter `ShareReceiverActivity` (`ACTION_SEND` text/plain et image/*, `ACTION_SEND_MULTIPLE` image/*, copie des `Uri` dans le cache privé, routage URL vs texte vs image), notifications d'import (canal `imports`), écran « Imports en cours » (repli sans `POST_NOTIFICATIONS`). Tests : routage du contenu partagé.
      Design : §10.1, §2.3. Exigences : Ex. 13.1 à 13.4, Ex. 20.9 à 20.11.
      Files: `app/.../ShareReceiverActivity.kt`, `app/src/main/AndroidManifest.xml`, `app/.../importing/ImportNotifications.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : `ShareRouter` (+ tests). Reste : `ShareReceiverActivity`.

## Bloc 10 — Bibliothèque et recherche (SDD §10.3 étape 10)

- [ ] 34. Implémenter la bibliothèque téléphone : `ObserveLibrary` (filtres combinés, tris), liste/grille (choix DataStore, miniatures Coil via `RecipeImageFetcher`), recherche hybride (FTS Room immédiat + RPC `search_recipes` après 300 ms), « Mon frigo ». `RecipeImageFetcher` (Fetcher + Keyer Coil, URL signées). Tests Compose + use cases.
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
      Design : §11.4. Exigences : Ex. 25.1 à 25.11.
      Files: `app/.../collections/*.kt`, `shared/.../domain/usecase/collection/*.kt`, `shared/.../data/repository/CollectionRepositoryImpl.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : `CollectionRepositoryImpl` + use cases. Reste : écrans.

## Bloc 12 — Fiche recette et mode cuisine (SDD §10.3 étape 12)

- [ ] 37. Implémenter la fiche recette téléphone : image, infos, ingrédients par groupe, étapes, source cliquable (`CustomTabsIntent`), notes, historique, ajustement des portions + bascule unités (`QuantityFormatter`), édition complète (`origin` inchangé), création manuelle (`origin = CREATED`), partage texte/PDF (`TextExporter`, `PdfExporter`). Tests Compose + exporters.
      Design : §11.5, §10.5. Exigences : Ex. 26, Ex. 27.1, Ex. 28.1, Ex. 28.5.
      Files: `app/.../recipe/*.kt`, `app/.../editor/*.kt`, `app/.../export/{TextExporter,PdfExporter}.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : fiche simple, création manuelle (`origin = CREATED`), `EditRecipe`. Reste : portions/unités, édition dans l'UI, source, notes, partage texte/PDF.

- [ ] 38. Implémenter le mode cuisine téléphone (`CookingScreen` : une étape par page, `FLAG_KEEP_SCREEN_ON`, ingrédients de l'étape mis en évidence, cases d'ingrédients, `UpdateCookingProgress` anti-rebond 2 s, « Envoyer sur la montre » `StartCookingOnWatch`) et les minuteurs téléphone (`PhoneCookingTimerService` foreground `specialUse`, `PhoneTimerScheduler` AlarmManager, `TimerAlarmReceiver`, `BootReceiver`, canaux de notification). Tests : `TimerStateMachine`, anti-rebond, reprise après boot.
      Design : §12.1, §12.2, §11.5 (envoi montre), §16 D-5. Exigences : Ex. 27.2 à 27.9, Ex. 28.2.
      Files: `app/.../cooking/*.kt`, `app/.../timers/*.kt`, `app/src/main/AndroidManifest.xml` (permissions), tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.

## Bloc 13 — Liste de courses (SDD §10.3 étape 13)

- [ ] 39. Implémenter la liste de courses téléphone : `GenerateShoppingList` (sélection recettes + portions, `ShoppingListMerger`, `AisleClassifier`), affichage groupé par rayon, cochage (PATCH `is_checked`), ajout/édition/suppression manuels, « déjà dans le placard » (`in_pantry` + `pantry_staples`), plusieurs listes, partage texte. Tests use cases + Compose.
      Design : §11.6. Exigences : Ex. 29.1 à 29.5, Ex. 30.1 à 30.9.
      Files: `app/.../shopping/*.kt`, `shared/.../domain/usecase/shopping/*.kt`, `shared/.../data/repository/ShoppingRepositoryImpl.kt`, tests
      Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest` réussit.
      **État :** Partiel. Fait : `GenerateShoppingList`, `ShoppingListMerger`, `AisleClassifier`, `ShoppingRepositoryImpl`. Reste : écrans.

## Bloc 14 — Compte, préférences et RGPD (SDD §10.3 étape 14)

- [ ] 40. Implémenter l'écran compte/préférences (profil pseudo+avatar, unités, langue via `AppCompatDelegate`, portions, régimes, collections intelligentes, option presse-papiers), l'indicateur de sync + « Synchroniser maintenant », et le RGPD : `GdprExporter` (JSON paginé, images référencées + URL signée 7 j), suppression de compte (`delete-account`, confirmation « SUPPRIMER », `LocalDataWiper`), politique de confidentialité (HTML local fr/en). Tests : export, préférences.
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
      Design : §12.3 (navigation, fiche, recherche), §3.3 (lecture seule). Exigences : Ex. 71 à 73, Ex. 76 (reprise), Ex. 34.5, Ex. 34.6, Ex. 37.
      Files: `wear/.../ui/{home,recipe,search,collections}/*.kt`, `wear/.../navigation/*.kt`, `wear/.../theme/*.kt`, `wear/.../di/*.kt`, tests
      Verify: `./gradlew :wear:assembleDebug :wear:testDebugUnitTest` réussit.

- [ ] 46. Implémenter le mode cuisine montre et les minuteurs montre : `HorizontalPager` + couronne rotative, `FLAG_KEEP_SCREEN_ON`, mode ambiant (`AmbientLifecycleObserver`), `UpdateCookingProgress`, reprise (`cooking_active`), `WearCookingTimerService` (foreground `specialUse` + `OngoingActivity`), `WearTimerScheduler`, `WearTimerAlarmReceiver`, vibrations, `BootReceiver`. Tests : `TimerStateMachine` montre, reprise, aperçus ambiant.
      Design : §12.2 (montre), §12.3 (mode cuisine). Exigences : Ex. 74, Ex. 75, Ex. 76, Ex. 77.
      Files: `wear/.../ui/cooking/*.kt`, `wear/.../timers/*.kt`, `wear/.../ui/shopping/*.kt`, `wear/src/main/AndroidManifest.xml` (permissions), tests
      Verify: `./gradlew :wear:assembleDebug :wear:testDebugUnitTest` réussit.

- [ ] 47. Implémenter la Tile et la complication montre : `MainTileService` (`SuspendingTileService` Horologist, ProtoLayout M3, lecture Room, puces reprise/courses/favoris, `LaunchAction`, `last_viewed_recipe_id`, `freshnessIntervalMillis`), `TimerComplicationService` (`SHORT_TEXT`/`RANGED_VALUE`, `TimeDifferenceComplicationText`). Mise à jour après pull/minuteur. Tests disponibles + `docs/manual-tests.md`.
      Design : §12.2 (complication), §12.4. Exigences : Ex. 78, Ex. 79.
      Files: `wear/.../tile/MainTileService.kt`, `wear/.../complication/TimerComplicationService.kt`, `wear/src/main/AndroidManifest.xml`, `docs/manual-tests.md`, tests
      Verify: `./gradlew :wear:assembleDebug check` réussit.

## Bloc 16 — Finalisation

- [ ] 48. Vérification d'intégration finale : `./gradlew assembleDebug check` (ktlint, detekt, Konsist, tous les tests JVM/Robolectric/Compose) + `supabase test db` + `deno test` tous verts. Compléter la liste de contrôle bout-en-bout `docs/manual-tests.md` (connexion auto montre, hors ligne, minuteurs, Tile, scénarios Ex. 7 à 11) et vérifier les budgets de performance (démarrage < 2 s, import < 10 s, Ex. 39).
      Design : §14, §17. Exigences : Ex. 39, Ex. 40, Ex. 41, Ex. 42, Ex. 43.
      Files: `docs/manual-tests.md`, corrections éventuelles transverses
      Verify: `./gradlew assembleDebug check` && `supabase test db` && `deno test` réussissent intégralement.
      **État :** Partiel (2026-11-03). Fait : `assembleDebug check` vert, `deno test` 23/23, `supabase test db` 36/36. Reste : `docs/manual-tests.md`, budgets de performance.
```
