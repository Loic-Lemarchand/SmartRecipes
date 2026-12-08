package com.smartrecipes.shared.data.sync

import com.smartrecipes.shared.data.local.entity.WriteOp

/**
 * Registre des tables synchronisées et de l'opération d'écriture autorisée par table
 * (design §7.2, §7.4). Toute opération non conforme est une erreur de programmation signalée par
 * [requireAllowed] (`IllegalArgumentException`).
 *
 * Récapitulatif (§7.2) :
 * - `profiles` → PATCH uniquement (la ligne est créée par le trigger serveur) ;
 * - `user_recipe_state` → ENSURE_THEN_PATCH uniquement (la ligne peut ne pas exister) ;
 * - `shopping_items` → UPSERT (ligne complète, téléphone) ou PATCH (`is_checked`) ;
 * - `shopping_lists` → UPSERT (création) ou PATCH (`deleted_at` : fusion des listes en double) ;
 * - `cook_events` → UPSERT (insertion) ;
 * - autres tables → UPSERT ;
 * - `meal_plan_entries`, `meal_plan_weeks` → UPSERT (S28) ;
 * - `device_sessions`, `households`, `household_members` → hors file (écrits par le serveur).
 */
object SyncTable {

    const val PROFILES = "profiles"
    const val USER_PREFERENCES = "user_preferences"
    const val RECIPES = "recipes"
    const val INGREDIENTS = "ingredients"
    const val STEPS = "steps"
    const val COLLECTIONS = "collections"
    const val COLLECTION_RECIPES = "collection_recipes"
    const val SHOPPING_LISTS = "shopping_lists"
    const val SHOPPING_ITEMS = "shopping_items"
    const val USER_RECIPE_STATE = "user_recipe_state"
    const val COOK_EVENTS = "cook_events"
    const val DEVICE_SESSIONS = "device_sessions"
    const val HOUSEHOLDS = "households"
    const val HOUSEHOLD_MEMBERS = "household_members"
    const val MEAL_PLAN_ENTRIES = "meal_plan_entries"
    const val MEAL_PLAN_WEEKS = "meal_plan_weeks"

    /** Tables partagées par une famille (S28) : relues entièrement quand on la rejoint. */
    val FAMILY_SHARED: List<String>
        get() = listOf(PROFILES, SHOPPING_LISTS, SHOPPING_ITEMS, MEAL_PLAN_ENTRIES, MEAL_PLAN_WEEKS)

    /** Tables tirées en direct pendant qu'un écran Courses ou Planning est ouvert (N10). */
    val FAMILY_LIVE: List<String>
        get() = listOf(
            HOUSEHOLDS,
            HOUSEHOLD_MEMBERS,
            SHOPPING_LISTS,
            SHOPPING_ITEMS,
            MEAL_PLAN_ENTRIES,
            MEAL_PLAN_WEEKS
        )

    /** Ordre parent → enfant du pull/push (design §7.4). */
    val pullOrder: List<String> = listOf(
        USER_PREFERENCES,
        // Avant les profils et les listes : rejoindre une famille fait relire ses tables (S28).
        HOUSEHOLDS,
        HOUSEHOLD_MEMBERS,
        PROFILES,
        RECIPES,
        INGREDIENTS,
        STEPS,
        COLLECTIONS,
        COLLECTION_RECIPES,
        SHOPPING_LISTS,
        SHOPPING_ITEMS,
        MEAL_PLAN_ENTRIES,
        MEAL_PLAN_WEEKS,
        USER_RECIPE_STATE,
        COOK_EVENTS,
        DEVICE_SESSIONS
    )

    /** Opérations autorisées pour chaque table. `device_sessions` est absente (hors file). */
    private val allowedOps: Map<String, Set<WriteOp>> = mapOf(
        PROFILES to setOf(WriteOp.PATCH),
        USER_RECIPE_STATE to setOf(WriteOp.ENSURE_THEN_PATCH),
        SHOPPING_ITEMS to setOf(WriteOp.UPSERT, WriteOp.PATCH),
        COOK_EVENTS to setOf(WriteOp.UPSERT),
        USER_PREFERENCES to setOf(WriteOp.UPSERT),
        RECIPES to setOf(WriteOp.UPSERT),
        INGREDIENTS to setOf(WriteOp.UPSERT),
        STEPS to setOf(WriteOp.UPSERT),
        COLLECTIONS to setOf(WriteOp.UPSERT),
        COLLECTION_RECIPES to setOf(WriteOp.UPSERT),
        SHOPPING_LISTS to setOf(WriteOp.UPSERT, WriteOp.PATCH),
        MEAL_PLAN_ENTRIES to setOf(WriteOp.UPSERT),
        MEAL_PLAN_WEEKS to setOf(WriteOp.UPSERT)
    )

    /** Vrai si [table] peut passer par la file d'écritures (toutes sauf `device_sessions`). */
    fun isQueueable(table: String): Boolean = allowedOps.containsKey(table)

    /** Opérations autorisées pour [table], ou ensemble vide si la table est hors file. */
    fun allowedOps(table: String): Set<WriteOp> = allowedOps[table].orEmpty()

    /**
     * Vérifie qu'une opération [op] est autorisée sur [table]. Lève [IllegalArgumentException]
     * sinon (fatal en debug, couvert par un test unitaire, §7.2).
     */
    fun requireAllowed(table: String, op: WriteOp) {
        val allowed = allowedOps[table]
        require(allowed != null) {
            "Table « $table » absente du registre SyncTable (ou hors file comme device_sessions)."
        }
        require(op in allowed) {
            "Opération $op interdite sur « $table » ; autorisées : ${allowed.joinToString()}."
        }
    }
}

/**
 * Tables tirées par cet appareil, fournies par chaque application : le téléphone tire tout sauf
 * `device_sessions` ; la montre se limite à ce qu'elle affiche (recettes, collections, courses,
 * états personnels).
 */
class PulledTables(val tables: List<String>)
