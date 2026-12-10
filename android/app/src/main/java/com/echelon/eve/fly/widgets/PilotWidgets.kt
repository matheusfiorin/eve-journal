package com.echelon.eve.fly.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import com.echelon.eve.AppContainer
import com.echelon.eve.EchelonApp
import com.echelon.eve.MainActivity
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Pilot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * The pilot widgets' shared side (Evanova port, spec 3.14): what they read and when they redraw. They show the flying
 * pilot, as the cockpit widget does. Their text comes from PilotWidgetText.kt; each provider only draws it.
 *
 * - While the process lives, [watch] (from FlyFeature.start) redraws them whenever a snapshot, the flying pilot or a
 *   name changes, and again when their text changes by itself (a skill ends, a countdown starts).
 * - With the app closed, the launcher's update (every 30 minutes, android:updatePeriodMillis) starts the process:
 *   [PilotWidgetProvider] draws what is held, reads each signed-in pilot's snapshot (GET /api/session, at most every
 *   10 minutes) and draws again.
 */
object PilotWidgets {
    fun container(context: Context): AppContainer = (context.applicationContext as EchelonApp).container

    /** The flying pilot as the widgets see it: own snapshot first, then what the pilot shares with everyone. */
    fun read(c: AppContainer, pilot: Pilot?): WidgetPilot? {
        pilot ?: return null
        val state = c.pilots.state(pilot)
        val queue = state.private?.queue ?: state.public?.queue
        val walletOp = state.private?.op("wallet")
        val denied = walletOp?.permission == false
        val wallet = (walletOp?.takeIf { !denied }?.value as? JsonPrimitive)?.doubleOrNull ?: c.wing.of(pilot)?.wallet
        return WidgetPilot(pilot, queue, c.eveNames.names.value, wallet, walletDenied = denied && wallet == null)
    }

    /** Ids a widget would show by name: the skill training now. */
    private fun wanted(p: WidgetPilot?, now: Long): List<Long> {
        p ?: return emptyList()
        return listOfNotNull(p.queue?.let { com.echelon.eve.fly.skills.QueueState.of(it, now).training?.skillId })
    }

    /** Redraws every placed pilot widget. */
    fun refreshAll(context: Context) {
        SkillWidget.refresh(context)
        IskWidget.refresh(context)
    }

    fun ids(context: Context, provider: Class<out AppWidgetProvider>): IntArray {
        val manager = AppWidgetManager.getInstance(context) ?: return IntArray(0)
        return runCatching { manager.getAppWidgetIds(ComponentName(context, provider)) }.getOrNull() ?: IntArray(0)
    }

    private fun anyPlaced(context: Context) = listOf(SkillWidget::class.java, IskWidget::class.java).any { ids(context, it).isNotEmpty() }

    /** A tap that opens one sub-screen of the app ("Fly/skills"); [code] keeps each widget's intent apart. */
    fun open(context: Context, target: String, code: Int): PendingIntent =
        PendingIntent.getActivity(context, code, MainActivity.open(context, target), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Keeps every placed pilot widget current for the life of the process. */
    fun watch(context: Context, scope: CoroutineScope) {
        val c = container(context)
        scope.launch {
            combine(c.selectedPilot, c.pilots.pilots, c.wing.wing, c.eveNames.names) { p, _, _, _ -> p }.collectLatest { pilot ->
                if (!anyPlaced(context)) return@collectLatest
                refreshAll(context)
                // A new name redraws through the names flow above.
                runCatching { c.eveNames.resolve(wanted(read(c, pilot), System.currentTimeMillis())) }
                while (true) {
                    val now = System.currentTimeMillis()
                    val next = skillWidgetNextChange(read(c, pilot), now)
                    // At least every 30 minutes, so "2d 4h" stays true.
                    delay(((next ?: Long.MAX_VALUE) - now).coerceIn(0L, REDRAW_MS) + 500)
                    refreshAll(context)
                }
            }
        }
    }

    private var loadedAt = 0L

    /** Reads the snapshots when the app has none fresh (the launcher started the process), then the names to show. */
    suspend fun load(context: Context) {
        val c = container(context)
        runCatching { c.sessions.load() }
        val pilot = c.selectedPilot.value ?: withTimeoutOrNull(2_000) { c.prefs.selectedPilot.first() } ?: return
        val now = System.currentTimeMillis()
        val state = c.pilots.state(pilot)
        if (now - loadedAt > LOAD_EVERY_MS || (state.private == null && state.public == null)) {
            loadedAt = now
            coroutineScope {
                val a = async { runCatching { c.pilots.refresh() } }
                val b = async { runCatching { c.wing.refresh(pilot) } }
                a.await(); b.await()
            }
        }
        runCatching { c.eveNames.resolve(wanted(read(c, pilot), System.currentTimeMillis())) }
    }

    private const val REDRAW_MS = 30 * 60_000L
    private const val LOAD_EVERY_MS = 10 * 60_000L
}

/** A pilot widget: draws what the app holds at once, then reads fresh snapshots in the background and draws again. */
abstract class PilotWidgetProvider : AppWidgetProvider() {
    abstract fun draw(context: Context, manager: AppWidgetManager, ids: IntArray)

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        draw(context, manager, ids)
        val done = goAsync()
        PilotWidgets.container(context).scope.launch {
            try {
                withTimeoutOrNull(LOAD_TIMEOUT_MS) { PilotWidgets.load(context) }
                PilotWidgets.refreshAll(context)
            } finally { done.finish() }
        }
    }

    private companion object { const val LOAD_TIMEOUT_MS = 25_000L }
}
