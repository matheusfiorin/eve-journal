package com.echelon.eve.fly.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.echelon.eve.R
import com.echelon.eve.ui.format.contrast
import com.echelon.eve.ui.format.secColor
import com.echelon.eve.ui.format.secLabel

/**
 * The pilot summary widget (4×2): the flying pilot's portrait with their colour strip, name and when they were synced,
 * then four rows (location with EVE's security block, ship, the skill in training with its time left, wallet), as
 * Evanova's 4×3 character widget had them. A tap opens the pilot profile.
 */
class SummaryWidget : PilotWidgetProvider() {
    override fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    companion object {
        private const val OPEN_CODE = 72
        /** The screen a tap opens (the Pilot tab; "Fly/profile" still resolves for widgets placed before it moved). */
        internal const val OPEN = "Pilot/profile"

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
                val face = PilotWidgets.portrait(pilot)
                if (face != null) setImageViewBitmap(R.id.summary_widget_portrait, face) else setImageViewResource(R.id.summary_widget_portrait, R.drawable.ic_emblem)
                setInt(R.id.summary_widget_strip, "setBackgroundColor", widgetPilotColor(context, pilot))
                setTextViewText(R.id.summary_widget_name, t.name)
                setTextViewText(R.id.summary_widget_synced, t.synced)
                val sec = t.sec
                setViewVisibility(R.id.summary_widget_sec, if (sec != null) View.VISIBLE else View.GONE)
                if (sec != null) {
                    setTextViewText(R.id.summary_widget_sec, secLabel(sec))
                    setInt(R.id.summary_widget_sec, "setBackgroundColor", secColor(sec).toArgb())
                    setTextColor(R.id.summary_widget_sec, secInk(context, sec))
                }
                setTextViewText(R.id.summary_widget_place, t.place)
                setTextViewText(R.id.summary_widget_ship, t.ship)
                setTextViewText(R.id.summary_widget_skill, s.skill)
                if (s.countdownTo != null) {
                    setViewVisibility(R.id.summary_widget_clock, View.VISIBLE)
                    setViewVisibility(R.id.summary_widget_left, View.GONE)
                    setChronometer(R.id.summary_widget_clock, SystemClock.elapsedRealtime() + (s.countdownTo - now), TIME_FORMAT, true)
                    setChronometerCountDown(R.id.summary_widget_clock, true)
                } else {
                    setViewVisibility(R.id.summary_widget_clock, View.GONE)
                    setChronometer(R.id.summary_widget_clock, SystemClock.elapsedRealtime(), null, false)
                    setViewVisibility(R.id.summary_widget_left, if (s.left.isNotEmpty()) View.VISIBLE else View.GONE)
                    setTextViewText(R.id.summary_widget_left, if (s.left.isNotEmpty()) TIME_FORMAT.format(s.left) else "")
                }
                setTextViewText(R.id.summary_widget_isk, t.isk)
                setOnClickPendingIntent(android.R.id.background, PilotWidgets.open(context, OPEN, OPEN_CODE))
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }

        /**
         * The figure's colour on the security block: the dark ink or white, whichever reads better on [sec]'s fill
         * (white on the dark 0.0–0.3 reds and purple, where the dark ink fell under 3:1).
         */
        private fun secInk(context: Context, sec: Double): Int {
            val fill = secColor(sec)
            val dark = Color(context.getColor(R.color.widget_sec_ink))
            return if (contrast(dark, fill) >= contrast(Color.White, fill)) dark.toArgb() else Color.White.toArgb()
        }

        /** The time left after the skill on the Training row: "Mining Foreman IV · 4h 43m". */
        private const val TIME_FORMAT = " · %s"
    }
}
