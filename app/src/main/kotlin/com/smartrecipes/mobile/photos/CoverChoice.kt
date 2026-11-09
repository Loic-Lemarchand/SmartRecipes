package com.smartrecipes.mobile.photos

import android.content.Context
import androidx.annotation.StringRes
import com.smartrecipes.mobile.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Image ajoutée d'office à une recette importée dont la page n'a pas de photo. */
enum class CoverSource(@StringRes val label: Int, @StringRes val detail: Int) {
    DRAWING(R.string.cover_drawing, R.string.cover_drawing_detail),
    FREE_PHOTO(R.string.cover_free_photo, R.string.cover_free_photo_detail)
}

/**
 * Choix de l'image automatique des imports (demandé le 2026-11-07) : photo libre de droits (par
 * défaut depuis le 2026-11-07, presque gratuite) ou dessin de l'IA. Réglage propre à l'appareil.
 */
@Singleton
class CoverChoice @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _source = MutableStateFlow(
        CoverSource.entries.firstOrNull { it.name == prefs.getString(KEY_SOURCE, null) } ?: CoverSource.FREE_PHOTO
    )
    val source: StateFlow<CoverSource> = _source.asStateFlow()

    fun set(source: CoverSource) {
        prefs.edit().putString(KEY_SOURCE, source.name).apply()
        _source.value = source
    }

    private companion object {
        const val PREFS = "recipe_cover"
        const val KEY_SOURCE = "auto_source"
    }
}
