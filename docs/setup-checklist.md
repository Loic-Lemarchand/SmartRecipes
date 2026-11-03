# SmartRecipes — setup checklist

Setup steps that need your accounts, secrets or devices. Updated 2026-11-03.

**Status:** ✅ done · ⬜ to do (by you) · ➖ optional

## 1. Tools

| | Tool | Needed for | Install | Check |
|---|---|---|---|---|
| ✅ | Supabase CLI 3.0.0 | §2, §3 | installed with scoop. Otherwise: `scoop bucket add supabase https://github.com/supabase/scoop-bucket.git` then `scoop install supabase` (installs Scoop first if needed: [scoop.sh](https://scoop.sh)). Or run it with no install via `npx supabase …`. A global `npm i -g supabase` is **not supported**. | `supabase --version` |
| ✅ | Docker Desktop | **only** the local stack and SQL tests (§7). Not needed for `db push` or deploying functions | docker.com, then start it | `docker ps` |
| ✅ | Deno 2.9.8 | Edge Function tests | installed with `winget install DenoLand.Deno` | `deno --version` (open a new terminal first) |
| ✅ | Android Studio, JDK 17, SDK 36 | the apps | — | — |

Node.js isn't needed: the functions' `npm:` imports are resolved by Deno.

## 2. Backend on the hosted project (`gddlqvgzoyixfzxctmyq`)

1. ✅ `supabase login` (asks for an access token from the dashboard).
2. ✅ `supabase link --project-ref gddlqvgzoyixfzxctmyq` (asks for the **database password**). Run every `supabase` command **from the repo root**: from another folder the CLI finds no migrations or functions. If a command says "not linked", pass `--remote=gddlqvgzoyixfzxctmyq`.
3. ✅ `supabase db push --remote` applies the 14 migrations (tables, triggers, RPCs, pg_cron purge, realtime, RLS, `recipe-images` bucket). Applied 2026-11-04: 15 tables, all with RLS, bucket and cron job present.
   - `seed.sql` is **not** pushed, which is what you want: it creates test users for local use only.
   - `--remote` is required: since CLI 3, `db push` targets the local stack by default. Preview first with `supabase db push --remote --dry-run`.
   - If it fails on `create extension pg_cron`, enable `pg_cron` in Dashboard → Database → Extensions, then push again.
4. ✅ Check in the dashboard: Table Editor shows `recipes`, `ingredients`, `collections`, `device_sessions`, …; Storage shows `recipe-images`.
5. Auth settings. `db push` doesn't apply `config.toml`, so set these in the dashboard:
   - ✅ Authentication → Providers → Email → "Confirm email" OFF.
   - ⬜ Authentication → URL Configuration → Redirect URLs: add `smartrecipes://auth/callback` (password-reset link back into the app).

## 3. AI import and watch sign-in (Edge Functions)

6. ✅ Gemini key as a **server secret** (never in the app or `local.properties`):
   `supabase secrets set GEMINI_API_KEY=<your AIza… key>`
7. ➖ Defaults shown: `supabase secrets set AI_DAILY_LIMIT_PER_USER=20 AI_DAILY_LIMIT_GLOBAL=200 GEMINI_MODEL=gemini-2.5-flash`
8. ✅ Deploy the four functions (each one's `verify_jwt` comes from `supabase/config.toml`):
   `supabase functions deploy` (add `--use-api` if the CLI complains that Docker isn't running).
9. ⬜ Test: in the app, Import → paste a recipe text → it comes back parsed.

## 4. Google Sign-In ➖ (email/password already works)

10. ⬜ Google Cloud Console → APIs & Services → Credentials:
    - OAuth client ID, type **Web application**: note the client ID and secret.
    - OAuth client ID, type **Android**: package `com.smartrecipes`, debug SHA-1
      `37:7C:53:14:5A:91:83:5E:E0:D6:D2:FD:23:0D:76:F1:2A:3C:33:0C` ✅ (read with
      `.\gradlew.bat :app:signingReport`). Add the release SHA-1 after §5.
11. ⬜ Supabase → Authentication → Providers → Google: enable it, paste the **Web** client ID and secret.
12. ⬜ `local.properties`: `GOOGLE_WEB_CLIENT_ID=<Web client ID>.apps.googleusercontent.com`, then sync Gradle.
13. The Google button isn't wired in the app yet: these steps only prepare the backend.

## 5. Release signing ➖ (only for a release APK / Play Store)

14. ⬜ In the repo root (`*.keystore` is git-ignored):
    `keytool -genkeypair -v -keystore smartrecipes.keystore -alias smartrecipes -keyalg RSA -keysize 2048 -validity 10000`
    `keytool` isn't on the PATH: use the one in Android Studio's `jbr\bin` folder.
15. ⬜ `keystore.properties` in the repo root (git-ignored), used by both `:app` and `:wear`:
    ```
    storeFile=smartrecipes.keystore
    storePassword=...
    keyAlias=smartrecipes
    keyPassword=...
    ```
16. ⬜ **Back up the keystore and its passwords.** If you lose them, you can never update the app on Play.

Watch sign-in requires `app` and `wear` to share the applicationId (`com.smartrecipes`, set) and the signing key. Debug builds already do.

## 6. Wear OS emulators

17. ⬜ Device Manager → create a Wear OS emulator. The phone emulator must be a **Google Play** image. Pair them with "Pair Wearable".
18. ⬜ Run the `app` and `wear` configurations. Watch sign-in also needs §2 and §3.

## 7. Verification

| | Check | Result |
|---|---|---|
| ✅ | `.\gradlew.bat assembleDebug check` (compile, ktlint, detekt, Konsist, unit tests) | green, 2026-11-03 |
| ✅ | `cd supabase\functions` then `deno test --allow-all` | 23/23, 2026-11-03 |
| ✅ | `supabase start` then `supabase test db` (pgTAP; Docker Desktop must be running) | 36/36, 2026-11-03 |

The local stack listens on ports **5532x** (API `55321`, DB `55322`, Studio `55323`) instead of
Supabase's default 5432x: Windows reserves 54241–54340 on this machine (see `netsh int ipv4 show
excludedportrange protocol=tcp`). Stop it with `supabase stop` when you're done.
