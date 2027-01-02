# SmartRecipes — notes for Claude

Android phone app + Wear OS watch app for recipes, on Supabase. Read this first in any new session
(cloud, or another computer): it carries what earlier conversations established.

## Where things are

- `app/` phone app (Kotlin, Jetpack Compose M3, Hilt, Room, WorkManager, supabase-kt 3.1.4).
- `wear/` watch app. `shared/` domain, data, sync (used by both).
- `supabase/` migrations, pgTAP tests (`supabase/tests`), Edge Functions in Deno (`supabase/functions`).
- Specs and status: `.kiro/specs/smart-recipes/` — `requirements.md`, `design.md`, `tasks.md` (status of
  every block, newest at the bottom: blocks 17–19, S1–S6), `community.md` (Communauté design).
- Setup and how to test: `docs/setup-checklist.md` (local stack, testing the app against it, resilience
  tests with `tools/resilience`).
- The app is **Faitout** (app ID `io.github.loic_lemarchand.faitout`; it was called **Mijote** until
  2027-01-02, renamed because that trademark is taken: old names remaining in live addresses, the contact
  e-mail, `ci-relay`'s audience and applied migrations are intentional); `HANDOFF.md` describes it (state on
  2026-11-09). Branches on `Loic-Lemarchand/SmartRecipes`: `feat/smartrecipes-foundations-wear-auth`
  (Faitout up to 2026-11-09) and `feat/smartrecipes-foundations-wear-auth-9e9k4z` (release work since
  2026-12-07). A cloud session once started from an older commit (8a407e4, "SmartRecipes") and built
  the wrong app: check that `HANDOFF.md` exists and compare `git log -1` with the remote first.
- The Communauté is visible again (owner's decision, 2026-12-07): `FeatureFlags.COMMUNITY_IN_APP = true`.
  It was hidden from 2026-12-03 to 2026-12-07 by setting it to `false` (tab, pseudo, card on the recipe
  page, "Publier", community rules page); setting it back to `false` hides it again. There is no
  `communautaire` branch.
- Push as soon as something is committed: a cloud container can be replaced at any time, and
  uncommitted or unpushed work is then lost (it happened on 2026-12-07).

## Rules the owner set (keep them)

- Never type passwords, API keys, tokens or the DB password anywhere. The owner enters secrets themselves.
- Production (Supabase project `gddlqvgzoyixfzxctmyq`): every deploy and every DB write needs the owner's
  explicit go-ahead, each time. No seed or test data in production. Always `--dry-run` first.
- Commit or push only when asked; never on `main`; never commit `stop.txt`. Commit messages in French,
  ending with the Co-Authored-By line.
- Downloads need the owner's permission. Never send the owner's e-mail address to any service.
- Don't change the owner's real data (shopping list, recipes) without asking.
- The owner tests on a phone. Always build **both** a debug and a release APK and send both (asked on
  2026-12-05): `./gradlew assembleDebug assembleLocalRelease` → `app/build/outputs/apk/debug/app-debug.apk`
  and `app/build/outputs/apk/localRelease/app-localRelease.apk` (R8, about 5 MB, debug key). The real
  `release` needs `keystore.properties` (owner's PC only). In a cloud session add `-Papp.idSuffix=.cloud`:
  the cloud debug key differs from the PC's and Android refuses the update ("package en conflit"); the
  suffix installs "Faitout (cloud)" alongside.
- The owner's production account is the Communauté administrator (`profiles.role = 'admin'`, no AI limit).

## Conventions

- UI text, code comments, docs in `.kiro` and commit messages: French. Talk to the owner in the
  language they write in. The app is bilingual: every new UI text goes in `app/src/main/res/values/`
  and `values-fr/`; view models send `UiText`, never a hard-coded string.
- Lint: ktlint + detekt (max line 120). Run `./gradlew ktlintFormat` then `./gradlew assembleDebug check`.
  Android unit test names can't contain `:`.
- Server functions: `security definer` with `set search_path = ''`; RLS everywhere; LWW sync trigger
  ignores updates whose `updated_at` isn't newer (server-owned columns use `smartrecipes.server_write`).
- Quantities cited in a step are never shown raw: display through `StepQuantities.text` (web: `stepWithQuantities`), and call
  `StepQuantities.follow` / `followSteps` when an ingredient quantity is edited. Shared cases: `shared/src/test/resources/step_quantities.json`.
- Every saved recipe goes through `RecipeBounds.clamp` (database limits); quantities display through
  `QuantityFormatter`.

## Commands

- App: `./gradlew assembleDebug check` (all unit tests: ~323 shared + 90 app).
- Functions: `cd supabase/functions && deno test --allow-all` (79).
- CI (2026-12-22): `essais.yml` runs all Deno tests + the shared module on every PR; `essais-ia.yml` replays the import cases
  with the real AI through the `ci-relay` function. An import bug report = first add a page to
  `supabase/functions/parse-recipe/essais/pages.ts` (invented recipe, never a copied page), then fix.
- DB: `supabase start`, `supabase test db` — needs Docker. On the owner's PC (no Supabase CLI): `bash tools/db-local/run.sh`
  (fresh `supabase/postgres` container `faitout-db`, all migrations, all pgTAP files: 189 tests; `run.sh tests` reruns tests only).
- Deploy a function: `supabase functions deploy <fn> --project-ref gddlqvgzoyixfzxctmyq --import-map supabase/functions/deno.json --yes`
  (only with the owner's go-ahead). Migrations: `supabase db push --remote=gddlqvgzoyixfzxctmyq --dry-run`, then `--yes`.

## In a cloud session

**APK without the PC** (2026-12-21): `.github/workflows/apk.yml` builds debug + localRelease (`.cloud` suffix,
shared key `tools/ci/debug.keystore`) on every push to `main`, on any push whose commit message contains `[apk]`,
or via "Run workflow". APKs land in a GitHub pre-release `apk-<branch>-<sha>` (readable with `gh api .../releases`;
the Actions API is blocked from the cloud proxy). Uses the public prod URL + anon key by default (owner agreed 2026-12-21); repo secrets of the same name override.
dl.google.com is blocked in cloud sessions, so local builds there fail.


No emulator, no Docker (so no local Supabase, no pgTAP), no Supabase CLI login, no `local.properties`.
The environment has `SUPABASE_URL` and `SUPABASE_ANON_KEY`: build with
`ORG_GRADLE_PROJECT_SUPABASE_URL="$SUPABASE_URL" ORG_GRADLE_PROJECT_SUPABASE_ANON_KEY="$SUPABASE_ANON_KEY" bash ./gradlew …`
(`gradlew` is not executable). Needs JDK 17 (`apt-get install openjdk-17-jdk-headless`) and the Android
SDK in `/opt/android-sdk` (command-line tools from dl.google.com, then `platforms;android-36`,
`build-tools;36.0.0`). Maven Central often answers 429: `--no-parallel --max-workers=1
-Dorg.gradle.internal.repository.max.retries=10 -Dorg.gradle.internal.repository.initial.backoff=8000`
and retry. Code, unit tests, Deno tests, commits and pushes work. Device tests and deploys happen on
the owner's PC.

## Open items (updated 2026-12-08)

- **Websites** (2026-12-08): `web/` holds the public site + logged-in space (`web/site`) and the admin console
  (`web/admin`, dark, separate Cloudflare Pages project behind Cloudflare Access + TOTP). Design: `.kiro/specs/smart-recipes/site-web.md`;
  deploy: `docs/site-web.md`. Build: `cd web && deno task build:site` / `build:admin`; the admin never shows private recipe content.
  Live 2026-12-09: https://smartrecipes.pages.dev and https://mijote-console-hlj5kp.pages.dev (Cloudflare builds the
  pushed branch, `web/*` and `docs/site/*` only); migration `20261208231400_admin_web.sql` + function `admin` in production.
- **Single to-do list: `.kiro/specs/smart-recipes/tasks.md`, block 23** ("Tout ce qui reste ouvert"). Any request
  made in a conversation goes there too; [seul] = can be done without the owner, [propriétaire] = waits for the owner.
  The night review (scheduled task `mijote-nuit-todolist`, 1h/3h/5h/7h) reads it and writes
  `docs/rapport-nuit.md`.
- Unchecked boxes in blocks 2 to 22 are mostly done but were never ticked: check the code before redoing one
  (audit = task N1).
- Done on the PC on 2026-12-07 (S33): `parse-recipe` v22 (YouTube) deployed, price file generated (112/148),
  account switch wipe, duplicate shopping lists merged, per-ingredient prices, partial total, "my prices vs
  the average" setting, Docker Desktop installed (first launch and terms: owner).
- Done on 2026-12-08: S28 sharing coded (families share recipes, list and plan; groups share recipes; see
  `partage-foyer.md` §13), Room v4, planning in Room and synced, invariable ingredient names (N4), prices from
  the owner's chat (135/148). Migration `20261208054442_household.sql` applied in production on 2026-12-08 (owner's go-ahead).
  Next: two-phone test (P14).
- `docs/passation-2026-12-07.md` is the cloud-to-PC handover; its §2 and §4 are now done or moved to block 23.
- A test recipe "Gâteau au yaourt de Mamie" is still in the owner's library (ask before deleting).
