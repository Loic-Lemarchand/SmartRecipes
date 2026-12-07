package com.smartrecipes.wear.cooking

import android.content.ComponentName
import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders
import androidx.wear.protolayout.DimensionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.CountDownTimeReference
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import androidx.wear.watchface.complications.data.TimeDifferenceStyle
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.google.common.util.concurrent.ListenableFuture
import com.smartrecipes.shared.kitchen.KitchenGlance
import com.smartrecipes.shared.kitchen.TimerMath
import com.smartrecipes.wear.MainActivity
import com.smartrecipes.wear.R
import dagger.hilt.android.AndroidEntryPoint
import java.time.Instant
import javax.inject.Inject

/** Textes communs à la tuile et à la complication. */
private fun Context.stepLabel(glance: KitchenGlance): String = if (glance.stepCount > 0) {
    getString(com.smartrecipes.shared.R.string.kitchen_step_of, glance.step, glance.stepCount)
} else {
    getString(com.smartrecipes.shared.R.string.kitchen_step, glance.step)
}

private const val SECONDS_PER_MINUTE = 60
private const val MILLIS = 1_000L

private fun Context.timerLine(glance: KitchenGlance, now: Long): String? {
    val endsAt = glance.timerEndsAtMillis
    val paused = glance.timerRemainingSeconds
    return when {
        glance.timerFinished -> getString(R.string.watch_tile_done)
        endsAt != null -> {
            val seconds = ((endsAt - now + MILLIS - 1) / MILLIS).toInt().coerceAtLeast(0)
            if (seconds < SECONDS_PER_MINUTE) {
                getString(R.string.watch_tile_seconds, seconds)
            } else {
                getString(R.string.watch_tile_minutes, (seconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE)
            }
        }
        paused != null -> getString(R.string.watch_tile_paused, TimerMath.formatClock(paused))
        else -> null
    }
}

/** Demande à la tuile et à la complication de se redessiner (cuisine ou minuteurs changés). */
object CookingGlanceUpdates {
    fun request(context: Context) {
        runCatching { TileService.getUpdater(context).requestUpdate(CookingTileService::class.java) }
        runCatching {
            ComplicationDataSourceUpdateRequester
                .create(context, ComponentName(context, TimerComplicationService::class.java))
                .requestUpdateAll()
        }
    }
}

/**
 * Tuile « Cuisine en cours » (2026-12-07, tâche 47) : recette, étape et minuteur le plus urgent,
 * lancés sur le téléphone ou la montre. Toucher la tuile ouvre l'application.
 */
@AndroidEntryPoint
class CookingTileService : TileService() {

    @Inject lateinit var kitchen: WatchKitchen

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val now = System.currentTimeMillis()
        val glance = KitchenGlance.of(kitchen.state.value, now)
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            // Minuteur qui tourne : le temps restant est rafraîchi chaque minute.
            .setFreshnessIntervalMillis(if (glance?.timerEndsAtMillis != null) REFRESH_MILLIS else 0L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(glance, now)))
            .build()
        return done(tile)
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> =
        done(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())

    private fun layout(glance: KitchenGlance?, now: Long): LayoutElementBuilders.LayoutElement {
        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(openOnClick())
        if (glance == null) {
            column.addContent(text(getString(R.string.watch_tile_name), SMALL, SOFT))
                .addContent(text(getString(R.string.watch_tile_idle), TITLE, INK, bold = true, maxLines = 2))
                .addContent(space())
                .addContent(text(getString(R.string.watch_tile_open), SMALL, SOFT))
        } else {
            column.addContent(text(stepLabel(glance), SMALL, SOFT))
                .addContent(text(glance.title, TITLE, INK, bold = true, maxLines = 2))
            timerLine(glance, now)?.let { column.addContent(space()).addContent(text(it, BIG, ACCENT, bold = true)) }
        }
        return LayoutElementBuilders.Box.Builder()
            .setWidth(DimensionBuilders.expand())
            .setHeight(DimensionBuilders.expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(column.build())
            .build()
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false, maxLines: Int = 1) =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setMaxLines(maxLines)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(DimensionBuilders.sp(size))
                    .setWeight(
                        if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL
                    )
                    .setColor(ColorBuilders.argb(color))
                    .build()
            )
            .build()

    private fun space() = LayoutElementBuilders.Spacer.Builder().setHeight(DimensionBuilders.dp(SPACE)).build()

    private fun openOnClick() = ModifiersBuilders.Modifiers.Builder()
        .setClickable(
            ModifiersBuilders.Clickable.Builder()
                .setId("open")
                .setOnClick(
                    ActionBuilders.LaunchAction.Builder()
                        .setAndroidActivity(
                            ActionBuilders.AndroidActivity.Builder()
                                .setPackageName(packageName)
                                .setClassName(MainActivity::class.java.name)
                                .build()
                        )
                        .build()
                )
                .build()
        )
        .build()

    private fun <T : Any> done(value: T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { completer ->
        completer.set(value)
        "done"
    }

    private companion object {
        const val RESOURCES_VERSION = "1"
        const val REFRESH_MILLIS = 60_000L
        const val SMALL = 13f
        const val TITLE = 16f
        const val BIG = 22f
        const val SPACE = 6f
        const val INK = 0xFFF6EBDC.toInt()
        const val SOFT = 0xFFC4AD9B.toInt()
        const val ACCENT = 0xFFF2B544.toInt()
    }
}

/**
 * Complication « Minuteur Mijote » (texte court) : temps restant du minuteur le plus urgent,
 * décompté par le cadran lui-même ; sinon l'étape en cours. Toucher ouvre l'application.
 */
@AndroidEntryPoint
class TimerComplicationService : SuspendingComplicationDataSourceService() {

    @Inject lateinit var kitchen: WatchKitchen

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        if (request.complicationType != ComplicationType.SHORT_TEXT) return null
        val glance = KitchenGlance.of(kitchen.state.value, System.currentTimeMillis())
            ?: return NoDataComplicationData()
        val endsAt = glance.timerEndsAtMillis
        val paused = glance.timerRemainingSeconds
        val text: ComplicationText = when {
            glance.timerFinished -> plain(getString(R.string.watch_tile_done))
            endsAt != null -> TimeDifferenceComplicationText.Builder(
                TimeDifferenceStyle.SHORT_SINGLE_UNIT,
                CountDownTimeReference(Instant.ofEpochMilli(endsAt))
            ).build()
            paused != null -> plain(TimerMath.formatClock(paused))
            glance.stepCount > 0 -> plain("${glance.step}/${glance.stepCount}")
            else -> plain(glance.step.toString())
        }
        return ShortTextComplicationData.Builder(text, plain(glance.title))
            .setTitle(plain(getString(com.smartrecipes.shared.R.string.kitchen_step, glance.step)))
            .setTapAction(WatchKitchenEffects.openApp(this))
            .build()
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? = if (type != ComplicationType.SHORT_TEXT) {
        null
    } else {
        ShortTextComplicationData.Builder(plain(PREVIEW_TEXT), plain(getString(R.string.watch_complication_name)))
            .setTitle(plain(getString(com.smartrecipes.shared.R.string.kitchen_step, 2)))
            .build()
    }

    private fun plain(value: String) = PlainComplicationText.Builder(value).build()

    private companion object {
        const val PREVIEW_TEXT = "12 min"
    }
}
