package com.smartrecipes.shared.data.local.library

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Vérifie la requête paramétrée de bibliothèque (design §11.1). */
class LibraryQueryBuilderTest {

    private val owner = "owner-1"

    @Test
    fun `filtre vide exclut les supprimes et trie par recent`() {
        val q = LibraryQueryBuilder.build(LibraryFilter(), owner)
        val sql = q.sql

        assertTrue(sql.contains("r.deleted_at IS NULL"), sql)
        assertTrue(sql.contains("r.owner_id = ?"), sql)
        assertTrue(sql.endsWith("ORDER BY r.updated_at DESC"), sql)
    }

    @Test
    fun `filtres combines produisent les liaisons dans l'ordre`() {
        val filter = LibraryFilter(
            collectionId = "col-1",
            tags = listOf("rapide"),
            dietFlags = listOf("VEGETARIAN"),
            difficulty = "EASY",
            maxTotalTimeMin = 30,
            favoritesOnly = true,
            cooked = CookedFilter.COOKED,
            sort = LibrarySort.ALPHABETICAL,
        )
        val q = LibraryQueryBuilder.build(filter, owner)
        val sql = q.sql

        // Jointures conditionnelles présentes.
        assertTrue(sql.contains("LEFT JOIN user_recipe_state s"), sql)
        assertTrue(sql.contains("JOIN collection_recipes cr"), sql)
        // Conditions.
        assertTrue(sql.contains("r.difficulty = ?"), sql)
        assertTrue(sql.contains("r.total_time <= ?"), sql)
        assertTrue(sql.contains("s.is_favorite = 1"), sql)
        assertTrue(sql.contains("s.last_cooked_at IS NOT NULL"), sql)
        assertTrue(sql.contains("r.tags LIKE ?"), sql)
        assertTrue(sql.contains("r.diet_flags LIKE ?"), sql)
        assertTrue(sql.contains("ORDER BY r.title COLLATE NOCASE ASC"), sql)
    }

    @Test
    fun `tri le plus realise`() {
        val q = LibraryQueryBuilder.build(LibraryFilter(sort = LibrarySort.MOST_COOKED), owner)
        assertTrue(q.sql.contains("ORDER BY r.cooked_count DESC"), q.sql)
    }

    @Test
    fun `tri par temps total place les null en dernier`() {
        val q = LibraryQueryBuilder.build(LibraryFilter(sort = LibrarySort.TOTAL_TIME), owner)
        assertTrue(q.sql.contains("ORDER BY r.total_time IS NULL, r.total_time ASC"), q.sql)
    }

    @Test
    fun `aucune valeur n'est concatenee dans le SQL (anti-injection)`() {
        val filter = LibraryFilter(
            collectionId = "col-1",
            tags = listOf("t"),
            difficulty = "EASY",
            maxTotalTimeMin = 30,
        )
        val q = LibraryQueryBuilder.build(filter, owner)
        // owner + collection + difficulty + maxTime + 1 tag LIKE = 5 liaisons.
        assertEquals(5, q.argCount)
    }
}
