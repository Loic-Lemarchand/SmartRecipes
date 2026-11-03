# SmartRecipes — Handoff

Current state and what's left, for whoever picks the project up next. Facts only: anything not
run is marked **not run**. Last updated 2026-11-03.

## 1. Project at a glance

- Android multi-module project, Kotlin + Jetpack Compose: `:app` (phone), `:wear` (Wear OS),
  `:shared` (domain, data, sync; Android library).
- Backend: Supabase (PostgreSQL + RLS, Auth, Storage, Realtime) and Deno Edge Functions.
- AI: Google Gemini, called only from the `parse-recipe` Edge Function.
- Specs, from the most authoritative down:
  - [`SDD.md`](SDD.md): product spec, the source of truth.
  - [`requirements.md`](.kiro/specs/smart-recipes/requirements.md): EARS requirements ("Ex. n").
  - [`design.md`](.kiro/specs/smart-recipes/design.md): technical design, §1–§19 ("§n").
  - [`tasks.md`](.kiro/specs/smart-recipes/tasks.md): the 48 tasks, ticked as they're done.
  - `.kiro/specs/smart-recipes/features/FEAT-00X.json`: the 8 features, with build notes in `findings`.
- Setup steps that need your accounts (Supabase deploy, secrets, Google, signing):
  [`docs/setup-checklist.md`](docs/setup-checklist.md).

## 2. Environment

- Windows + PowerShell. Build with `.\gradlew.bat`, not `./gradlew`.
- Gradle 9.6.0, AGP 9.4.1, Kotlin 2.2.20, KSP 2.2.20-2.0.4, Hilt 2.60, `jvmToolchain(17)`. Room 2.7.1,
  supabase-kt **3.1.4**, Ktor 3.0.3 (OkHttp), Tink 1.15.0, DataStore 1.1.1. All versions live in
  `gradle/libs.versions.toml`.
- Tests: JUnit 5 + MockK + Turbine + Robolectric (JUnit 4 tests run through `junit-vintage-engine`).
  Robolectric needs `sqliteMode=NATIVE` (`shared/src/test/resources/robolectric.properties`) because
  the legacy sqlite4java engine has no `unicode61` tokenizer for the FTS index.
- Lint: ktlint uses the `android_studio` style and ignores `@Composable` names (`.editorconfig`).
  detekt config: `config/detekt/detekt.yml`.
- `local.properties` (git-ignored) holds `sdk.dir`, `SUPABASE_URL`, `SUPABASE_ANON_KEY` and
  `GOOGLE_WEB_CLIENT_ID`. An empty value makes `SupabaseConfig.requireValid()` fail at startup.
- Installed: Deno 2.9.8 (winget), Supabase CLI 3.0.0 (scoop), Docker Desktop. The local Supabase
  stack uses ports **5532x**, not 5432x: Windows reserves 54241–54340 here (`supabase/config.toml`).
- A cold Gradle build can take over 30 minutes (dependency downloads).

## 3. Verification status (2026-11-03)

| Check | Result |
|---|---|
| `.\gradlew.bat assembleDebug check` (compile, ktlint, detekt, Konsist, unit tests on all 3 modules) | **green** |
| `deno test --allow-all` in `supabase/functions` | **green**, 23/23 |
| `supabase start` (14 migrations + seed on a fresh DB) | **green** |
| `supabase test db` (pgTAP) | **green**, 36/36 |
| Hosted project: 14 migrations, 4 Edge Functions, `GEMINI_API_KEY` | **deployed** 2026-11-04 |
| On a device: app starts on the library (Pixel_8 emulator, session restored) | **checked** 2026-11-04, `docs/screenshots/library-home.png` |
| On a device: manual create → library → sync, AI import | **not checked** |
| On a device: watch sign-in | **not checked**; needs paired emulators |

Confirmed on a device by the user: email/password sign-in works against the hosted project
`gddlqvgzoyixfzxctmyq` ("Confirm email" is turned off in the dashboard).

## 4. Features

| Feature | Topic | Status |
|---|---|---|
| FEAT-001 | Foundations + pure domain | done |
| FEAT-002 | Room cache (DB, DAO, FTS, LocalWriter, write queue) | done |
| FEAT-003 | Supabase schema (migrations 0001–0014, RLS, RPC, Storage) + Kotlin access | done |
| FEAT-004 | Sync engine + phone auth + app skeleton | done (Realtime and periodic sync still missing) |
| FEAT-005 | Import pipeline (`parse-recipe` + text import on the phone) | done |
| FEAT-006 | Phone UX logic (favourites, collections, shopping, cooking, create/edit) | logic done; most screens still to build |
| FEAT-007 | Account, preferences, GDPR export, `delete-account` | logic done; screen still to build |
| FEAT-008 | Wear OS + final integration | in progress: watch sign-in done (tasks 43–44) |

What's done and what's missing, task by task: `tasks.md` (the **État** lines).

## 5. What exists

**`:shared`**
- Domain: models, normalisation (quantities, units, timers, URLs, titles), policies (visibility,
  validation, watch writes), shopping-list merge, aisle classifier, fridge matcher, timer state
  machine, trusted clock, deterministic UUID v5 ids.
- Room DB v1 (no `@ForeignKey`; every read filters `deleted_at IS NULL`), FTS4 `unicode61`, DAOs,
  `LibraryQueryBuilder`, `LocalWriter`, `PendingWriteQueue`, `SyncTable`.
- Sync: `Merger` (LWW), `SyncEngine` (paginated pull, `synced_at` cursor, 2-min overlap),
  `PushRunner` (batches of 100, a rejected row is isolated), `UnsentWritesVault`,
  `SignOutCoordinator`, `LocalDataWiper`.
- Remote: `SupabaseClientFactory`, DTOs, `PostgrestDataSource`, `FunctionsDataSource`
  (`call()` never throws; HTTP errors keep their real code), `DeviceSessionsDataSource`,
  encrypted session (Tink + Keystore), DataStore stores, `InstallationId`.
- Repositories and use cases for library, recipe, import, cooking, collection, shopping, account.
- Watch auth (`wearauth/`): message contract and codec, `WatchAuthManager` state machine,
  `PhoneAuthResponder`, `WatchSessionRedeemer`, `WatchSession`.

**`:app`**: email sign-in, session-driven navigation, library (simple list), manual create, text
import → validation → save, recipe detail (simple), "Connected devices" screen. Watch-auth phone
side: `WearMessenger`, `AuthRequestListenerService` → `WatchAuthWorker` → `WatchAuthCoordinator`,
auto-connect after sign-in, `smartrecipes://open|auth` deep links, watches revoked on sign-out.

**`:wear`**: watch sign-in through the phone (one waiting screen per state, 15 s timeout, at most
3 attempts), `WatchAuthListenerService` for `/auth/token` and `/auth/logout`. Once signed in, the
watch shows a placeholder: the browsing screens come next.

**Backend**: migrations `supabase/migrations/20260301000001…0014`, `seed.sql` (local only), pgTAP
tests in `supabase/tests/`, Edge Functions `parse-recipe`, `create-device-session`,
`redeem-device-session`, `delete-account` (+ `_shared/`).

## 6. What's next

### 6.1 Needs you (accounts, secrets, devices)
All in [`docs/setup-checklist.md`](docs/setup-checklist.md): deploy the schema and functions, set
`GEMINI_API_KEY`, the Google OAuth clients, release signing, pairing emulators.

### 6.2 Wear OS (FEAT-008)
1. Cloud sync on the watch + browsing screens (`SwipeDismissableNavHost`, home, list, compact
   recipe with checkable ingredients, voice search), read-only repositories (task 45). At the
   same time: the daily `last_seen_at` PATCH, the `revoked_at` check on pull, and signing out from
   the watch (§9.5 case C).
2. Watch cooking mode + timers + watch shopping list (task 46).
3. Tile + complication (task 47).
4. Known limits of watch sign-in: a code the phone sends unprompted is only used while the watch
   app is open. Revoking one watch only sends `/auth/logout` when it was the last active watch,
   because the message can't target a single watch.

### 6.3 Phone screens (logic already exists)
Tasks 25–40 (see the **État** lines in `tasks.md`): Realtime + periodic sync, the Google button,
the link field + clipboard banner on import, OCR, `ShareReceiverActivity`, library filters and
search (`PostgrestDataSource.searchRecipes`, RPC `search_recipes`), full recipe detail, cooking
mode + timers, collections, shopping list, account/preferences screen, images (Coil), the
`smartrecipes://auth` password-reset callback.

### 6.4 Final check (task 48)
`docs/manual-tests.md` (Ex. 7–11 scenarios, offline, timers, Tile), performance budgets.

## 7. Known pitfalls

- **KSP "different roots" on Windows** (the project moved from `G:\Mon Drive\Dev\SmartRecipes`):
  `.\gradlew.bat --stop`, delete `shared/build` and `.kotlin`, rebuild.
- **supabase-kt 3.1.4, not master:**
  - `SessionManager.loadSession()` returns `UserSession?`, and there's no `NoSessionFoundException`.
  - `UserSession.expiresAt` is a `kotlinx.datetime.Instant`.
  - `AuthConfig` has no `autoRefreshToken` (use `alwaysAutoRefresh` / `autoSaveToStorage`).
  - `functions.invoke` throws `RestException` on any non-2xx response: use
    `FunctionsDataSource.call()`.
- Don't build the Supabase client in `Application.onCreate`: Robolectric starts the app, and
  supabase-kt can't create its default settings there (`SmartRecipesApp` injects `Lazy<…>`).
- Edge Functions: a PostgREST builder is a thenable, not a Promise, so it has no `.catch()`. Use
  `try { await … } catch {}`.
- Room: `ShoppingListEntity` / `ShoppingItemEntity` have **no** `position` column;
  `CollectionEntity` / `CollectionRecipeEntity` do.
- `AisleClassifier` is built with `AisleClassifier.fromResources()`.
- A public inline function can't read a `private` field: use `@PublishedApi internal`.
- Don't put `//` inside a Kotlin raw string `""" """` (it confused the lexer in `ShareRouter`).
- SQL with `search_path = ''`: use the 2-argument
  `extensions.unaccent('extensions.unaccent'::regdictionary, x)` and `operator(extensions.%)`.
- `GOOGLE_WEB_CLIENT_ID` is the OAuth **Web** client ID (`…apps.googleusercontent.com`), not the
  Gemini key. The Gemini key is an Edge Function secret only.
