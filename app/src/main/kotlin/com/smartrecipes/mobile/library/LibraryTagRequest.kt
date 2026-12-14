package com.smartrecipes.mobile.library

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Étiquette à afficher dans la bibliothèque, demandée depuis un autre écran (étiquette touchée sur
 * la fiche d'une recette). La bibliothèque la prend, filtre sur elle seule, puis l'efface.
 */
@Singleton
class LibraryTagRequest @Inject constructor() {
    private val _tag = MutableStateFlow<String?>(null)
    val tag: StateFlow<String?> = _tag.asStateFlow()

    fun show(tag: String) {
        _tag.value = tag
    }

    fun consume() {
        _tag.value = null
    }
}
