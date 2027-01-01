package com.smartrecipes.shared.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Base version 1 (schéma exporté `schemas/.../1.json`) ouverte par l'application en version 6 (1 → 6) :
 * les préférences existantes sont gardées et « Mon frigo » démarre vide.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class DatabaseMigrationTest {

    @Test
    fun `la migration 1 vers 2 garde les preferences et ajoute un frigo vide`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        createVersion1(context.getDatabasePath(name))

        val db = Room.databaseBuilder(context, SmartRecipesDatabase::class.java, name)
            .addMigrations(
                SmartRecipesDatabase.MIGRATION_1_2,
                SmartRecipesDatabase.MIGRATION_2_3,
                SmartRecipesDatabase.MIGRATION_3_4,
                SmartRecipesDatabase.MIGRATION_4_5,
                SmartRecipesDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()
        val prefs = db.preferencesDao().find(OWNER)
        val family = db.householdDao().familyOf(OWNER)
        db.close()

        assertEquals("IMPERIAL", prefs?.unitSystem)
        assertEquals(emptyList<String>(), prefs?.fridgeItems)
        assertEquals(null, family)
    }

    /** Recrée la base telle que la version 1 l'écrivait, avec une ligne de préférences. */
    private fun createVersion1(file: File) {
        val schema = Json.decodeFromString(JsonObject.serializer(), File(SCHEMA_V1).readText())["database"]!!.jsonObject
        file.parentFile?.mkdirs()
        val sql = SQLiteDatabase.openOrCreateDatabase(file, null)
        schema["entities"]!!.jsonArray.forEach { entity ->
            val e = entity.jsonObject
            val table = e["tableName"]!!.jsonPrimitive.content
            sql.execSQL(e["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            e["indices"]?.jsonArray?.forEach {
                sql.execSQL(it.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
            e["contentSyncTriggers"]?.jsonArray?.forEach { sql.execSQL(it.jsonPrimitive.content) }
        }
        schema["setupQueries"]!!.jsonArray.forEach { sql.execSQL(it.jsonPrimitive.content) }
        sql.execSQL(
            "INSERT INTO user_preferences (owner_id, unit_system, language, default_servings, diet_flags, " +
                "pantry_staples, smart_collections_enabled, clipboard_import_enabled, updated_at, deleted_at) " +
                "VALUES ('$OWNER', 'IMPERIAL', 'fr', 4, '[]', '[]', 0, 1, 1, NULL)"
        )
        sql.version = 1
        sql.close()
    }

    private companion object {
        const val OWNER = "11111111-1111-4111-8111-111111111111"
        const val SCHEMA_V1 = "schemas/com.smartrecipes.shared.data.local.SmartRecipesDatabase/1.json"
    }
}
