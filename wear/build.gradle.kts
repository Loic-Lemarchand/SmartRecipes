import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

// Signature de release partagée avec l'app téléphone : lue depuis keystore.properties (git-ignored).
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.smartrecipes.wear"
    compileSdk = 36

    defaultConfig {
        // Même identifiant que le téléphone (Data Layer) ; code de version = téléphone + 1.
        applicationId = "io.github.loic_lemarchand.faitout"
        minSdk = 30
        targetSdk = 36
        versionCode = providers.gradleProperty("app.versionCode").get().toInt() + 1
        versionName = providers.gradleProperty("app.versionName").get()
        // Même suffixe que l'app téléphone pour les builds du cloud (-Papp.idSuffix=.cloud) : la Data
        // Layer ne relie que deux applications au même identifiant, signées avec la même clé.
        manifestPlaceholders["appLabel"] = "@string/app_name"
        providers.gradleProperty("app.idSuffix").orNull?.takeIf { it.isNotBlank() }?.let { suffix ->
            applicationIdSuffix = suffix
            manifestPlaceholders["appLabel"] = "Faitout (cloud)"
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
        // Release (non débogable, rapide) signée avec la clé de debug : s'installe par-dessus le build
        // debug sur la montre, sans la désinstaller ni perdre la connexion. Usage local uniquement.
        create("localRelease") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    buildFeatures { compose = true }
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

/*
 * kotlin-reflect (tiré par postgrest-kt) fait passer chaque `typeOf<T>()` de Ktor par la réflexion
 * complète, qui charge les métadonnées Kotlin intégrées : ~3,5 s au démarrage de la montre (2026-11-07).
 * Sans lui, `typeOf` reste léger. Le code n'utilise ni filtres Postgrest par propriété (`Classe::champ`)
 * ni réflexion Kotlin. Les tests unitaires le gardent (MockK en a besoin).
 */
configurations.matching { it.name.endsWith("RuntimeClasspath") && !it.name.contains("Test") }.configureEach {
    exclude(group = "org.jetbrains.kotlin", module = "kotlin-reflect")
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
}

dependencies {
    implementation(project(":shared"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.wear.compose.material3)
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.androidx.wear.compose.navigation)
    implementation(libs.androidx.wear)
    implementation(libs.androidx.wear.ongoing)
    implementation(libs.androidx.wear.input)
    // Icônes des minuteurs (pause, +1 min, arrêt) ; déjà utilisé par l'app téléphone.
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.play.services.wearable)
    implementation(libs.androidx.wear.remote.interactions)
    // Tuile « Cuisine en cours » et complication du minuteur.
    implementation(libs.androidx.wear.tiles)
    implementation(libs.androidx.wear.protolayout)
    implementation(libs.androidx.wear.protolayout.material)
    implementation(libs.androidx.wear.complications.data.source.ktx)
    implementation(libs.androidx.concurrent.futures)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.coroutines.core)

    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.jupiter.params)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.junit.vintage.engine)
    testImplementation(libs.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
