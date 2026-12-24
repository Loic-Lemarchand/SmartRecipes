package com.smartrecipes.shared.kitchen

import com.smartrecipes.shared.domain.model.Origin
import com.smartrecipes.shared.domain.model.Recipe
import com.smartrecipes.shared.domain.model.Step
import com.smartrecipes.shared.domain.model.Visibility
import com.smartrecipes.shared.domain.repository.UserStateRepository
import com.smartrecipes.shared.domain.usecase.cooking.MarkCooked
import com.smartrecipes.shared.domain.usecase.cooking.UpdateCookingProgress
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Cuisine partagée téléphone ↔ montre : le dernier geste gagne, sans boucle d'écho. */
@OptIn(ExperimentalCoroutinesApi::class)
class KitchenEngineSyncTest {

    private var now = 1_000_000_000L
    private val effects = mockk<KitchenEffects>(relaxed = true)
    private val repo = mockk<UserStateRepository>(relaxed = true)
    private val scope = TestScope(UnconfinedTestDispatcher())

    private fun engine() = KitchenEngine(UpdateCookingProgress(repo), MarkCooked(repo), effects, { now }, scope)

    private val recipe = Recipe(
        id = UUID.fromString("00000000-0000-0000-0000-000000000001"),
        ownerId = UUID.randomUUID(),
        visibility = Visibility.PRIVATE,
        origin = Origin.CREATED,
        forkedFromId = null,
        sourceUrl = null,
        sourceName = null,
        title = "Crêpes",
        description = null,
        servings = 4,
        prepTimeMin = null,
        cookTimeMin = null,
        totalTimeMin = null,
        difficulty = null,
        cuisine = null,
        imagePath = null,
        thumbPath = null,
        tags = emptyList(),
        dietFlags = emptySet(),
        language = null,
        ingredients = emptyList(),
        steps = (0..2).map { Step(UUID.randomUUID(), it, "Étape $it", null) },
        cookedCount = 0,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH
    )

    @Test
    fun `l etat de l autre appareil est adopte s il est plus recent`() {
        val phone = engine()
        val watch = engine()
        phone.start(recipe)
        now += 1_000
        phone.goTo(2)

        assertTrue(watch.applyRemote(phone.state.value.snapshot()))
        assertEquals(2, watch.state.value.session?.stepIndex)
        assertEquals(phone.state.value.revision, watch.state.value.revision)
    }

    @Test
    fun `un etat deja connu ou plus ancien est ignore, sans echo`() {
        val phone = engine()
        val watch = engine()
        phone.start(recipe)
        val snapshot = phone.state.value.snapshot()
        assertTrue(watch.applyRemote(snapshot))
        assertFalse(watch.applyRemote(snapshot), "même révision : rien à faire")
        assertFalse(phone.applyRemote(watch.state.value.snapshot()), "l'écho revient au téléphone sans effet")

        now += 1_000
        watch.goTo(1)
        val old = snapshot.copy(session = snapshot.session?.copy(stepIndex = 0))
        assertFalse(watch.applyRemote(old))
        assertEquals(1, watch.state.value.session?.stepIndex)
    }

    @Test
    fun `minuteurs partages, arret d un cote annule l alarme de l autre`() {
        val phone = engine()
        val watch = engine()
        phone.start(recipe)
        now += 1_000
        phone.startTimer(recipe.id.toString(), recipe.title, 0, 60)
        watch.applyRemote(phone.state.value.snapshot())
        val timerId = watch.state.value.timers.single().id

        now += 1_000
        watch.stopTimer(timerId)
        assertTrue(phone.applyRemote(watch.state.value.snapshot()))
        assertTrue(phone.state.value.timers.isEmpty())
        verify { effects.cancelAlarm(timerId) }
        phone.finish(cooked = false)
        watch.finish(cooked = false)
    }

    @Test
    fun `cuisine terminee sur un appareil, terminee sur l autre`() {
        val phone = engine()
        val watch = engine()
        watch.start(recipe)
        phone.applyRemote(watch.state.value.snapshot())
        now += 1_000
        watch.finish(cooked = true)

        assertTrue(phone.applyRemote(watch.state.value.snapshot()))
        assertNull(phone.state.value.session)
    }

    @Test
    fun `apres un redemarrage, la cuisine terminee ici n'est pas ranimee par l'etat de la montre`() {
        // La montre a publié la cuisine en cours ; le téléphone l'a terminée ensuite.
        val watch = engine()
        watch.start(recipe)
        val fromWatch = watch.state.value.snapshot()
        val phone = engine()
        phone.applyRemote(fromWatch)
        now += 60_000
        phone.finish(cooked = true)
        val fromPhone = phone.state.value.snapshot()

        // Redémarrage du téléphone : état vide (révision 0), les deux éléments publiés sont relus.
        val restarted = engine()
        val newest = KitchenDataLayerBridge.newest(listOf(fromWatch, fromPhone))
        assertEquals(fromPhone, newest)
        assertTrue(restarted.applyRemote(newest!!))
        assertFalse(restarted.applyRemote(fromWatch), "l'ancienne cuisine de la montre ne revient pas")
        assertNull(restarted.state.value.session)
    }

    @Test
    fun `deconnexion - cuisine et minuteurs vides, publies meme sans cuisine en cours`() {
        val phone = engine()
        phone.start(recipe)
        phone.startTimer(recipe.id.toString(), recipe.title, 0, 60)
        val timerId = phone.state.value.timers.single().id
        val before = phone.state.value.revision
        now += 1_000
        phone.clear()

        val cleared = phone.state.value
        assertNull(cleared.session)
        assertTrue(cleared.timers.isEmpty())
        assertTrue(cleared.revision > before)
        verify { effects.cancelAlarm(timerId) }

        // Rien en cours : un nouvel état vide est quand même publié (révision plus récente).
        now += 1_000
        phone.clear()
        assertTrue(phone.state.value.revision > cleared.revision)
    }

    @Test
    fun `etat de plus de 12 h ignore`() {
        val phone = engine()
        phone.start(recipe)
        val snapshot = phone.state.value.snapshot()
        now += 13 * 60 * 60 * 1000L
        assertFalse(engine().applyRemote(snapshot))
    }

    @Test
    fun `aller-retour du format echange`() {
        val phone = engine()
        phone.start(recipe)
        phone.startTimer(recipe.id.toString(), recipe.title, 1, 90)
        val snapshot = phone.state.value.snapshot()
        assertEquals(snapshot, KitchenSnapshotCodec.decode(KitchenSnapshotCodec.encode(snapshot)))
        assertNull(KitchenSnapshotCodec.decode("pas du json".toByteArray()))
        assertNull(KitchenSnapshotCodec.decode(null))
        phone.stopTimer(snapshot.timers.single().id)
    }

    @Test
    fun `un minuteur libre s ajoute a celui de l etape et passe a la montre avec son libelle`() {
        val phone = engine()
        val watch = engine()
        phone.start(recipe)
        phone.startTimer(recipe.id.toString(), recipe.title, 0, 60)
        now += 10
        phone.startTimer(recipe.id.toString(), recipe.title, 0, 600, label = "Four 180 °C")

        val timers = phone.state.value.timers
        assertEquals(2, timers.size)
        assertEquals(60, phone.state.value.timerFor(recipe.id.toString(), 0)?.totalSeconds)
        assertEquals("Four 180 °C", timers.single { it.label != null }.label)

        val decoded = KitchenSnapshotCodec.decode(KitchenSnapshotCodec.encode(phone.state.value.snapshot()))
        assertTrue(watch.applyRemote(decoded!!))
        assertEquals("Four 180 °C", watch.state.value.timers.single { it.label != null }.label)
    }

    @Test
    fun `la recette demarre pour le nombre de personnes choisi`() {
        val phone = engine()
        phone.start(recipe, stepIndex = 0, servings = 6)
        assertEquals(6, phone.state.value.session?.servings)
    }

    @Test
    fun `changer le nombre de personnes garde l etape`() {
        val phone = engine()
        phone.start(recipe, stepIndex = 1)
        phone.setServings(6)
        assertEquals(6, phone.state.value.session?.servings)
        assertEquals(1, phone.state.value.session?.stepIndex)
        phone.setServings(0)
        assertEquals(6, phone.state.value.session?.servings)
    }

    // --- Moteur sans décompte affiché (montre, 2026-12-21) ---

    private fun watchEngine() =
        KitchenEngine(UpdateCookingProgress(repo), MarkCooked(repo), effects, { now }, scope, displayTicks = false)

    @Test
    fun `sans decompte affiche, l etat ne bouge qu a l echeance et sonne une seule fois`() {
        val watch = watchEngine()
        watch.startTimer("r", "Crêpes", 0, seconds = 60)
        val before = watch.state.value
        now += 30_000
        scope.testScheduler.advanceTimeBy(30_000)
        scope.testScheduler.runCurrent()
        assertEquals(before, watch.state.value)
        verify(exactly = 0) { effects.ring(any()) }

        now += 30_000
        scope.testScheduler.advanceTimeBy(30_001)
        scope.testScheduler.runCurrent()
        // L'alarme système arrive en plus de l'attente du moteur : pas de seconde sonnerie.
        watch.checkTimers()
        verify(exactly = 1) { effects.ring(any()) }
        assertNull(watch.nextDeadlineMillis())
    }

    @Test
    fun `une minute de plus fait taire l alarme et sonne a la nouvelle fin`() {
        val watch = watchEngine()
        watch.startTimer("r", "Crêpes", 0, seconds = 10)
        val id = KitchenTimer.idFor("r", 0)
        now += 10_000
        watch.checkTimers()
        watch.addMinute(id)
        verify { effects.cancelAlarm(id) }

        now += 60_000
        watch.checkTimers()
        verify(exactly = 2) { effects.ring(any()) }
    }

    @Test
    fun `un minuteur prolonge sur l autre appareil fait taire l alarme ici`() {
        val phone = engine()
        val watch = watchEngine()
        phone.startTimer("r", "Crêpes", 0, seconds = 10)
        watch.applyRemote(phone.state.value.snapshot())
        now += 10_000
        watch.checkTimers()
        now += 1_000
        phone.addMinute(KitchenTimer.idFor("r", 0))
        assertTrue(watch.applyRemote(phone.state.value.snapshot()))

        assertFalse(watch.state.value.timers.single().finished(now))
        val deadline = watch.nextDeadlineMillis()
        assertEquals(now + 60_000, deadline)
    }
}
