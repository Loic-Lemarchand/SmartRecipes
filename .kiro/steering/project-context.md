# Project context

SmartRecipes: a multi-module Android project in Kotlin and Jetpack Compose, backed by Supabase.
- `app`: phone/tablet app, Material 3 Compose.
- `wear`: standalone Wear OS app, `androidx.wear.compose` Material 3, for round and square screens.
- `shared`: domain, Room cache, sync engine and Supabase access, used by both apps.
- `supabase/`: SQL migrations + pgTAP tests, Deno Edge Functions.

Specs: `SDD.md` (source of truth), then `.kiro/specs/smart-recipes/{requirements,design,tasks}.md`.
Current state and next steps: `HANDOFF.md`.

## Conventions
- Kotlin DSL (`*.gradle.kts`); dependency versions only in `gradle/libs.versions.toml`.
- Code style: ktlint `android_studio` style (see `.editorconfig`) and detekt
  (`config/detekt/detekt.yml`). `.\gradlew.bat assembleDebug check` must stay green.
- The domain (`shared/.../domain`) never imports `android.*` (enforced by Konsist).
- Prefer small, testable composables and state hoisting.
- Keep Android permissions to what the spec requires (network, notifications, timers).
- `app` and `wear` share `applicationId` `com.smartrecipes` and the same signing key: the Wear
  Data Layer depends on it.
- Keep the Wear OS `uses-feature android.hardware.type.watch` and the `standalone` metadata.
- No secrets in the repo: `local.properties` and `keystore.properties` are git-ignored; the Gemini
  key exists only as a Supabase secret.
- Keep `.kiro/` under version control; ignore only generated caches.
