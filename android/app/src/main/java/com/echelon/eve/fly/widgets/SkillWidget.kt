package com.echelon.eve.fly.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.echelon.eve.R

/**
 * The skill training widget (3×1): the flying pilot's portrait with their colour strip, the skill in training and its
 * level, the time left (a chronometer in its last day, so it ticks without waking the app), the rest of the queue, and
 * a thin line for how far the skill has come. A tap opens the skill queue.
 */
class SkillWidget : PilotWidgetProvider() {
    override fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    companion object {
        private const val OPEN_CODE = 70
        /** The screen a tap opens (the Pilot tab; "Fly/skills" still resolves for widgets placed before it moved). */
        internal const val OPEN = "Pilot/skills"

        fun refresh(context: Context) {
            val ids = PilotWidgets.ids(context, SkillWidget::class.java)
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = PilotWidgets.container(context)
            val now = System.currentTimeMillis()
            val pilot = c.selectedPilot.value
            val t = skillWidgetText(PilotWidgets.read(c, pilot), now)
            val views = RemoteViews(context.packageName, R.layout.skill_widget).apply {
                val face = PilotWidgets.portrait(pilot)
                if (face != null) setImageViewBitmap(R.id.skill_widget_portrait, face) else setImageViewResource(R.id.skill_widget_portrait, R.drawable.ic_emblem)
                setInt(R.id.skill_widget_strip, "setBackgroundColor", widgetPilotColor(context, pilot))
                setTextViewText(R.id.skill_widget_skill, t.name)
                setTextViewText(R.id.skill_widget_level, t.level)
                setViewVisibility(R.id.skill_widget_level, if (t.level.isNotEmpty()) View.VISIBLE else View.GONE)
                // Training: the time row (time left, the rest of the queue). Otherwise one line on why nothing trains.
                setViewVisibility(R.id.skill_widget_time_row, if (t.training) View.VISIBLE else View.GONE)
                setViewVisibility(R.id.skill_widget_note, if (t.training) View.GONE else View.VISIBLE)
                setTextViewText(R.id.skill_widget_note, if (t.training) "" else t.detail)
                setTextViewText(R.id.skill_widget_detail, if (t.training) t.detail else "")
                if (t.countdownTo != null) {
                    setViewVisibility(R.id.skill_widget_clock, View.VISIBLE)
                    setViewVisibility(R.id.skill_widget_left, View.GONE)
                    setChronometer(R.id.skill_widget_clock, SystemClock.elapsedRealtime() + (t.countdownTo - now), null, true)
                    setChronometerCountDown(R.id.skill_widget_clock, true)
                } else {
                    setViewVisibility(R.id.skill_widget_clock, View.GONE)
                    setChronometer(R.id.skill_widget_clock, SystemClock.elapsedRealtime(), null, false)
                    setViewVisibility(R.id.skill_widget_left, if (t.left.isNotEmpty()) View.VISIBLE else View.GONE)
                    setTextViewText(R.id.skill_widget_left, t.left)
                }
                val progress = t.progress
                setViewVisibility(R.id.skill_widget_progress, if (progress != null) View.VISIBLE else View.GONE)
                if (progress != null) setProgressBar(R.id.skill_widget_progress, WIDGET_PROGRESS_MAX, (progress * WIDGET_PROGRESS_MAX).toInt(), false)
                setOnClickPendingIntent(android.R.id.background, PilotWidgets.open(context, OPEN, OPEN_CODE))
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }
    }
}
