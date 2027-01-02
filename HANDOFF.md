# Faitout (formerly Mijote, then SmartRecipes before that): technical handover

The state of the project on **2026-11-09**, for whoever picks it up next (a person or an AI agent).
Facts only: anything not run or not checked on a device is marked so. The previous version of this
file (2026-11-03) is in git history.

---

## 1. What the app is

Faitout is a recipe app for Android phones and Wear OS watches, with a Supabase backend.
- **Importing a recipe:** a link, pasted text, a screenshot or photo, or a share from another app.
  AI (or a parser on the phone, for simple cases) turns it into a structured recipe: title,
  ingredients with quantities and units, steps, times, tags.
- **What you can then do with it:** library, collections, shopping list, week planning, step-by-step
  cooking mode with timers, "Mon frigo" (fridge: suggests recipes from what you have), a public
  community, and recipe files you can share.
- **The watch** works without the phone app: library, favourites, shopping list and cooking. It
  also mirrors live the recipe being cooked on the phone.
- **Accounts:** usable as a guest (anonymous Supabase account) or with email/password. Google
  sign-in is not in the interface yet (§4).
- **Languages:** the app is in French and English.
- **Release target:** Google Play, France first, under a personal developer account. Free now, a
  paid premium tier later.

## 2. Repositories and folders

| Path | What |
|---|---|
| `C:\Users\loic4\Desktop\SmartRecipes-2026-11-05` | **The working repo.** Branch `feat/smartrecipes-foundations-wear-auth`. Remote `github.com/Loic-Lemarchand/SmartRecipes`. |
| `C:\Users\loic4\Desktop\SmartRecipes` | Older checkout on `main`, used for research reports (`reports/`, `research_notes/`, e.g. the AI model cost study). Don't build from it. |

> **Biggest risk:** the last commit is `d6edd38` (2026-11-05). About 290 files are changed or new
> since then (community polish, the watch running on its own, guest mode, legal/release work,
> on-device parsing, Mammouth, Cloudflare, the AI self-test). **Nothing from 2026-11-06 to
> 2026-11-09 is committed.** Commit only when the owner asks (rules in §11).

## 3. Modules and stack

| Module | Role |
|---|---|
| `:app` | Phone app. Kotlin, Jetpack Compose, Material 3, Hilt. Namespace `com.smartrecipes.mobile`. |
| `:wear` | Wear OS app. Compose for Wear OS. Namespace `com.smartrecipes.wear`. |
| `:shared` | Android library: domain, normalisation, Room cache, sync engine, Supabase access, watch sign-in protocol. |
| `supabase/` | 27 SQL migrations, pgTAP tests, 9 Deno Edge Functions + `_shared/`, the `selftest/` scripts. |
| `docs/` | Production settings, release checklist, store texts, legal site (`docs/site/`, GitHub Pages). |
| `.kiro/specs/smart-recipes/` | Spec: `requirements.md`, `design.md`, `tasks.md`, `community.md`, `features/*.json`. In French. `SDD.md` at the root is the product spec. |

- **Toolchain:**
  - Gradle 9.6, AGP 9.4.1, Kotlin 2.2.20, JDK 17 toolchain (the build uses Rider's JBR:
    `JAVA_HOME=C:/Users/loic4/AppData/Local/Programs/Rider/jbr`).
  - Room 2.7.1, supabase-kt 3.1.4, Ktor 3 (OkHttp).
  - All versions are in `gradle/libs.versions.toml`.
- **App ID:** `io.github.loic_lemarchand.faitout`, the same for phone and watch. This is required:
  the Wearable Data Layer only pairs identical app IDs that share a signing key.
- **Versions:** `app.versionCode` (currently 10) and `app.versionName` (1.0.0) live in
  `gradle.properties`. The watch uses `versionCode + 1`, so raise it by **2** for every Play
  upload.
- **Release build:** R8 is on for `release` and `localRelease`. Both APKs are about 5 MB.
- **`local.properties`** (git-ignored) holds `sdk.dir`, `SUPABASE_URL`, `SUPABASE_ANON_KEY` and
  `GOOGLE_WEB_CLIENT_ID`. Never print it.

## 4. Features and their state

"Device-checked" means someone saw it working on a real device or an emulator. Everything listed
has unit tests unless stated.

### Phone (`app/src/main/kotlin/com/smartrecipes/mobile/`)
| Area | Package | State |
|---|---|---|
| Sign-in: email/password, guest mode, guest → account merge (`merge-guest`) | `auth`, `account` | Email and guest device-checked. |
| Google sign-in | `auth` | `AuthRepositoryImpl.signInWithGoogle` exists. **No button in the interface yet.** It also needs an Android OAuth client for the new app ID (owner step). |
| Library: search, tag filters, selection, multi-delete, grid/list | `library` | Device-checked on emulator (2026-11-05). |
| Import: link, text, photos (on-device OCR first), share target, clipboard banner | `importing`, `share` | Used by the owner on a phone. Parsing quality is the main ongoing topic (§6). |
| Recipe detail, edit, portions, cover photo (own photo, free photo, AI illustration) | `detail`, `create`, `photos` | Done. Free photos come from Openverse and Wikimedia, with a credit line. |
| Cooking panel + timers (foreground service), cooking assistant (AI questions) | `cooking`, `kitchen` | Done. Timers use `SCHEDULE_EXACT_ALARM` with a fallback. |
| Collections, shopping list (AI tidy by aisle), week planning | `collections`, `shopping`, `planning` | Done. |
| Mon frigo (fridge photo → ingredients → matching recipes) | `fridge` | Done. The fridge contents are stored with the account (`fridge_items`). |
| Community: pseudonym, publish, browse/search, discover, reviews, variants, admin screen | `community` | Done and deployed. |
| Recipe files (`.smartrecipes` ZIP), export sheet | `files` | Done. |
| Account: preferences, language, units, GDPR export, delete account/data, legal pages | `account` | Done. Legal pages are bundled in `app/src/main/assets/legal/{fr,en}/`. |
| Report an AI result, hide an author (Google Play AI-content and UGC rules) | `safety` | Done. AI reports go to `ai_reports` and appear in the admin screen. Hidden authors are stored **on the phone only** (`community_blocks` prefs), not synced. |
| Suspend a user (admin) | `community` | Done. |
| Watch link (phone side), live cooking state sent to the watch | `wear` | Done. Watch sign-in device-checked on a Pixel Watch 4. |

### Watch (`wear/src/main/kotlin/com/smartrecipes/wear/`)
- Sign-in through the phone (`auth/`).
- Its own cloud sync (`sync/WatchSync.kt`).
- Library, recipe, shopping list and cooking screens with timers and a notification (`ui/`,
  `cooking/`).
- Device-checked on a Pixel Watch 4 (2026-11-06/07): 48 recipes synced, cooking, timer survives a
  restart.
- **Not checked:** the watch picking up a recipe started on the phone with the current phone
  build.
- **Not installed** on the watch: the latest watch APK.

### What's not done (`.kiro/specs/smart-recipes/tasks.md`)
- **The checkboxes in `tasks.md` are behind:** many items marked `[ ]` are done; read each
  item's **État** line.
- **Really open:**
  - Google sign-in button.
  - Tile and complication on the watch (task 47).
  - Final integration pass and `docs/manual-tests.md` (task 48).
  - Sending the shopping list to a supermarket (E1, postponed by the owner).
  - "Try with a sample photo" in Mon frigo (F2, waiting for the owner's photo).
- **Not written down in `tasks.md` at all:** the 2026-11-08/09 work (§6, §7).

## 5. Backend (Supabase project `gddlqvgzoyixfzxctmyq`, production)

- **Migrations:** all **27** are applied in production. The latest is
  `20261109000003_ai_usage_cloudflare.sql`.
  - Schema: recipes, ingredients, steps, collections, shopping, user state, devices, AI quota,
    search, cron, realtime, RLS, storage.
  - Later additions: community (5 migrations), fridge items, AI cost log, guest mode,
    `release_compliance` (accepted terms, `ai_reports`, user suspension), variant matching, and the
    `ai_usage` provider list.
- **pgTAP tests:** in `supabase/tests/` (16 files). They need Docker. **Docker is not installed on
  this PC, so the newer migrations were not pgTAP-tested.**

### Edge Functions deployed (version, last deploy)

| Function | What it does | JWT |
|---|---|---|
| `parse-recipe` (v28, 12-23) | Link / text / images → structured recipe; tags; diet check | yes |
| `recipe-ai` (v12, 11-09) | Assistant, nutrition, enrich/tags, photo keywords, invented recipe, illustration (image), fridge vision | yes |
| `tidy-shopping-list` (v10, 11-09) | Groups and sorts the shopping list by aisle | yes |
| `community-publish` (v12, 11-09) | AI review of a recipe before publishing (quality, rights, tags) | yes |
| `merge-guest` (v4, 11-07) | Moves a guest's data into the account they sign up with | yes |
| `delete-account` (v5, 11-07) | Account / guest deletion | yes |
| `create-device-session` (v5), `redeem-device-session` (v4) | Watch sign-in through the phone | yes / no |
| `ai-selftest` (v12, 11-09) | **Test-only.** Calls the real handlers with a fake database; protected by a token hash | no |
| `ci-relay` (v1, 12-22) | **CI only.** Forwards import tests to the AI providers; accepts only this repository's signed GitHub identity | no |

- **Deploying functions:**
  `supabase functions deploy <fn> --use-api --import-map supabase/functions/deno.json --yes`.
  `ai-selftest` and `ci-relay` also need `--no-verify-jwt`.
- **Database:** `supabase db push --dry-run` first, then `db push --remote --yes`, only after the
  owner's go-ahead.
- **Tool paths on this PC:**
  - Supabase CLI 3.0.0:
    `C:/Users/loic4/AppData/Local/Temp/claude/35c191bb924e2cb8/2a78730c-10b3-44fe-a217-aaf3b1c2890e/scratchpad/supabase-cli/bin/supabase.exe`
  - Deno: `deno/deno.exe` in the same scratchpad. These are temporary copies; reinstall them if
    they're gone.
- **Server secrets:** set by the owner; never print their values.
  - API keys: `GEMINI_API_KEY`, `MAMMOUTH_API_KEY`, `CLOUDFLARE_ACCOUNT_ID`, `CLOUDFLARE_AI_TOKEN`.
  - Optional settings the code reads:
    - provider and models: `AI_TEXT_PROVIDER`, `MAMMOUTH_MODEL`, `MAMMOUTH_MODEL_LIGHT`,
      `MAMMOUTH_TIMEOUT_MS`, `WORKERS_AI_MODEL`, `GEMINI_MODEL`, `GEMINI_MODEL_LIGHT`,
      `GEMINI_IMAGE_MODEL`, `DEEPSEEK_API_KEY` / `DEEPSEEK_MODEL` (not set: DeepSeek stays off);
    - limits: `AI_DAILY_LIMIT_PER_USER`, `AI_DAILY_LIMIT_PER_GUEST`, `AI_DAILY_LIMIT_GLOBAL`,
      `AI_DAILY_IMAGE_LIMIT`, `AI_ADVANCED_ACCESS`.

## 6. AI: how calls are routed (`supabase/functions/_shared/`)

All AI calls go through the server. No key lives in the app.

- **Text tasks** (`ai.ts` `routeFor`), in order:
  1. **Mammouth** (`mammouth.ts`, OpenAI-compatible, France):
     - standard tier (parse, invent, review): `gemini-2.5-flash-lite`;
     - light tier (assistant, nutrition, tags, keywords, tidy): `gpt-6-luna`, with
       `reasoning_effort: none` (sent only to gpt-5/6 models);
     - 15 s per attempt.
     - After a 429/402/5xx/timeout, that model is **skipped for 30 s** (per function instance), so
       calls go straight to Google.
  2. **Gemini direct** (`gemini.ts`, paid tier). Its fallback list starts with `gemini-2.5-flash`,
     which now returns **404** (about 0.2 s wasted per fallback; harmless, not yet removed).
  3. **DeepSeek**, only if its key is set (it isn't: data would go to China).
  4. **Cloudflare Workers AI** (`workersai.ts`):
     - free plan, about 75 imports a day, resets at 00:00 UTC, never billed;
     - model `@cf/mistralai/mistral-small-3.1-24b-instruct`, 38 s limit;
     - last resort only, about 16 s per recipe.
- **Image tasks** (recipe photos, fridge, illustration): Gemini only (`gemini-3.1-flash-lite`;
  `gemini-2.5-flash-image` for illustrations).
- **Guards:**
  - `model-guard.ts` ALLOWED_MODELS: an unknown model name in a secret is ignored, which caps
    cost.
  - Quotas checked by the `consume_ai_quota` RPC.
  - Every call is logged in `ai_usage` (tokens and cost; providers allowed: gemini, deepseek,
    mammouth, cloudflare).
- **Diet check** (`diet.ts`): removes diet flags/tags that the ingredients contradict, e.g. "pork
  free" on a quiche with lardons.
- **Parse prompt** (`parse-recipe/prompt.ts`): a titled ingredient list with no steps is still a
  recipe (`steps: []`). Never invent steps.
- **Parsing on the phone** (`shared/.../domain/normalization/LocalRecipeTextParser.kt`, then
  `RecipeNormalizer`):
  - Free users get this analysis first; the AI is called only if the result is incomplete.
  - It drops screenshot clutter: status bar, video timers, like counters, comments.
  - `ImportRepositoryImpl.parseText`: if the AI says "no recipe" or "unauthorised", that answer is
    final; if the AI is unreachable, the phone's result is used.

### Measured results (2026-11-09; scripts in §8)
- **All features through the AI self-test:** pass, with Mammouth, Gemini and Cloudflare each
  forced in turn.
- **Free-user import, 18 cases:**
  - 6 handled on the phone at 96% accuracy; 12 sent to the AI at 99%; 98% overall.
  - About $0.0005 of AI per free import.
- **Robustness, 12/12:** prompt injection, languages, a 23-ingredient recipe, junk text, simulated
  outages, consistency between runs.
- **Load:**
  - 40 imports at once: 40/40 in under 5 s.
  - Mammouth refused 4 of them (429, in about 0.1 s); Gemini took those over.
  - Mammouth's rate limit is undocumented and erratic on flash-lite.
- **Cloudflare, 13 recipes one at a time:**

  | Model | Accuracy | Time | Notes |
  |---|---|---|---|
  | Mistral Small 3.1 | 98% | 16 s median, 34 s worst | kept |
  | Qwen3 30B | 97% | | drops English ingredients |
  | Llama 3.3 70B | | too slow | |
  | Gemma 3 12B | | | refused (403) |

- **Cost estimate:** AI about $124/month at the target scale; total about €140–170/month; break-even
  at about 60 subscribers at €2.99. Details in `docs/production-settings.md` §3–§4.

## 7. Legal and release

- **Legal pages:** privacy policy, terms, legal notices, community rules and the account-deletion
  page.
  - French and English versions, in `docs/site/{fr,en}/` (for GitHub Pages), copied into
    `app/src/main/assets/legal/`. They open offline from Account → Legal.
  - The privacy policy names Supabase, Mammouth, OpenAI, Google, **Cloudflare** (added on
    2026-11-09), Openverse, Wikimedia and GitHub.
  - **After any edit:** copy to the app assets, change the date, then republish the site. The site
    only updates once the files are pushed.
  - Placeholders in square brackets (contact address, Supabase region…) are still to be filled in
    by the owner.
- **Owner checklists (unticked items ⬜):**
  - `docs/release.md`: Play Console, the closed test (12 testers for 14 days), keystore, OAuth
    client, store listing, Data safety form; later the premium/legal steps.
  - `docs/production-settings.md`: Supabase Pro, SMTP, anonymous sign-in rate limit, Google Cloud
    budget alerts and quotas, Mammouth auto-recharge.
  - `docs/setup-checklist.md`: older setup steps.
- **Open owner items from the latest sessions:**
  - Set `AI_DAILY_IMAGE_LIMIT=0` and the other limits; image generation is still on in production.
  - Ask Mammouth support about their rate limits.
  - Remove the roughly 150 empty guest accounts created by an old bug (query to prepare on request,
    run only with consent).
  - Testers need a build from after 2026-11-09.
- **Recipes parsed on the phone get no tags**, so the tag filters miss them. A known gap, not
  fixed.

## 8. How to build, test and verify

- **Phone and watch** (PowerShell or Git Bash, from the repo root):
  ```
  ./gradlew ktlintFormat
  ./gradlew assembleDebug check      # compile, ktlint, detekt (max line 120), Konsist, unit tests
  ```
  - Last run: green, 482 tests in `:app`/`:shared` (2026-11-09).
  - Latest phone APK sent to the owner: `mijote-2026-11-09-analyse-locale-2.apk`. It does **not**
    include the 2026-11-09 privacy-policy update.
- **Edge Functions** (`supabase/functions/`):
  `deno test --config deno.json --allow-env --allow-net --allow-read`, plus `deno check` and
  `deno lint`. Last run: 108 tests passing.
  - `deno fmt --check` flags 42 files that were already unformatted; format only the files you
    touch.
- **Real AI checks** (`supabase/selftest/`; Node, not Python):
  - Setup: they need the token in `supabase/.selftest-token` (git-ignored). Images and `*.json`
    results are git-ignored too.

  | Command | What it does |
  |---|---|
  | `node selftest.js [filter] [mammouth\|gemini\|cloudflare]` | every AI feature, with a readable summary (about $0.07 a run) |
  | `node bench2.js <models> <rounds> [cloudflare] [concurrency]` | compares models on 13 recipes |
  | `node free-import.js [--no-ai]` | the free-user path: phone first, then AI |
  | `node robustness.js` | 12 robustness cases |
  | `node load.js [n]` | n imports at once; shows who answered |

  - Phone-side parser test: `LocalImportBenchTest` reads `supabase/selftest/cases/local-import.json`
    and writes `shared/build/local-import-bench.json`.
- **Not checked:** the newer migrations in pgTAP (no Docker); a release bundle signed with the
  upload key (no keystore yet); the watch picking up a recipe started on the phone with the latest
  builds.

## 9. Owner context and preferences

- The owner writes in **English**. Code comments, UI text, `.kiro` docs and commit messages are in
  **French**.
- The owner prefers that we run tests ourselves (the self-test scripts) rather than ask them to try
  things on the phone.
- On choosing models: as cheap as possible, under 10 s, quality first. Gemini's free tier can't be
  used for EU users, and Mistral's free tier trains on your data, so neither works as a free
  backup.

## 10. Known pitfalls

These come from the 2026-11-03 version and still apply, plus the newer ones at the end.
- **KSP "different roots" on Windows:** `./gradlew --stop`, delete `shared/build` and `.kotlin`,
  rebuild.
- **supabase-kt 3.1.4 quirks:**
  - `functions.invoke` throws on any non-2xx response, so use `FunctionsDataSource.call()`;
  - `loadSession()` returns `UserSession?`;
  - there is no `autoRefreshToken` setting.
- **Startup:** don't build the Supabase client in `Application.onCreate` (it breaks Robolectric).
- **Edge Functions:**
  - A PostgREST builder has no `.catch()`: use `try { await … } catch {}`.
  - `Deno.env.set` is **not allowed** in deployed functions, so test settings are in-memory
    objects (`aiTest`, `mammouthTest`, `workersAiTest`).
  - Concurrent self-test calls share those objects, so run outage cases one at a time.
- **SQL with `search_path = ''`:** use the two-argument
  `extensions.unaccent('extensions.unaccent'::regdictionary, x)`.
- **Windows shell:**
  - PowerShell `.ps1` files need a UTF-8 BOM.
  - Avoid complex quoting in `node -e` and `sed`, and don't name a variable `URL` in `node -e`.
  - Python isn't installed; use Node.
- **Room:** the shopping tables have no `position` column; the collection tables do.

## 11. Rules (from the owner; they override convenience)

- **Secrets:** never type or print passwords, API keys, tokens or the database password. The owner
  enters secrets themselves.
- **Production:**
  - Every deploy and every database write needs the owner's explicit go-ahead, **each time**.
  - Always `--dry-run` first. No seed or test data in production.
- **Git:**
  - Commit or push only when asked, never on `main`, never commit `stop.txt`.
  - Commit messages in French, ending with the Co-Authored-By line.
- **Downloads and data:**
  - Downloads need the owner's permission.
  - Never send the owner's e-mail address to any service.
  - Don't change the owner's real data (shopping list, recipes) without asking.
- **Wikimedia User-Agent:** `Faitout/1.0 (https://loic-lemarchand.github.io/; Android app)`.

## 12. Suggested next steps (in order)

1. **Commit** the 2026-11-06 → 11-09 work on the feature branch, once the owner says so. It is a
   large set, so consider a few commits by topic.
2. **Owner items in §7.** `AI_DAILY_IMAGE_LIMIT`, limits and budget alerts come first, since
   production is live.
3. **Remove `gemini-2.5-flash`** from `FALLBACK_MODELS` in `_shared/gemini.ts` (it returns 404), then
   redeploy after a go-ahead.
4. **Tag phone-parsed recipes** (§7), e.g. with a light AI tag call or local rules.
5. **Add the Google sign-in button**, then set up the OAuth client (owner).
6. **Prepare Play:** create the keystore (the owner types the passwords), build the release
   bundles, start the closed test.
7. **Finish the watch:** Tile and complication (task 47), then the final check and the manual test
   document (task 48).
8. **Update `tasks.md`** for the 2026-11-08/09 work (the Mammouth, Cloudflare, phone-parsing and
   self-test blocks).
