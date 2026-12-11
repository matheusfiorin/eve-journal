package com.echelon.eve.fly.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.echelon.eve.R
import com.echelon.eve.fly.cockpit.CockpitControl
import com.echelon.eve.fly.cockpit.widgetRedrawStep
import com.echelon.eve.fly.fly
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.fly.timers.TimerKind
import com.echelon.eve.fly.timers.ownedBy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Where [drawTimerFace] writes: RemoteViews on the home screen ([RemoteSink]), real views in the screenshot test, so the
 * golden is drawn by the same code as the widget.
 */
interface TimerWidgetSink {
    fun text(id: Int, text: CharSequence)
    fun visible(id: Int, shown: Boolean)
    fun textColor(id: Int, color: Int)
    fun background(id: Int, color: Int)
    /** A chronometer counting down to [endsAt] (epoch ms); null stops it. */
    fun countdown(id: Int, endsAt: Long?, now: Long)
    fun progress(id: Int, max: Int, value: Int)
    fun image(id: Int, res: Int, description: CharSequence)
}

/** Draws [face] into timer_widget.xml: the shared part of the widget and its screenshot test. */
fun drawTimerFace(context: Context, face: TimerWidgetFace, pilotColor: Int, now: Long, sink: TimerWidgetSink) = with(sink) {
    background(R.id.timer_widget_strip, pilotColor)
    text(R.id.timer_widget_title, face.title)
    text(R.id.timer_widget_more, face.more)
    visible(R.id.timer_widget_more, face.more.isNotEmpty())
    text(R.id.timer_widget_state, face.state)
    visible(R.id.timer_widget_state, face.state.isNotEmpty())
    if (face.endsAt != null) {
        visible(R.id.timer_widget_clock, true)
        visible(R.id.timer_widget_time, false)
        countdown(R.id.timer_widget_clock, face.endsAt, now)
    } else {
        visible(R.id.timer_widget_clock, false)
        countdown(R.id.timer_widget_clock, null, now)
        visible(R.id.timer_widget_time, face.time.isNotEmpty())
        text(R.id.timer_widget_time, face.time)
        // Paused reads in the one caution amber; the idle cycle's length in the quieter ink.
        textColor(R.id.timer_widget_time, context.getColor(if (face.paused) R.color.widget_caution else R.color.widget_ink2))
    }
    val along = face.progress
    visible(R.id.timer_widget_progress, along != null)
    if (along != null) progress(R.id.timer_widget_progress, WIDGET_PROGRESS_MAX, (along * WIDGET_PROGRESS_MAX).toInt())
    visible(R.id.timer_widget_action, face.action != TimerWidgetAction.None)
    when (face.action) {
        TimerWidgetAction.Pause -> image(R.id.timer_widget_action, R.drawable.ic_widget_pause, context.getString(R.string.timer_widget_pause))
        TimerWidgetAction.Resume -> image(R.id.timer_widget_action, R.drawable.ic_widget_start, context.getString(R.string.timer_widget_resume))
        TimerWidgetAction.StartCycle -> image(R.id.timer_widget_action, R.drawable.ic_widget_start, context.getString(R.string.cockpit_widget_start))
        TimerWidgetAction.None -> Unit
    }
}

/** [TimerWidgetSink] on RemoteViews. */
private class RemoteSink(private val views: RemoteViews) : TimerWidgetSink {
    override fun text(id: Int, text: CharSequence) = views.setTextViewText(id, text)
    override fun visible(id: Int, shown: Boolean) = views.setViewVisibility(id, if (shown) View.VISIBLE else View.GONE)
    override fun textColor(id: Int, color: Int) = views.setTextColor(id, color)
    override fun background(id: Int, color: Int) = views.setInt(id, "setBackgroundColor", color)
    override fun countdown(id: Int, endsAt: Long?, now: Long) {
        if (endsAt == null) { views.setChronometer(id, SystemClock.elapsedRealtime(), null, false); return }
        views.setChronometer(id, SystemClock.elapsedRealtime() + (endsAt - now), null, true)
        views.setChronometerCountDown(id, true)
    }
    override fun progress(id: Int, max: Int, value: Int) = views.setProgressBar(id, max, value, false)
    override fun image(id: Int, res: Int, description: CharSequence) {
        views.setImageViewResource(id, res)
        views.setContentDescription(id, description)
    }
}

/**
 * The 2×2 timer widget: the next timer to end, big (a system chronometer, so it ticks without waking the app), whose it
 * is, a thin line for how far it has come, how many others there are, and one button: pause or resume your own timer,
 * else start the next mining cycle. A tap elsewhere opens Timers. [watch] (from FlyFeature.start)
 * redraws it on every timer change, at each end, and every few seconds while a timer runs so the line moves.
 */
class TimerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == ACTION_CYCLE || action == ACTION_PAUSE || action == ACTION_RESUME) {
            val done = goAsync()
            val c = CockpitControl.container(context)
            c.scope.launch {
                try {
                    if (action == ACTION_CYCLE) CockpitControl.cycleFromOutside(context, TimerKind.Mining)
                    else {
                        // The widget outlives the process: a tap may cold-start it, before the flying pilot is read back,
                        // so wait for them (the cycle does the same) and change only their own timer.
                        val id = intent.getStringExtra(EXTRA_TIMER)
                        val pilot = CockpitControl.flying(c)
                        val t = id?.let { c.fly.timers.timers.value[it] }
                        if (t != null && t.ownedBy(pilot)) {
                            if (action == ACTION_PAUSE) c.fly.timers.pause(t.id) else c.fly.timers.resume(t.id)
                        }
                    }
                    refresh(context)
                } finally { done.finish() }
            }
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_CYCLE = "com.echelon.eve.timerwidget.CYCLE"
        const val ACTION_PAUSE = "com.echelon.eve.timerwidget.PAUSE"
        const val ACTION_RESUME = "com.echelon.eve.timerwidget.RESUME"
        private const val EXTRA_TIMER = "timer"
        /** The screen a tap opens. */
        internal const val OPEN = "Fly/timers"
        private const val OPEN_CODE = 73
        private const val CYCLE_CODE = 74
        private const val PAUSE_CODE = 75
        private const val RESUME_CODE = 76

        fun refresh(context: Context) {
            val ids = PilotWidgets.ids(context, TimerWidget::class.java)
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        /** Keeps every placed timer widget current for the life of the process. */
        fun watch(context: Context, scope: CoroutineScope) {
            val c = CockpitControl.container(context)
            scope.launch {
                combine(c.fly.timers.timers, c.selectedPilot) { t, _ -> t }.collectLatest { all ->
                    while (true) {
                        refresh(context)
                        val now = System.currentTimeMillis()
                        // Again just after the next end, so the face turns to the following timer; sooner while a timer
                        // runs and a widget is placed, so its progress line moves.
                        val next = TimerBoard.of(all.values, now).next ?: break
                        val toEnd = (next.endsAt - now).coerceAtLeast(0) + 500
                        val step = if (PilotWidgets.ids(context, TimerWidget::class.java).isNotEmpty()) widgetRedrawStep(all.values, now) else null
                        delay(minOf(toEnd, step ?: toEnd))
                    }
                }
            }
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = CockpitControl.container(context)
            val pilot = c.selectedPilot.value
            val now = System.currentTimeMillis()
            val face = timerWidgetFace(c.fly.timers.timers.value.values, pilot, now)
            val views = RemoteViews(context.packageName, R.layout.timer_widget)
            drawTimerFace(context, face, widgetPilotColor(context, pilot), now, RemoteSink(views))
            views.setOnClickPendingIntent(android.R.id.background, PilotWidgets.open(context, OPEN, OPEN_CODE))
            val id = face.timerId
            fun broadcast(action: String, code: Int, timer: String? = null) = PendingIntent.getBroadcast(context, code,
                Intent(context, TimerWidget::class.java).setAction(action).apply { if (timer != null) putExtra(EXTRA_TIMER, timer) },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            when (face.action) {
                TimerWidgetAction.StartCycle -> views.setOnClickPendingIntent(R.id.timer_widget_action, broadcast(ACTION_CYCLE, CYCLE_CODE))
                // The store's change restarts the timer service and redraws every widget, as a pause in the app does.
                TimerWidgetAction.Pause -> if (id != null) views.setOnClickPendingIntent(R.id.timer_widget_action, broadcast(ACTION_PAUSE, PAUSE_CODE, id))
                TimerWidgetAction.Resume -> if (id != null) views.setOnClickPendingIntent(R.id.timer_widget_action, broadcast(ACTION_RESUME, RESUME_CODE, id))
                TimerWidgetAction.None -> Unit
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }
    }
}
