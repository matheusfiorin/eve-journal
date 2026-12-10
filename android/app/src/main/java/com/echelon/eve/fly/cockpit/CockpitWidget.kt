package com.echelon.eve.fly.cockpit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.echelon.eve.R
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.wing.WingTimer
import com.echelon.eve.fly.fly
import com.echelon.eve.fly.live.Whereabouts
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.fly.timers.TimerKind
import com.echelon.eve.fly.widgets.WIDGET_PROGRESS_MAX
import com.echelon.eve.fly.widgets.progressOf
import com.echelon.eve.fly.widgets.widgetPilotColor
import com.echelon.eve.ui.format.clock
import com.echelon.eve.ui.format.secLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The line under the widget's header: where the flying pilot was last read ("Perimeter 1.0 · in space · Gas runner"),
 * just their name when that is not known (the header names them, so the widget then hides the line), or what to do
 * first. CockpitLogicTest pins it, with [widgetRows].
 */
fun widgetWhere(pilot: Pilot?, me: Whereabouts?): String = when {
    pilot == null -> "Open Echelon and choose who is flying"
    me == null -> pilot.displayName
    else -> listOfNotNull(me.systemName?.let { n -> me.sec?.let { "$n ${secLabel(it)}" } ?: n }, if (me.dockedAt != null) "docked" else "in space", me.shipName?.takeIf { it.isNotBlank() } ?: me.shipTypeName).joinToString(" · ")
}

/**
 * One row of the widget's timer list: [name] and [state] on the left; on the right a ticking countdown to [endsAt] while
 * it runs, else [time] held still (paused: what is left; the idle mining cycle: its length). [progress] (0..1) draws the
 * thin line under a running timer; [quick] puts the start button on the row (the mining cycle's, the widget's one action).
 */
data class WidgetTimerRow(
    val name: String,
    val state: String,
    val endsAt: Long?,
    val time: String,
    val paused: Boolean,
    val progress: Float?,
    val quick: Boolean,
)

/** Rows the widget has room for (cockpit_widget.xml holds this many). */
const val WIDGET_ROWS = 3

/**
 * The widget's timer rows: the flying pilot's mining cycle first (running, paused or ready, always with its start button),
 * then the other timers still going, soonest first, the wingmate's named as theirs. "No timer running" is a row too.
 */
fun widgetRows(timers: Collection<WingTimer>, pilot: Pilot?, now: Long, max: Int = WIDGET_ROWS): List<WidgetTimerRow> {
    val board = TimerBoard.of(timers, now)
    val quick = pilot?.let { QuickTimer.of(timers, it, TimerKind.Mining) }
    val cycle = quick?.reuse?.takeIf { !it.done(now) }
    fun row(t: WingTimer, isQuick: Boolean): WidgetTimerRow {
        val running = t.pausedAt == null
        val owner = Pilot.of(t.owner)?.takeIf { it != pilot }?.displayName
        return WidgetTimerRow(
            t.label.ifBlank { if (isQuick) TimerKind.Mining.title else "Timer" },
            listOfNotNull(owner, if (running) "Running" else "Paused").joinToString(" · "),
            if (running) t.endsAt else null, clock(t.remaining(now)), !running,
            if (running) progressOf(t.startedAt, t.endsAt, now) else null, isQuick,
        )
    }
    val first = when {
        quick == null -> null
        cycle != null -> row(cycle, true)
        else -> WidgetTimerRow(TimerKind.Mining.title, if (board.active.isEmpty()) "No timer running" else "Ready", null, clock(quick.durationMs), false, null, true)
    }
    val rows = listOfNotNull(first) + board.active.filter { it.id != cycle?.id }.map { row(it, false) }
    return rows.ifEmpty { listOf(WidgetTimerRow("No timer running", "", null, "", false, null, false)) }.take(max)
}

/**
 * How often the widget redraws while a timer runs, so its progress line moves: a sixtieth of the shortest running
 * timer, between 3 seconds and a minute; null when nothing runs.
 */
fun widgetRedrawStep(timers: Collection<WingTimer>, now: Long): Long? =
    TimerBoard.of(timers, now).active.filter { it.pausedAt == null }.minOfOrNull { it.durationMs }?.let { (it / 60).coerceIn(3_000L, 60_000L) }

/** The view ids of one timer row in cockpit_widget.xml. */
private class RowIds(val root: Int, val text: Int, val name: Int, val state: Int, val clock: Int, val time: Int, val go: Int, val progress: Int)

/**
 * The home-screen widget: the flying pilot's timers (a system chronometer each, so they tick without waking the app),
 * where the pilot was last read, the mining cycle's start button and a link that opens the cockpit. [watch] (from
 * FlyFeature.start) pushes an update whenever the timers or the last place change, at each end, and every few seconds
 * while a timer runs so its progress line moves.
 */
class CockpitWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_CYCLE) {
            val done = goAsync()
            val c = CockpitControl.container(context)
            c.scope.launch {
                try { CockpitControl.cycleFromOutside(context, TimerKind.Mining); refresh(context) } finally { done.finish() }
            }
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_CYCLE = "com.echelon.eve.cockpit.CYCLE"

        private val ROWS = listOf(
            RowIds(R.id.cockpit_widget_row1, R.id.cockpit_widget_row1_text, R.id.cockpit_widget_row1_name, R.id.cockpit_widget_row1_state,
                R.id.cockpit_widget_row1_clock, R.id.cockpit_widget_row1_time, R.id.cockpit_widget_row1_go, R.id.cockpit_widget_row1_progress),
            RowIds(R.id.cockpit_widget_row2, R.id.cockpit_widget_row2_text, R.id.cockpit_widget_row2_name, R.id.cockpit_widget_row2_state,
                R.id.cockpit_widget_row2_clock, R.id.cockpit_widget_row2_time, R.id.cockpit_widget_row2_go, R.id.cockpit_widget_row2_progress),
            RowIds(R.id.cockpit_widget_row3, R.id.cockpit_widget_row3_text, R.id.cockpit_widget_row3_name, R.id.cockpit_widget_row3_state,
                R.id.cockpit_widget_row3_clock, R.id.cockpit_widget_row3_time, R.id.cockpit_widget_row3_go, R.id.cockpit_widget_row3_progress),
        )

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, CockpitWidget::class.java)) }.getOrNull() ?: return
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        /** Whether a cockpit widget is on the home screen (no need to redraw for the progress line otherwise). */
        private fun placed(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context) ?: return false
            return runCatching { manager.getAppWidgetIds(ComponentName(context, CockpitWidget::class.java)) }.getOrNull()?.isNotEmpty() == true
        }

        /** Keeps every placed widget current for the life of the process. */
        fun watch(context: Context, scope: CoroutineScope) {
            val c = CockpitControl.container(context)
            scope.launch {
                combine(c.fly.timers.timers, c.fly.cockpit.state, c.selectedPilot) { t, _, _ -> t }.collectLatest { all ->
                    while (true) {
                        refresh(context)
                        val now = System.currentTimeMillis()
                        // Again just after the next end, so the countdown turns into the following timer; sooner while a
                        // timer runs, so its progress line moves.
                        val next = TimerBoard.of(all.values, now).next ?: break
                        val toEnd = (next.endsAt - now).coerceAtLeast(0) + 500
                        val step = if (placed(context)) widgetRedrawStep(all.values, now) else null
                        delay(minOf(toEnd, step ?: toEnd))
                    }
                }
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = CockpitControl.container(context)
            val pilot = c.selectedPilot.value
            val live = c.fly.cockpit.state.value
            val now = System.currentTimeMillis()
            val timers = c.fly.timers.timers.value.values
            val where = widgetWhere(pilot, live.ui.me.takeIf { live.pilot == pilot })
            val rows = widgetRows(timers, pilot, now)
            val open = CockpitActivity.pending(context)
            val cycle = PendingIntent.getBroadcast(context, 0,
                Intent(context, CockpitWidget::class.java).setAction(ACTION_CYCLE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val views = RemoteViews(context.packageName, R.layout.cockpit_widget).apply {
                setInt(R.id.cockpit_widget_strip, "setBackgroundColor", widgetPilotColor(context, pilot))
                setTextViewText(R.id.cockpit_widget_pilot, pilot?.displayName ?: "")
                setOnClickPendingIntent(R.id.cockpit_widget_open, open)
                // The header already names the pilot: the line under it says where they are, or what to do first.
                setTextViewText(R.id.cockpit_widget_where, where)
                setViewVisibility(R.id.cockpit_widget_where, if (where.isEmpty() || where == pilot?.displayName) View.GONE else View.VISIBLE)
                ROWS.forEachIndexed { i, v ->
                    val row = rows.getOrNull(i)
                    setViewVisibility(v.root, if (row != null) View.VISIBLE else View.GONE)
                    if (row == null) {
                        setChronometer(v.clock, SystemClock.elapsedRealtime(), null, false)
                        return@forEachIndexed
                    }
                    setTextViewText(v.name, row.name)
                    setTextViewText(v.state, row.state)
                    setViewVisibility(v.state, if (row.state.isNotEmpty()) View.VISIBLE else View.GONE)
                    if (row.endsAt != null) {
                        setViewVisibility(v.clock, View.VISIBLE)
                        setViewVisibility(v.time, View.GONE)
                        setChronometer(v.clock, SystemClock.elapsedRealtime() + (row.endsAt - now), null, true)
                        setChronometerCountDown(v.clock, true)
                    } else {
                        setViewVisibility(v.clock, View.GONE)
                        setChronometer(v.clock, SystemClock.elapsedRealtime(), null, false)
                        setViewVisibility(v.time, if (row.time.isNotEmpty()) View.VISIBLE else View.GONE)
                        setTextViewText(v.time, row.time)
                        setTextColor(v.time, context.getColor(if (row.paused) R.color.widget_caution else R.color.widget_ink2))
                    }
                    val progress = row.progress
                    setViewVisibility(v.progress, if (progress != null) View.VISIBLE else View.GONE)
                    if (progress != null) setProgressBar(v.progress, WIDGET_PROGRESS_MAX, (progress * WIDGET_PROGRESS_MAX).toInt(), false)
                    setViewVisibility(v.go, if (row.quick) View.VISIBLE else View.GONE)
                    if (row.quick) setOnClickPendingIntent(v.go, cycle)
                    // The row's name and state open the cockpit, as the old timer label did.
                    setOnClickPendingIntent(v.text, open)
                }
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }
    }
}
