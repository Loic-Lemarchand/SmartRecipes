package com.smartrecipes.shared.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.PrimaryKey

/**
 * Index plein texte des recettes (design §7.1, §11.1). `@Fts4` avec le tokenizer `unicode61` et
 * `remove_diacritics=2` (recherche insensible aux accents). Le `rowid` est relié à
 * [RecipeFtsMapEntity] : le dépôt réécrit l'index à chaque écriture ou merge d'une recette ou de
 * ses ingrédients.
 */
@Fts4(tokenizer = "unicode61", tokenizerArgs = ["remove_diacritics=2"])
@Entity(tableName = "recipes_fts")
data class RecipeFtsEntity(
    @ColumnInfo(name = "rowid") @PrimaryKey val rowId: Long,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "ingredients") val ingredients: String,
    @ColumnInfo(name = "tags") val tags: String,
)

/**
 * Table de correspondance entre le `rowid` de l'index FTS (entier auto-incrémenté) et le
 * `recipe_id` (UUID texte). Permet de réécrire l'index sans dépendre d'un rowid implicite.
 */
@Entity(tableName = "recipe_fts_map")
data class RecipeFtsMapEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "rowid") val rowId: Long = 0,
    @ColumnInfo(name = "recipe_id") val recipeId: String,
)
