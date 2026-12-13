import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

// Signature de release partagée entre app et wear : lue depuis keystore.properties (git-ignored).
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.smartrecipes.mobile"
    compileSdk = 36

    defaultConfig {
        // Identifiant Play définitif (2026-11-07) : basé sur le domaine GitHub Pages du propriétaire.
        applicationId = "io.github.loic_lemarchand.mijote"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("app.versionCode").get().toInt()
        versionName = providers.gradleProperty("app.versionName").get()
        // Builds faits dans le cloud (clé de debug différente du PC) : -Papp.idSuffix=.cloud les installe
        // à côté de la version du PC, sous le nom « Mijote (cloud) ». Jamais pour une publication.
        manifestPlaceholders["appLabel"] = "@string/app_name"
        providers.gradleProperty("app.idSuffix").orNull?.takeIf { it.isNotBlank() }?.let { suffix ->
            applicationIdSuffix = suffix
            manifestPlaceholders["appLabel"] = "Mijote (cloud)"
        }
    }

    signingConfigs {
        create("release") {
            if (keystoreProperties.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Téléchargement plus léger (2026-11-07) : code et ressources inutilisés retirés par R8.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Échec explicite si la signature release n'est pas configurée.
            signingConfig = if (keystoreProperties.isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                null
            }
        }
        // Release (réduite par R8, non débogable) signée avec la clé de debug : s'installe par-dessus
        // le build debug, pour tester la version publiée. Usage local uniquement.
        create("localRelease") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        // Banc d'essai de l'IA locale (2026-12-13) : variante à part, « Mijote (banc) », installée à côté
        // de l'application et jamais publiée. Lit les photos de test sur le téléphone (ML Kit) et exporte
        // ce qu'elle voit ; l'analyse se fait sur le PC (supabase/selftest/banc-local.js).
        create("banc") {
            initWith(getByName("localRelease"))
            applicationIdSuffix = ".banc"
            matchingFallbacks += "release"
            manifestPlaceholders["appLabel"] = "Mijote (banc)"
            ndk { abiFilters += "arm64-v8a" }
        }
    }

    // Photos du banc (dossier privé, ignoré par git) copiées dans les ressources de la variante banc seule.
    sourceSets.getByName("banc").assets.srcDir("build/generated/bancAssets")

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.useJUnitPlatform() }
        }
    }
}

kotlin {
    jvmToolchain(17)
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
}

dependencies {
    implementation(project(":shared"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)

    // Supabase (auth téléphone) + sérialisation
    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    // Signalements et acceptation des conditions (RPC), préparation de la publication.
    implementation(libs.supabase.postgrest)
    implementation(libs.kotlinx.serialization.json)

    // WorkManager + Hilt worker
    implementation(libs.androidx.work.runtime)
    // Illustrations de repli dessinées en SVG par l'IA, converties en image.
    implementation(libs.androidsvg)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    // Credential Manager (connexion Google)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.google.id)

    // Data Layer montre (auth de la montre, design §9)
    implementation(libs.play.services.wearable)
    // Photos de recettes lues sur le téléphone (OCR, sans IA quand le texte est net).
    implementation(libs.play.services.mlkit.text.recognition)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Tests
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.jupiter.params)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.junit.vintage.engine)
    testImplementation(libs.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.mockk)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    "bancImplementation"(libs.mlkit.image.labeling)
}

// Banc d'essai : photos de supabase/selftest/images (absentes du dépôt) → ressources de la variante banc.
val copyBancImages by tasks.registering(Sync::class) {
    from(rootProject.file("supabase/selftest/images")) {
        include("**/*.jpg", "**/*.txt")
        into("banc")
    }
    into(layout.buildDirectory.dir("generated/bancAssets"))
}
tasks.matching { it.name.contains("Banc") && it.name != "copyBancImages" }.configureEach { dependsOn(copyBancImages) }
