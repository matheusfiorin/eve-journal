package com.echelon.eve.fly.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.echelon.eve.R

/**
 * The skill training widget (3×1): the skill the flying pilot is training, the time left (a chronometer in its last
 * day, so it ticks without waking the app) and how long the whole queue runs. A tap opens the skill queue.
 */
class SkillWidget : PilotWidgetProvider() {
    override fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    companion object {
        private const val OPEN_CODE = 70

        fun refresh(context: Context) {
            val ids = PilotWidgets.ids(context, SkillWidget::class.java)
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = PilotWidgets.container(context)
            val now = System.currentTimeMillis()
            val t = skillWidgetText(PilotWidgets.read(c, c.selectedPilot.value), now)
            val views = RemoteViews(context.packageName, R.layout.skill_widget).apply {
                setTextViewText(R.id.skill_widget_skill, t.skill)
                setTextViewText(R.id.skill_widget_detail, t.detail)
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
                setOnClickPendingIntent(R.id.skill_widget_root, PilotWidgets.open(context, "Fly/skills", OPEN_CODE))
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }
    }
}
