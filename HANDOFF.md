# SmartRecipes — Handoff / Current State and Remaining Tasks

> Factual document for another agent. No assumptions: only verified state and what remains.
> Sections marked "NOT VERIFIED" mean code that is written but was never successfully compiled/tested.

## 1. Project nature

- Multi-module Android project, Kotlin + Jetpack Compose. Gradle modules: `:app` (phone),
  `:wear` (Wear OS), `:shared` (domain/data/sync, Android library).
- Backend: Supabase (PostgreSQL + RLS, Auth, Storage, Deno Edge Functions, Realtime).
- AI: Google Gemini, called only from the `parse-recipe` Edge Function.
- Reference specs (source of truth):
  - `SDD.md` (product spec)
  - `.kiro/specs/smart-recipes/requirements.md` (EARS)
  - `.kiro/specs/smart-recipes/design.md` (design, §1-§9 present; §10+ not in the file)
  - `.kiro/specs/smart-recipes/tasks.md` (48 tasks)
  - `.kiro/specs/smart-recipes/features/FEAT-00X.json` (8 features, detailed `findings` field)

## 2. Environment (facts)

- OS: Windows. Shell: PowerShell. Build: `.\gradlew.bat` (NOT `./gradlew`).
- Gradle 9.6.0, AGP 9.4.1, Kotlin 2.2.20, KSP 2.2.20-2.0.4, Hilt 2.60, jvmToolchain(17).
- Room 2.7.1. supabase-kt **3.1.4** (BOM). Ktor 3.0.3 (OkHttp). Tink 1.15.0. DataStore 1.1.1.
- JVM tests: JUnit5 (`useJUnitPlatform`) + MockK + Turbine + Robolectric; Robolectric JUnit4 tests
  run via `junit-vintage-engine`.
- Robolectric requires `sqliteMode=NATIVE` (file `shared/src/test/resources/robolectric.properties`)
  because the legacy sqlite4java engine lacks the `unicode61` tokenizer used by the FTS index.
- Versions centralized in `gradle/libs.versions.toml`.
- `local.properties` (git-ignored) must contain: `sdk.dir`, `SUPABASE_URL`, `SUPABASE_ANON_KEY`,
  `GOOGLE_WEB_CLIENT_ID`. An empty key makes `SupabaseConfig.requireValid()` fail at startup.
- NOT INSTALLED on the dev machine: Docker, Supabase CLI, Deno. Direct consequence: the pgTAP tests
  and `deno test` have NEVER been run. The SQL and Edge Functions are written but not runtime-verified.

## 3. Observed verification process (important)

- Long Gradle builds (>2 min) were run BY THE USER (in Android Studio or the terminal), who pastes the
  logs. The agent does not run long builds itself.
- A cold Gradle build of this project can exceed 30 min (dependency downloads).

## 4. State of the 8 features (verified by user build unless noted)

| Feature | Topic | Status | Verification |
|---|---|---|---|
| FEAT-001 | Foundations + pure domain | completed | `:app`+`:wear`+`:shared` assemble OK; `:shared:test` 156 tests OK |
| FEAT-002 | Room cache (DB, DAO, FTS, LocalWriter, queue) | completed | `:shared:assembleDebug` + `:shared:test` 177 tests OK; schema v1 exported |
| FEAT-003 | Supabase backend (SQL 0001-0014, RLS, RPC, Storage) + Kotlin access | completed | Kotlin half OK via gradle. SQL + pgTAP WRITTEN, NOT RUN (no Docker) |
| FEAT-004 | Sync engine + phone auth + app skeleton | completed | `:shared:test` ~210 + `:app:assembleDebug`/`:app:test` OK |
| FEAT-005 | Import pipeline (parse-recipe + Android text import) | completed | `:app` OK. `deno test` WRITTEN, NOT RUN (no Deno) |
| FEAT-006 | Phone UX (favorites/collections/shopping/cooking/create-edit) | completed | `:app:assembleDebug`/`:app:test` OK (logic only, Compose UI deferred) |
| FEAT-007 | Account/preferences/GDPR + delete-account | completed | `:app` OK. `deno test` WRITTEN, NOT RUN |
| FEAT-008 | Full Wear OS + final integration check | pending | Core written+tested (see §6). Much remains (see §7) |

## 5. App at runtime (facts confirmed by the user)

- Email/password authentication: WORKS (user logged in against real Supabase).
- Real Supabase project: `gddlqvgzoyixfzxctmyq.supabase.co`. "Confirm email" disabled by the user in
  the dashboard (Supabase built-in email was not sending).
- Fix applied: `SupabaseClientFactory.normalizeUrl()` strips scheme, trailing `/`, AND any path
  segment (the user had pasted a URL with a `/sup` segment → 404). File:
  `shared/src/main/kotlin/com/smartrecipes/shared/data/remote/SupabaseClientFactory.kt`.
- Temporary diagnostic log added in `LoginViewModel` (tag `SmartRecipesAuth`) — to be removed.
- `GOOGLE_WEB_CLIENT_ID`: the user initially put their Gemini key there (MISTAKE). It must be an OAuth
  Web client ID (`...apps.googleusercontent.com`). The Gemini key is an Edge Function secret.

## 6. What is IMPLEMENTED and TESTED (logic)

In `:shared` (domain + data), everything compiles and tests pass:
- Domain: models, enums, normalization (QuantityParser, UnitCatalog, UnitConverter, TimerDetector,
  UrlNormalizer, TitleSimilarity, RecipeNormalizer), policies (VisibilityPolicy, RecipeValidator,
  WatchWritePolicy, ForkEvidence), ShoppingListMerger, AisleClassifier, FridgeMatcher,
  TimerStateMachine, TrustedClock, DeterministicIds (UUID v5).
- Local data: Room DB v1 (all entities, no @ForeignKey, deleted_at IS NULL on reads), FTS4 unicode61
  remove_diacritics=2, DAOs, LibraryQueryBuilder (parameterized), LocalWriter, PendingWriteQueue
  (coalescence, seq kept), SyncTable (per-table op registry).
- Sync data: Merger (pure LWW), SyncEngine (paginated pull 500, synced_at cursor, 2-min overlap,
  Mutex, push-then-pull), PushRunner (batches of 100, reject isolation, classification, 401 refresh),
  SyncStatusStore, UnsentWritesVault (Tink AEAD, 90 days), SignOutCoordinator, LocalDataWiper.
- Remote data: SupabaseClientFactory, DTOs (@SerialName snake_case, group_name↔group),
  PostgrestDataSource, FunctionsDataSource.parseRecipe, Storage/Realtime data sources,
  ImportErrorMapper, EncryptedSessionManager (Tink+Keystore), DataStore stores, InstallationId,
  CurrentUserProvider.
- Repositories: RecipeRepositoryImpl, ImportRepositoryImpl (URL/title duplicate detection),
  UserStateRepositoryImpl (ENSURE_THEN_PATCH deterministic id + optimistic markCooked),
  CollectionRepositoryImpl (idempotent UUID v5), ShoppingRepositoryImpl, PreferencesRepositoryImpl
  (UPSERT), ProfileRepositoryImpl (PATCH).
- Use cases: library/recipe/import/cooking/collection/shopping/account/state. CreateManualRecipe
  (forces origin=CREATED), EditRecipe (preserves origin) — invariants tested.
- Export: GdprExporter (images by path + signed URL, never binary).
- Account: DeleteAccountCoordinator ("SUPPRIMER" confirmation, wipe only after server success).
- Wear auth (shared/wearauth): WearAuthPaths + serializable messages + WearAuthCodec;
  WatchAuthManager (pure state machine §9.2) — exhaustive tests.
- Hilt DI: SupabaseModule, DatabaseModule, SyncModule (all dependencies above).

In `:app` (verified): AuthRepositoryImpl, CredentialValidator, LoginViewModel/Screen, M3 theme,
SessionViewModel, session-driven navigation, AuthModule, SmartRecipesApp (HiltWorkerFactory),
MainActivity, manifest (INTERNET + timer permissions + default WorkManager init disabled),
ShareRouter, ClipboardDetector, CookingProgressDebouncer, GdprExporter/DeleteAccount tests.

In `:wear` (verified): skeleton, WatchAuthViewModel (abstract PhoneMessenger/CodeRedeemer) + tests;
manifest keeps uses-feature type.watch + standalone=true.

Edge Functions WRITTEN (TypeScript, NOT run — no Deno):
`supabase/functions/_shared/*`, `parse-recipe/*` (+ test), `create-device-session/*` (+ test),
`redeem-device-session/*`, `delete-account/*` (+ test). `deno.json` import map present.

SQL WRITTEN (NOT run — no Docker): `supabase/migrations/20260301000001..0014_*.sql`,
`supabase/seed.sql`, `supabase/config.toml` (per-function verify_jwt), `supabase/tests/*.test.sql`
(pgTAP: rls_enabled, rls_isolation, lww_trigger, constraints, search, quota, device_sessions,
deterministic_ids, profiles, user_recipe_state).

## 7. Last-exchange UI increment — NOT VERIFIED (compile this first)

Files created/modified AFTER the last successful build. Status: written, NEVER compiled/tested.
Next agent's first action: run `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest` and fix any
errors.
- `app/.../library/LibraryViewModel.kt`, `LibraryScreen.kt` (list, empty state, text "+" FAB).
- `app/.../create/ManualCreateViewModel.kt`, `CreateRecipeScreen.kt` (CreateManualRecipe).
- `app/.../detail/RecipeDetailViewModel.kt` (SavedStateHandle "recipeId"), `RecipeDetailScreen.kt`.
- `app/.../importing/ImportDraftHolder.kt` (@Singleton), `ImportViewModel.kt`, `ImportScreen.kt`.
- `app/.../importing/ValidationViewModel.kt` REWRITTEN as @HiltViewModel (reads ImportDraftHolder +
  SaveImportedRecipe), `ValidationScreen.kt` updated.
- `app/.../ui/navigation/Navigation.kt`: graph login/library/create/import/validation/detail{recipeId}.
- DELETED: old `ValidationViewModelTest.kt` + `ValidationScreenTest.kt` (old API).
- `SyncModule`: added providers ObserveLibrary, ObserveRecipe, CreateManualRecipe.
- Known watch-points: import `androidx.compose.foundation.lazy.items`, `hiltViewModel()` (dep
  `androidx.hilt.navigation.compose` present), `SavedStateHandle["recipeId"]` injection.

## 8. Remaining tasks

### 8.1 Immediate (code)
1. Compile/test the UI increment (§7): `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest`.
   Fix until green. Verify at runtime: manual create → recipe appears in the library and syncs to
   Supabase.
2. Remove the `SmartRecipesAuth` diagnostic log in `LoginViewModel`.

> **Update 2026-11-03 (Claude Code):** §7 compiled and tested green (no code fix needed); the
> `SmartRecipesAuth` log is removed (8.1 #1 code part and #2 done; the manual-create runtime check is
> still to do). 8.2 items 3 and 4 are IMPLEMENTED and unit-tested, NOT verified on device (needs the
> Edge Functions deployed + a paired emulator):
> - shared: `FunctionsDataSource.call()` (non-throwing; also fixes `parseRecipe`, which used to map
>   every HTTP error to `Network` because supabase-kt throws `RestException` on non-2xx),
>   `createDeviceSession`/`redeemDeviceSession`, `DeviceSessionsDataSource` (list/revoke/register RPCs),
>   `wearauth/PhoneAuthResponder`, `WatchSessionRedeemer`, `WatchSession`, `di/WearAuthModule`.
> - app: `wear/` (WearMessenger, WatchAuthCoordinator, WatchAuthWorker, AuthRequestListenerService),
>   `res/values/wear.xml`, deep links on MainActivity (singleTask), auto-connect on new sign-in
>   (SmartRecipesApp), case A revocation in `AuthRepositoryImpl.signOut`, `devices/` screen
>   (Library → "Appareils").
> - wear: `PlayServicesPhoneMessenger`, `WatchCodeRedeemer`, `WatchAuthListenerService` + event bus,
>   `WatchAuthScreen` (one waiting screen driven by state), MainActivity, `WatchAuthViewModel` (15 s
>   timeout, 1 s retry gap, SignedOut→Requesting, capability-driven retry).
> - Known limits: an unsolicited `/auth/token` is only used while the watch app is open; case C
>   (sign-out from the watch) has no UI yet; the watch's `last_seen_at` daily PATCH and the
>   `revoked_at` check on pull wait for watch sync (item 5); `smartrecipes://auth` opens the app
>   but the password-reset callback isn't handled yet.
> - Setup checklist: `docs/setup-checklist.md`.

### 8.2 FEAT-008 remaining (Wear OS) — status pending
Already done: create/redeem-device-session Edge Functions (+ tests), Data Layer contract,
WatchAuthManager, wear skeleton, WatchAuthViewModel. To do (tasks.md 43-48, design §9):
3. Phone side: `app/src/main/res/values/wear.xml` (capabilities smartrecipes_phone/wear),
   AuthRequestListenerService (WearableListenerService), WatchAuthWorker, WatchAuthCoordinator,
   WearMessenger (MessageClient /auth/request,/auth/token,/auth/logout; CapabilityClient
   auto-connect); call create-device-session; deep links `smartrecipes://open` and `auth`;
   "Connected devices" screen (list device_sessions, Disconnect → revoke_device_session).
4. Watch side: real PhoneMessenger implementation via MessageClient + WatchAuthListenerService;
   redeem-device-session + verifyOtp + register_device_session; autonomous session + refresh;
   waiting screens (one per §9.2 state, RemoteActivityHelper); watch LocalDataWiper.
5. Cloud sync + watch consultation screens (SwipeDismissableNavHost, home, list, compact checkable
   detail, voice search); read-only repositories injected by Hilt; round/square tests.
6. Watch cooking mode (HorizontalPager + rotary, AmbientLifecycleObserver) + watch timers
   (WearCookingTimerService foreground specialUse + OngoingActivity, WearTimerScheduler,
   WearTimerAlarmReceiver, BootReceiver) + watch shopping list.
7. Tile (MainTileService Horologist ProtoLayout) + complication (TimerComplicationService).
8. Set FEAT-008.json `status` to completed when verified.

### 8.3 Deferred phone UI (FEAT-006/007: logic done, screens to build)
9. Library: combined filters/sorts (LibraryQueryBuilder exists), hybrid search (local FTS + RPC
   search_recipes), "My fridge" (FridgeMatcher exists).
10. Full recipe detail: servings + unit toggle (QuantityFormatter), full edit (EditRecipe preserves
    origin), source via CustomTabsIntent, share (TextExporter/PdfExporter).
11. Phone cooking mode (one step per page, FLAG_KEEP_SCREEN_ON) + timers (PhoneCookingTimerService
    foreground specialUse, PhoneTimerScheduler AlarmManager, TimerAlarmReceiver, BootReceiver).
12. Collections (CRUD, emoji/color, reordering, multi-select, smart collections).
13. Shopping list (GenerateShoppingList wired to UI, display by aisle, checking, pantry).
14. Favorites/history/notes (UserStateRepositoryImpl exists) wired to the detail screen.
15. Account/preferences screen: profile, units, language (AppCompatDelegate.setApplicationLocales),
    sync indicator + "Sync now", GDPR export (CreateDocument), account deletion (SUPPRIMER dialog →
    delete-account → wipe), privacy policy WebView (assets `privacy_policy_fr.html`/`_en.html` already
    present).
16. Images: RecipeImageFetcher Coil (Fetcher + Keyer, signed URLs), WebP compression + upload.
17. Import: ImportWorker (import_jobs queue, notifications), ML Kit OCR, Document Scanner, real
    ShareReceiverActivity (ShareRouter exists), clipboard-detection UI (ClipboardDetector exists).
18. Cloud search: add `PostgrestDataSource.searchRecipes` (RPC `search_recipes`) — supabase-kt 3.1.4
    `postgrest.rpc` API was not verified during initial writing; validate it.

### 8.4 Backend deployment (requires installs)
19. Install Docker Desktop, Supabase CLI, Deno, Node LTS.
20. `supabase login`; `supabase link --project-ref gddlqvgzoyixfzxctmyq`.
21. `supabase db push` (applies migrations 0001-0014 to the hosted project).
22. `supabase secrets set GEMINI_API_KEY=...` (optionally AI_DAILY_LIMIT_PER_USER,
    AI_DAILY_LIMIT_GLOBAL, GEMINI_MODEL).
23. `supabase functions deploy parse-recipe create-device-session redeem-device-session delete-account`.
    → enables AI import and watch auth at runtime.

### 8.5 Google Sign-In (optional, UI not wired)
24. Google Cloud: OAuth Web client ID + Android client ID (package com.smartrecipes + debug SHA-1).
25. Supabase → Auth → Google: enable, paste Web client ID + secret.
26. `local.properties`: `GOOGLE_WEB_CLIENT_ID=...apps.googleusercontent.com`; sync Gradle.
27. Wire the Google button (Credential Manager + nonce) — AuthRepositoryImpl.signInWithGoogle exists.

### 8.6 Release signing (for a publishable APK)
28. `keytool -genkeypair ... -keystore smartrecipes.keystore -alias smartrecipes`.
29. `keystore.properties` (git-ignored): storeFile/storePassword/keyAlias/keyPassword. Same keystore
    for `:app` and `:wear` (mandatory for the Data Layer).

### 8.7 Final integration check (FEAT-008 tasks.md #48; requires §8.4)
30. `supabase db reset` then `supabase test db` (pgTAP green).
31. `cd supabase/functions && deno test --allow-all` (green).
32. `.\gradlew.bat assembleDebug check` (compile + ktlint + detekt + Konsist + all unit tests across
    the 3 modules). NOTE: `check` (ktlint/detekt/Konsist) was never run during development — only
    `test` was. Expect lint/style fixes.
33. Complete `docs/manual-tests.md` (scenarios Ex. 7-11, offline, timers, Tile).

## 9. Known pitfalls (factual, already encountered)

- KSP on Windows: "different roots" error if a source file resolves to an old path (the project was
  moved from `G:\Mon Drive\Dev\SmartRecipes` to `C:\Users\loic4\Documents`). Remedy:
  `.\gradlew.bat --stop`, delete `shared/build` and `.kotlin`, rebuild.
- supabase-kt 3.1.4 (NOT master): `SessionManager.loadSession()` returns `UserSession?` (nullable),
  no `NoSessionFoundException`; `UserSession.expiresAt` is `kotlinx.datetime.Instant`; `AuthConfig`
  has no `autoRefreshToken` (use `alwaysAutoRefresh`/`autoSaveToStorage`).
- Room entities `ShoppingListEntity`/`ShoppingItemEntity` have NO `position` column (do not order by
  it). `CollectionEntity`/`CollectionRecipeEntity` do have it.
- `AisleClassifier` is built via `AisleClassifier.fromResources()` (not the empty constructor).
- Public inline functions cannot access a `private` field (use `@PublishedApi internal`).
- Do not put `//` inside a Kotlin raw string `""" """` (lexer confusion observed on ShareRouter) —
  use an escaped string.
- SQL functions with `search_path = ''`: always call `unaccent` in its 2-arg form
  `extensions.unaccent('extensions.unaccent'::regdictionary, x)`; extension operators as
  `operator(extensions.%)`.
