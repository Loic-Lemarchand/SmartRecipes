package com.smartrecipes.mobile.importing

import com.smartrecipes.shared.domain.model.ImportDraft
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Transmet le brouillon importé de l'écran d'import à l'écran de validation sans le sérialiser
 * dans la navigation (le brouillon n'est pas persisté tant que l'utilisateur n'a pas validé).
 */
@Singleton
class ImportDraftHolder @Inject constructor() {
    @Volatile
    var draft: ImportDraft? = null

    /** Hachages des liens du presse-papiers déjà proposés (un lien n'est proposé qu'une fois). */
    @Volatile
    var proposedLinkHashes: Set<String> = emptySet()
}
