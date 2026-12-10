package com.echelon.eve.fly.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.echelon.eve.R

/**
 * The pilot summary widget (4×2): the flying pilot's portrait and name, the skill in training with its time left, the
 * ISK, the ship and where they are, as Evanova's 4×3 character widget had them. A tap opens the pilot profile.
 */
class SummaryWidget : PilotWidgetProvider() {
    override fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    companion object {
        private const val OPEN_CODE = 72

        fun refresh(context: Context) {
            val ids = PilotWidgets.ids(context, SummaryWidget::class.java)
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = PilotWidgets.container(context)
            val now = System.currentTimeMillis()
            val pilot = c.selectedPilot.value
            val t = summaryWidgetText(PilotWidgets.read(c, pilot), now)
            val s = t.skill
            val views = RemoteViews(context.packageName, R.layout.summary_widget).apply {
                val face = PilotWidgets.portrait(c, pilot)
                if (face != null) setImageViewBitmap(R.id.summary_widget_portrait, face) else setImageViewResource(R.id.summary_widget_portrait, R.drawable.ic_emblem)
                setTextViewText(R.id.summary_widget_name, t.name)
                setTextViewText(R.id.summary_widget_synced, t.synced)
                setTextViewText(R.id.summary_widget_skill, s.skill)
                if (s.countdownTo != null) {
                    setViewVisibility(R.id.summary_widget_clock, View.VISIBLE)
                    setViewVisibility(R.id.summary_widget_left, View.GONE)
                    setChronometer(R.id.summary_widget_clock, SystemClock.elapsedRealtime() + (s.countdownTo - now), null, true)
                    setChronometerCountDown(R.id.summary_widget_clock, true)
                } else {
                    setViewVisibility(R.id.summary_widget_clock, View.GONE)
                    setChronometer(R.id.summary_widget_clock, SystemClock.elapsedRealtime(), null, false)
                    setViewVisibility(R.id.summary_widget_left, if (s.left.isNotEmpty()) View.VISIBLE else View.GONE)
                    setTextViewText(R.id.summary_widget_left, s.left)
                }
                setTextViewText(R.id.summary_widget_isk, t.isk)
                setTextViewText(R.id.summary_widget_ship, t.ship)
                setTextViewText(R.id.summary_widget_place, t.place)
                setOnClickPendingIntent(R.id.summary_widget_root, PilotWidgets.open(context, "Fly/profile", OPEN_CODE))
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }
    }
}
