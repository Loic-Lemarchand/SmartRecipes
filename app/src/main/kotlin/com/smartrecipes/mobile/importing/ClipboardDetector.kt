package com.smartrecipes.mobile.importing

import com.smartrecipes.shared.domain.normalization.UrlNormalizer
import java.security.MessageDigest

/**
 * Détection du presse-papiers (design §10.1, EX-06). Logique pure : décide si un lien copié doit
 * être proposé à l'import. Un même lien n'est proposé qu'une fois (dédup par SHA-256 du lien
 * normalisé, mémorisé par l'appelant).
 */
object ClipboardDetector {

    /**
     * @param clipboardText contenu brut du presse-papiers.
     * @param alreadyProposedHashes hachages des liens déjà proposés.
     * @return le lien à proposer et son hachage, ou null si rien à proposer.
     */
    fun detectLink(clipboardText: String?, alreadyProposedHashes: Set<String>): Proposal? {
        val text = clipboardText?.trim().orEmpty()
        if (text.isEmpty()) return null
        val firstToken = text.substringBefore(" ").substringBefore("\n")
        val normalized = UrlNormalizer.normalize(firstToken) ?: return null
        val hash = sha256(normalized)
        if (hash in alreadyProposedHashes) return null
        return Proposal(url = firstToken, hash = hash)
    }

    data class Proposal(val url: String, val hash: String)

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
