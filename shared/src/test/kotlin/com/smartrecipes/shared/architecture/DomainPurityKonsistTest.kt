package com.smartrecipes.shared.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.verify.assertFalse
import org.junit.jupiter.api.Test

/**
 * Pureté de la couche domaine (design §2.2, §14) : aucun fichier de `domain` ne doit importer
 * `android.*`. Garantit que le domaine reste testable en JVM pure.
 */
class DomainPurityKonsistTest {

    @Test
    fun `le domaine n'importe jamais android`() {
        Konsist
            .scopeFromPackage("com.smartrecipes.shared.domain..")
            .files
            .assertFalse { file ->
                file.imports.any { import -> import.name.startsWith("android.") }
            }
    }
}
