package com.smartrecipes.shared.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.smartrecipes.shared.data.local.entity.HouseholdEntity
import com.smartrecipes.shared.data.local.entity.HouseholdMemberEntity
import com.smartrecipes.shared.data.local.entity.MealPlanEntryEntity
import com.smartrecipes.shared.data.local.entity.MealPlanWeekEntity
import kotlinx.coroutines.flow.Flow

/** Familles, groupes et leurs membres (S28), tirés du serveur. */
@Dao
interface HouseholdDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHousehold(household: HouseholdEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMember(member: HouseholdMemberEntity)

    @Query("SELECT * FROM household_members WHERE id = :id")
    suspend fun findMember(id: String): HouseholdMemberEntity?

    @Query("DELETE FROM households WHERE id = :id")
    suspend fun deleteHousehold(id: String)

    @Query("DELETE FROM household_members WHERE id = :id")
    suspend fun deleteMember(id: String)

    /** Cercles dont [userId] est membre actif (famille d'abord). */
    @Query(
        "SELECT h.* FROM households h JOIN household_members m ON m.household_id = h.id " +
            "WHERE m.user_id = :userId AND m.deleted_at IS NULL AND h.deleted_at IS NULL " +
            "ORDER BY h.kind = 'GROUP', h.name COLLATE NOCASE"
    )
    fun observeMine(userId: String): Flow<List<HouseholdEntity>>

    /** Membres actifs de tous les cercles actifs de [userId]. */
    @Query(
        "SELECT * FROM household_members WHERE deleted_at IS NULL AND household_id IN " +
            "(SELECT household_id FROM household_members WHERE user_id = :userId AND deleted_at IS NULL) " +
            "ORDER BY joined_at"
    )
    fun observeMembersOfMine(userId: String): Flow<List<HouseholdMemberEntity>>

    /** Famille active de [userId], ou null. */
    @Query(
        "SELECT household_id FROM household_members WHERE user_id = :userId AND kind = 'FAMILY' " +
            "AND deleted_at IS NULL LIMIT 1"
    )
    suspend fun familyOf(userId: String): String?

    @Query(
        "SELECT household_id FROM household_members WHERE user_id = :userId AND kind = 'FAMILY' " +
            "AND deleted_at IS NULL LIMIT 1"
    )
    fun observeFamilyOf(userId: String): Flow<String?>

    /** Cercles actifs de [userId], tous types. */
    @Query("SELECT household_id FROM household_members WHERE user_id = :userId AND deleted_at IS NULL")
    suspend fun activeHouseholdIds(userId: String): List<String>
}

/** Planning des repas synchronisé (S28 : commun à la famille). */
@Dao
interface MealPlanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: MealPlanEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeek(week: MealPlanWeekEntity)

    @Query("SELECT * FROM meal_plan_entries WHERE id = :id")
    suspend fun findEntry(id: String): MealPlanEntryEntity?

    @Query("SELECT * FROM meal_plan_weeks WHERE id = :id")
    suspend fun findWeek(id: String): MealPlanWeekEntity?

    @Query("DELETE FROM meal_plan_entries WHERE id = :id")
    suspend fun deleteEntry(id: String)

    @Query("DELETE FROM meal_plan_weeks WHERE id = :id")
    suspend fun deleteWeek(id: String)

    /** Repas visibles : ceux de la famille si [familyId], sinon les siens hors famille. */
    @Query(
        "SELECT * FROM meal_plan_entries WHERE deleted_at IS NULL AND day >= :fromDay AND " +
            "((:familyId IS NOT NULL AND household_id = :familyId) OR " +
            "(:familyId IS NULL AND household_id IS NULL AND owner_id = :userId)) " +
            "ORDER BY day, position, created_at"
    )
    fun observeEntries(userId: String, familyId: String?, fromDay: String): Flow<List<MealPlanEntryEntity>>

    @Query(
        "SELECT * FROM meal_plan_weeks WHERE deleted_at IS NULL AND monday >= :fromMonday AND " +
            "((:familyId IS NOT NULL AND household_id = :familyId) OR " +
            "(:familyId IS NULL AND household_id IS NULL AND owner_id = :userId))"
    )
    fun observeWeeks(userId: String, familyId: String?, fromMonday: String): Flow<List<MealPlanWeekEntity>>
}
