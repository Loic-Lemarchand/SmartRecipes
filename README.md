# SmartRecipes

Application Android + Wear OS de recettes. On importe une recette depuis n'importe où (lien, texte
copié, capture d'écran, partage depuis un réseau social), une IA la structure (titre, image,
ingrédients, étapes), et elle est rangée dans le cloud : collections, liste de courses, mode
cuisine. La montre sert à consulter et à cuisiner la recette au poignet.

V1 : bibliothèque personnelle, coût d'infrastructure de 0 €. Cahier des charges complet :
[`SDD.md`](SDD.md).

## Modules

| Module | Rôle |
|---|---|
| `app` | Application téléphone (Jetpack Compose, Material 3) |
| `wear` | Application Wear OS autonome (Compose for Wear OS, Material 3) |
| `shared` | Domaine, cache Room, moteur de synchronisation, accès Supabase (bibliothèque Android) |
| `supabase/` | Schéma SQL (migrations + tests pgTAP) et Edge Functions Deno (`parse-recipe`, `create-device-session`, `redeem-device-session`, `delete-account`) |

Le cloud (Supabase) est la seule source de vérité : le téléphone et la montre y lisent et y
écrivent chacun directement, avec un cache Room local. La Wearable Data Layer ne sert qu'à
connecter la montre via le téléphone.

## Prérequis

- Android Studio (version stable), JDK 17, Android SDK Platform 36.
- Un fichier `local.properties` à la racine (non versionné) :
  ```properties
  sdk.dir=C\:\\Users\\<vous>\\AppData\\Local\\Android\\Sdk
  SUPABASE_URL=https://<ref>.supabase.co
  SUPABASE_ANON_KEY=<clé anon publique>
  GOOGLE_WEB_CLIENT_ID=<id client OAuth Web>.apps.googleusercontent.com
  ```
- **Même `applicationId` (`com.smartrecipes`) et même clé de signature pour `app` et `wear`.** La
  Data Layer ne livre les messages qu'entre applications identiques sur ces deux points : sans
  cela, la montre ne peut pas se connecter. Les builds debug le respectent déjà. Pour la release,
  voir `keystore.properties` dans la checklist ci-dessous.

Déploiement du backend, secrets, Google Sign-In, signature release, émulateurs :
[`docs/setup-checklist.md`](docs/setup-checklist.md).

## Construire et tester

```powershell
.\gradlew.bat assembleDebug          # app + wear
.\gradlew.bat check                  # ktlint, detekt, Konsist, tests unitaires des 3 modules
```

Edge Functions (Deno) :

```powershell
cd supabase\functions
deno test --allow-all
```

Tests SQL (Docker + Supabase CLI) : `supabase start`, `supabase db reset`, `supabase test db`.

Pour lancer les apps : configuration `app` sur un émulateur téléphone (image Google Play),
configuration `wear` sur un émulateur Wear OS appairé au téléphone.

## Documentation

| Document | Contenu |
|---|---|
| [`SDD.md`](SDD.md) | Cahier des charges (source de vérité) |
| [`HANDOFF.md`](HANDOFF.md) | État actuel, vérifications, prochaines étapes, pièges connus |
| [`docs/setup-checklist.md`](docs/setup-checklist.md) | Étapes de configuration qui demandent vos comptes |
| [`.kiro/specs/smart-recipes/requirements.md`](.kiro/specs/smart-recipes/requirements.md) | Exigences (EARS) |
| [`.kiro/specs/smart-recipes/design.md`](.kiro/specs/smart-recipes/design.md) | Conception technique |
| [`.kiro/specs/smart-recipes/tasks.md`](.kiro/specs/smart-recipes/tasks.md) | Plan des 48 tâches et avancement |
