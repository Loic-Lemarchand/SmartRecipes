package com.smartrecipes.shared.domain.suggestion

import com.smartrecipes.shared.domain.model.DietFlag
import com.smartrecipes.shared.domain.normalization.TagVocabulary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month

/**
 * Ce qui convient à un soir donné (2027-01-01, « Repas de fête, c'est absurde ») : un plat ou une
 * soupe (ni dessert, ni goûter, ni sauce…), pas un menu de fête un soir ordinaire, de saison, et
 * faisable dans la soirée. Mêmes règles sur le site (`web/shared/tonight.ts`). Pur et testable.
 */
object TonightRules {

    /** Temps total au plus, du lundi au jeudi, puis du vendredi au dimanche. */
    const val MAX_MINUTES_WEEKDAY = 90
    const val MAX_MINUTES_WEEKEND = 150

    private val MAIN = keys(
        "plat",
        "plat principal",
        "plat unique",
        "soupe",
        "main",
        "main course",
        "main dish",
        "soup"
    )
    private val NOT_A_MAIN = keys(
        "dessert", "sauce", "boisson", "apéritif", "pain", "petit-déjeuner", "goûter", "accompagnement", "entrée",
        "pâtisserie", "gâteau", "biscuit", "side dish", "side", "drink", "bread", "breakfast", "snack", "appetizer",
        "starter", "pastry", "cake"
    )
    private val FESTIVE = keys(
        "fête", "fêtes", "festif", "repas de fête", "noël", "réveillon", "party", "festive", "holiday", "holidays",
        "celebration", "christmas"
    )
    private val FESTIVE_TITLE = Regex(
        "\\b(noel|reveillon|nouvel an|saint[- ]sylvestre|(repas|menu|plat|assiette) de fetes?|christmas|new year)\\b"
    )

    /** Recette sans type de plat : son titre dit parfois que c'est un dessert ou un goûter. */
    private val SWEET_TITLE = Regex(
        "\\b(cookies?|brownies?|muffins?|gateaux?|macarons?|sorbets?|smoothies?|cocktails?|confitures?|mochis?)\\b"
    )

    /** Mois où une étiquette de saison n'a pas sa place. */
    private val OUT_OF_SEASON: Map<String, Set<Month>> = buildMap {
        val summer = setOf(Month.NOVEMBER, Month.DECEMBER, Month.JANUARY, Month.FEBRUARY, Month.MARCH)
        val winter = setOf(Month.JUNE, Month.JULY, Month.AUGUST)
        val autumn = setOf(Month.MARCH, Month.APRIL, Month.MAY, Month.JUNE, Month.JULY, Month.AUGUST)
        val spring = setOf(
            Month.SEPTEMBER,
            Month.OCTOBER,
            Month.NOVEMBER,
            Month.DECEMBER,
            Month.JANUARY,
            Month.FEBRUARY
        )
        keys("été", "summer").forEach { put(it, summer) }
        keys("hiver", "winter").forEach { put(it, winter) }
        keys("automne", "autumn", "fall").forEach { put(it, autumn) }
        keys("printemps", "spring").forEach { put(it, spring) }
    }

    /** Étiquettes qui garantissent un régime : une carte de la Communauté n'a pas d'ingrédients à vérifier. */
    private val DIET_TAGS = mapOf(
        DietFlag.VEGETARIAN to keys("végétarien", "végan", "vegetarian", "vegan"),
        DietFlag.VEGAN to keys("végan", "vegan"),
        DietFlag.GLUTEN_FREE to keys("sans gluten", "gluten-free", "gluten free"),
        DietFlag.LACTOSE_FREE to keys("sans lactose", "végan", "lactose-free", "lactose free", "vegan"),
        DietFlag.PORK_FREE to keys("sans porc", "végétarien", "végan", "pork-free", "pork free", "vegetarian", "vegan"),
        DietFlag.NUT_FREE to keys("sans fruits à coque", "nut-free", "nut free")
    )

    /** Étiquetée plat ou soupe : exigé pour une recette de la Communauté. */
    fun isTaggedMainDish(tags: List<String>): Boolean = tags.any { TagVocabulary.key(it) in MAIN }

    /** Un plat pour le dîner ; sans aucun type connu, le titre décide. */
    fun isMainDish(title: String, tags: List<String>): Boolean {
        val own = tags.map(TagVocabulary::key)
        return when {
            isTaggedMainDish(tags) -> true
            own.any { it in NOT_A_MAIN } -> false
            else -> !SWEET_TITLE.containsMatchIn(TagVocabulary.key(title))
        }
    }

    fun isFestive(title: String, tags: List<String>): Boolean =
        tags.any { TagVocabulary.key(it) in FESTIVE } || FESTIVE_TITLE.containsMatchIn(TagVocabulary.key(title))

    /** Soirs où un repas de fête a du sens : réveillons et jour de Noël. */
    fun isFestiveEvening(date: LocalDate): Boolean =
        date.month == Month.DECEMBER && date.dayOfMonth in setOf(24, 25, 31)

    fun inSeason(tags: List<String>, date: LocalDate): Boolean {
        val seasons = tags.mapNotNull { OUT_OF_SEASON[TagVocabulary.key(it)] }
        return seasons.isEmpty() || seasons.any { date.month !in it }
    }

    fun maxMinutes(date: LocalDate): Int = when {
        isFestiveEvening(date) -> Int.MAX_VALUE
        date.dayOfWeek in setOf(DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> MAX_MINUTES_WEEKEND
        else -> MAX_MINUTES_WEEKDAY
    }

    /** [minutes] null ou 0 : durée inconnue, acceptée. */
    fun suits(title: String, tags: List<String>, minutes: Int?, date: LocalDate): Boolean = isMainDish(title, tags) &&
        (isFestiveEvening(date) || !isFestive(title, tags)) &&
        inSeason(tags, date) &&
        (minutes ?: 0) <= maxMinutes(date)

    /** Les étiquettes garantissent tous les régimes du foyer (recette dont on ne voit pas les ingrédients). */
    fun tagsGuarantee(tags: List<String>, household: Set<DietFlag>): Boolean {
        val own = tags.map(TagVocabulary::key).toSet()
        return household.all { flag -> DIET_TAGS.getValue(flag).any { it in own } }
    }

    private fun keys(vararg tags: String): Set<String> = tags.map(TagVocabulary::key).toSet()
}
