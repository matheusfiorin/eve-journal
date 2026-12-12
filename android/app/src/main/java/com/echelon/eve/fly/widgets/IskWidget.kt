package com.echelon.eve.fly.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.widget.RemoteViews
import com.echelon.eve.R

/**
 * The ISK widget (2×1, down to 1×1): whose wallet (the pilot's colour bar and name), the balance large with a small ISK,
 * and when it was last synced. A tap opens the wallet.
 */
class IskWidget : PilotWidgetProvider() {
    override fun draw(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    companion object {
        private const val OPEN_CODE = 71
        /** The screen a tap opens (the Pilot tab; "Fly/wallet" still resolves for widgets placed before it moved). */
        internal const val OPEN = "Pilot/wallet"

        fun refresh(context: Context) {
            val ids = PilotWidgets.ids(context, IskWidget::class.java)
            val manager = AppWidgetManager.getInstance(context) ?: return
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val c = PilotWidgets.container(context)
            val pilot = c.selectedPilot.value
            val t = iskWidgetText(PilotWidgets.read(c, pilot), System.currentTimeMillis())
            val views = RemoteViews(context.packageName, R.layout.isk_widget).apply {
                setInt(R.id.isk_widget_strip, "setBackgroundColor", widgetPilotColor(context, pilot))
                setTextViewText(R.id.isk_widget_who, t.who)
                setTextViewText(R.id.isk_widget_amount, amount(context, t))
                setTextViewText(R.id.isk_widget_detail, t.detail)
                setOnClickPendingIntent(android.R.id.background, PilotWidgets.open(context, OPEN, OPEN_CODE))
            }
            runCatching { manager.updateAppWidget(ids, views) }
        }

        /** "205.4M ISK": the figure in the view's own size, the unit smaller and dim. */
        private fun amount(context: Context, t: IskWidgetText): CharSequence {
            if (t.unit.isEmpty()) return t.amount
            val out = SpannableStringBuilder(t.amount).append(" ")
            val start = out.length
            out.append(t.unit)
            val end = out.length
            out.setSpan(RelativeSizeSpan(0.45f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.setSpan(ForegroundColorSpan(context.getColor(R.color.widget_ink_dim)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return out
        }
    }
}
