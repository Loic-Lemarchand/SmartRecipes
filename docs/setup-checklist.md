# SmartRecipes — setup checklist

What's needed, and why. Checked against the repo on 2026-11-03.

## 1. Tools (one-off)

| # | Tool | Needed for | Install | Check |
|---|---|---|---|---|
| 1 | Supabase CLI | everything in §2–§3 | `scoop bucket add supabase https://github.com/supabase/scoop-bucket.git` then `scoop install supabase` (or run it via `npx supabase …`; a global `npm i -g supabase` is **not supported**) | `supabase --version` |
| 2 | Docker Desktop | **only** the local tests in §6 (`db reset`, `test db`). Not needed for `db push` or for deploying functions | docker.com, then start it | `docker ps` |
| 3 | Deno | only the Edge Function tests in §6 | `irm https://deno.land/install.ps1 \| iex` (or `winget install DenoLand.Deno`) | `deno --version` |
| — | ~~Node.js~~ | **Not needed.** The functions' `npm:` imports are resolved by Deno and bundled by the CLI | — | — |
| — | Android Studio, JDK 17, SDK 36 | already installed | — | — |

## 2. Deploy the backend to the hosted project (`gddlqvgzoyixfzxctmyq`)

Login already works; these steps add the schema and the functions.

4. `supabase login` (paste an access token from the dashboard).
5. From the repo root: `supabase link --project-ref gddlqvgzoyixfzxctmyq` (asks for the **database password**).
6. `supabase db push` applies the 14 migrations: extensions, tables, triggers, RPCs (search, quota, device sessions), pg_cron purge job, realtime publication, RLS, `recipe-images` bucket.
   - `seed.sql` is **not** pushed. That's what you want: it creates test users and is for local use only.
   - If it fails on `create extension pg_cron`: Dashboard → Database → Extensions → enable `pg_cron`, then push again.
7. Check: Dashboard → Table Editor shows `recipes`, `ingredients`, `collections`, `device_sessions`, … and Storage shows `recipe-images`.
8. Auth settings. `config.toml` is **not** applied by `db push`, so set these in the dashboard:
   - Authentication → Providers → Email → "Confirm email" OFF (already done).
   - Authentication → URL Configuration → Redirect URLs: add `smartrecipes://auth/callback` (password-reset link back into the app).

## 3. AI import + watch sign-in (Edge Functions)

9. Set the Gemini key as a **server secret** (never in the app or `local.properties`):
   `supabase secrets set GEMINI_API_KEY=<your AIza… key>`
10. Optional, defaults shown: `supabase secrets set AI_DAILY_LIMIT_PER_USER=20 AI_DAILY_LIMIT_GLOBAL=200 GEMINI_MODEL=gemini-2.5-flash`
11. Deploy all four functions in one go (each one's `verify_jwt` setting is read from `supabase/config.toml`):
    `supabase functions deploy`
    If the CLI complains that Docker isn't running, add `--use-api`.
12. Test: Import → paste a recipe text in the app. It should come back parsed.

## 4. Google Sign-In (optional; email/password already works)

13. Google Cloud Console → APIs & Services → Credentials:
    - OAuth client ID of type **Web application**: note its client ID and secret.
    - OAuth client ID of type **Android**: package `com.smartrecipes` plus the debug SHA-1:
      `keytool -list -v -keystore %USERPROFILE%\.android\debug.keystore -alias androiddebugkey -storepass android -keypass android`
      (Add the release SHA-1 too once §5 is done.)
14. Supabase → Authentication → Providers → Google: enable it, paste the **Web** client ID and secret.
15. `local.properties`: `GOOGLE_WEB_CLIENT_ID=<Web client ID>.apps.googleusercontent.com` (the Web ID, not the Android one and not the Gemini key). Sync Gradle.
16. The Google button isn't wired in the app yet; these steps only prepare the backend.

## 5. Release signing (only for a release APK / Play Store)

17. `keytool -genkeypair -v -keystore smartrecipes.keystore -alias smartrecipes -keyalg RSA -keysize 2048 -validity 10000` (in the repo root; `*.keystore` is git-ignored).
18. `keystore.properties` in the repo root (git-ignored):
    ```
    storeFile=smartrecipes.keystore
    storePassword=...
    keyAlias=smartrecipes
    keyPassword=...
    ```
    `:app` and `:wear` both use it. Watch sign-in only works if both apps share the same signing key **and** the same applicationId (`com.smartrecipes`, already set). Debug builds already satisfy this, because both use the same debug keystore.
19. **Back up the keystore and passwords.** If you lose them, you can never update the app on Play again.

## 6. Wear OS (to try the watch app)

20. Device Manager → create a Wear OS emulator. The phone emulator must be a **Google Play** image. Pair them with Device Manager → "Pair Wearable".
21. Install both the `app` and `wear` run configurations.
22. Watch sign-in also needs §2 and §3 (the `create-device-session` and `redeem-device-session` functions). The watch-side wiring is in progress; see HANDOFF.md §8.2.

## 7. Verification

23. SQL tests, local (needs Docker): `supabase start`, `supabase db reset`, `supabase test db`.
24. Edge Function tests: `cd supabase/functions` then `deno test --allow-all`.
25. Full Gradle check: `.\gradlew.bat assembleDebug check` (compile + ktlint + detekt + Konsist + unit tests for all 3 modules). It has never run, so expect style fixes on the first run.

Never run yet: steps 23–25 (no Docker or Deno until now, and `check` was never run).
