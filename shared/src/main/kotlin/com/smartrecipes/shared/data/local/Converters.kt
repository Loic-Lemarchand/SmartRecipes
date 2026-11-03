package com.smartrecipes.shared.data.local

import androidx.room.TypeConverter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Convertisseurs Room (design §7.1) :
 * - les listes de chaînes (`tags`, `diet_flags`, `checked_ingredient_ids`, `source_recipe_ids`,
 *   `pantry_staples`) sont stockées en JSON ;
 * - les [java.time.Instant] en `Long` (millisecondes epoch UTC) ;
 * - les énumérations sont persistées par leur nom (conversion dans les entités).
 *
 * Les `Instant` sont gérés en amont (entités en `Long`) ; ce convertisseur ne porte que les
 * listes, afin de garder un schéma stable et lisible.
 */
object Converters {

    private val json = Json { encodeDefaults = true }
    private val stringListSerializer = ListSerializer(String.serializer())

    @TypeConverter
    fun stringListToJson(value: List<String>?): String =
        json.encodeToString(stringListSerializer, value ?: emptyList())

    @TypeConverter
    fun jsonToStringList(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(stringListSerializer, value) }
            .getOrDefault(emptyList())
    }
}
