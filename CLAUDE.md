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
- Work branch: `feat/smartrecipes-foundations-wear-auth` (pushed to `Loic-Lemarchand/SmartRecipes`).

## Rules the owner set (keep them)

- Never type passwords, API keys, tokens or the DB password anywhere. The owner enters secrets themselves.
- Production (Supabase project `gddlqvgzoyixfzxctmyq`): every deploy and every DB write needs the owner's
  explicit go-ahead, each time. No seed or test data in production. Always `--dry-run` first.
- Commit or push only when asked; never on `main`; never commit `stop.txt`. Commit messages in French,
  ending with the Co-Authored-By line.
- Downloads need the owner's permission. Never send the owner's e-mail address to any service.
- Don't change the owner's real data (shopping list, recipes) without asking.
- The owner tests on a phone: build `./gradlew assembleDebug` and send `app/build/outputs/apk/debug/app-debug.apk`.
- The owner's production account is the Communauté administrator (`profiles.role = 'admin'`, no AI limit).

## Conventions

- UI text, code comments, docs in `.kiro` and commit messages: French. Talk to the owner in the
  language they write in.
- Lint: ktlint + detekt (max line 120). Run `./gradlew ktlintFormat` then `./gradlew assembleDebug check`.
  Android unit test names can't contain `:`.
- Server functions: `security definer` with `set search_path = ''`; RLS everywhere; LWW sync trigger
  ignores updates whose `updated_at` isn't newer (server-owned columns use `smartrecipes.server_write`).
- Every saved recipe goes through `RecipeBounds.clamp` (database limits); quantities display through
  `QuantityFormatter`.

## Commands

- App: `./gradlew assembleDebug check` (all unit tests: ~323 shared + 90 app).
- Functions: `cd supabase/functions && deno test --allow-all` (79).
- DB: `supabase start`, `supabase test db` (132) — needs Docker.
- Deploy a function: `supabase functions deploy <fn> --project-ref gddlqvgzoyixfzxctmyq --import-map supabase/functions/deno.json --yes`
  (only with the owner's go-ahead). Migrations: `supabase db push --remote=gddlqvgzoyixfzxctmyq --dry-run`, then `--yes`.

## In a cloud session

No emulator, no Docker (so no local Supabase, no pgTAP), no Supabase CLI login, no `local.properties`
(production URL and anon key: ask the owner to add them as environment variables of the cloud
environment, then build with `-PSUPABASE_URL=… -PSUPABASE_ANON_KEY=…`). Code, unit tests, Deno tests,
commits and PRs work. Device tests and deploys happen on the owner's PC.

## Open items (2026-11-05)

- Signing in with another account without signing out keeps (and may upload) the previous account's
  local recipes: wipe local data when the user id changes (session for it was stopped, not done).
- Not yet covered by the UI journeys: publishing and reviewing in the Communauté, the watch, an expired
  session.
- A test recipe "Gâteau au yaourt de Mamie" is still in the owner's library (ask before deleting).
