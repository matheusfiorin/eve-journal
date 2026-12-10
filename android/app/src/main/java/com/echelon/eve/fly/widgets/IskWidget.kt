package com.echelon.eve.fly.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.widget.RemoteViews
import com.echelon.eve.R

/** The ISK widget (2×1, down to 1×1): the flying pilot's wallet balance. A tap opens the wallet. */
class IskWidget : PilotWidgetProvider() {
    override fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    companion object {
        private const val OPEN_CODE = 71

        fun refresh(context: Context) {
            val ids = PilotWidgets.ids(context, IskWidget::class.java)
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = PilotWidgets.container(context)
            val t = iskWidgetText(PilotWidgets.read(c, c.selectedPilot.value))
            val views = RemoteViews(context.packageName, R.layout.isk_widget).apply {
                setTextViewText(R.id.isk_widget_amount, t.amount)
                setTextViewText(R.id.isk_widget_detail, t.detail)
                setOnClickPendingIntent(R.id.isk_widget_root, PilotWidgets.open(context, "Fly/wallet", OPEN_CODE))
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }
    }
}
