package com.smartrecipes.shared.config

import java.security.MessageDigest
import java.util.UUID

/**
 * Identifiants déterministes (UUID v5) pour les tables dont l'id est calculé, afin que le
 * téléphone, la montre (et un futur client) produisent le même identifiant sans se concerter
 * (design §4.3).
 *
 * Règle : nom = `"<a>:<b>"`, chaque UUID sous sa forme canonique à 36 caractères en minuscules,
 * encodé en UTF-8. `java.util.UUID` ne fournit que la v3 : la v5 est codée ici via SHA-1.
 */
object DeterministicIds {
    val NS_USER_RECIPE_STATE: UUID = UUID.fromString("3f6c2a1e-8b4d-4c7a-9e21-5d0b7f9a6c13")
    val NS_COLLECTION_RECIPE: UUID = UUID.fromString("a7d94e05-2c61-4f3b-8a5e-91c2e6b04d78")

    fun userRecipeState(ownerId: UUID, recipeId: UUID): UUID =
        uuidV5(NS_USER_RECIPE_STATE, "$ownerId:$recipeId")

    fun collectionRecipe(collectionId: UUID, recipeId: UUID): UUID =
        uuidV5(NS_COLLECTION_RECIPE, "$collectionId:$recipeId")

    /** RFC 9562 §5.5 : SHA-1(octets de l'espace de noms ‖ nom UTF-8), version 5, variante RFC. */
    internal fun uuidV5(namespace: UUID, name: String): UUID {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update(toBytes(namespace))
        digest.update(name.toByteArray(Charsets.UTF_8))
        val hash = digest.digest()

        // Version 5 (bits 12-15 du time_hi_and_version) et variante RFC 4122 (bits 6-7 du clock_seq).
        hash[6] = ((hash[6].toInt() and 0x0F) or 0x50).toByte()
        hash[8] = ((hash[8].toInt() and 0x3F) or 0x80).toByte()

        var msb = 0L
        var lsb = 0L
        for (i in 0 until 8) msb = (msb shl 8) or (hash[i].toLong() and 0xFF)
        for (i in 8 until 16) lsb = (lsb shl 8) or (hash[i].toLong() and 0xFF)
        return UUID(msb, lsb)
    }

    private fun toBytes(uuid: UUID): ByteArray {
        val bytes = ByteArray(16)
        val msb = uuid.mostSignificantBits
        val lsb = uuid.leastSignificantBits
        for (i in 0 until 8) bytes[i] = (msb ushr (8 * (7 - i))).toByte()
        for (i in 8 until 16) bytes[i] = (lsb ushr (8 * (15 - i))).toByte()
        return bytes
    }
}
