package com.smartrecipes.shared.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Langues de l'interface (demandé le 2026-11-07 : anglais et français, prêt pour d'autres).
 *
 * Ajouter une langue :
 * 1. une entrée ici (code BCP 47 et nom dans la langue elle-même) ;
 * 2. les fichiers `values-xx/strings*.xml` des modules `shared`, `app` et `wear` (les clés absentes
 *    retombent sur l'anglais de `values/`) ;
 * 3. une ligne dans `res/xml/locales_config.xml` de `app` et de `wear` ;
 * 4. côté serveur, le code dans les `locale` acceptés (`parse-recipe`, `recipe-ai`,
 *    `tidy-shopping-list`), sinon [AppLocale.contentLanguage] envoie l'anglais.
 */
enum class AppLanguage(val tag: String?, val nativeName: String?) {
    /** Langue du téléphone (ou de la montre) si elle est proposée, sinon anglais. */
    SYSTEM(null, null),
    ENGLISH("en", "English"),
    FRENCH("fr", "Français");

    companion object {
        /** Langues réellement traduites, dans l'ordre d'affichage du choix. */
        val translated: List<AppLanguage> = entries.filter { it.tag != null }

        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag != null && it.tag == tag?.substringBefore('-') } ?: SYSTEM
    }
}

/** Langue effective de l'application (après choix de l'utilisateur ou langue du système). */
object AppLocale {

    /** Codes traduits ; l'anglais (`values/`) sert de repli. */
    val supportedTags: Set<String> = AppLanguage.translated.mapNotNull { it.tag }.toSet()

    /**
     * Langue du contenu demandé au serveur (recettes analysées ou générées, réponses de l'IA,
     * étiquettes) : celle de l'interface si elle est traduite, sinon l'anglais.
     */
    fun contentLanguage(): String =
        Locale.getDefault().language.takeIf { it in supportedTags } ?: AppLanguage.ENGLISH.tag!!
}

/**
 * Choix de langue propre à l'application. Android 13+ : langue par application du système
 * (`LocaleManager`, aussi réglable dans Paramètres › Langues des applications). Avant : choix
 * mémorisé ici et appliqué par [wrap] dans `attachBaseContext` de l'application et des activités.
 */
object AppLanguageSettings {
    private const val PREFS = "app_language"
    private const val KEY_TAG = "tag"

    fun current(context: Context): AppLanguage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
        if (locales.isEmpty) AppLanguage.SYSTEM else AppLanguage.fromTag(locales[0].toLanguageTag())
    } else {
        AppLanguage.fromTag(prefs(context).getString(KEY_TAG, null))
    }

    /** Applique [language] ; avant Android 13, l'activité doit être recréée par l'appelant. */
    fun set(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java).applicationLocales =
                language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        } else {
            prefs(context).edit().putString(KEY_TAG, language.tag).apply()
        }
    }

    /** Avant Android 13 : contexte dans la langue choisie (sans effet après, le système s'en charge). */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val tag = prefs(base).getString(KEY_TAG, null) ?: return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(config)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
