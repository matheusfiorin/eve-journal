package com.echelon.eve.fly.widgets

import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.ide.common.rendering.api.SessionParams.RenderingMode
import com.echelon.eve.R
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.wing.WingTimer
import com.echelon.eve.fly.timers.MIN
import com.echelon.eve.fly.timers.SEC
import com.echelon.eve.ui.format.clock
import org.junit.Rule
import org.junit.Test

/**
 * The 2×2 timer widget at a home screen's cell size, in its four faces: your Sleeper timer running (with another timer
 * going), the wingmate's gas site, a paused timer, and nothing running; then at its 110dp minimum with an hour-long
 * timer, where the time shrinks to fit. Drawn by [drawTimerFace], the widget's own code,
 * into the inflated layout (a chronometer is set to its frozen text so the golden is stable).
 */
class TimerWidgetSnapshotTest {
    @get:Rule val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_8,
        theme = "android:Theme.Material.NoActionBar",
        renderingMode = RenderingMode.SHRINK,
        maxPercentDifference = 0.1,
    )

    private val now = 1_795_000_000_000L
    private val me = Pilot.Fiofka

    /** [TimerWidgetSink] on real views, for the screenshot. */
    private class ViewSink(private val root: View) : TimerWidgetSink {
        override fun text(id: Int, text: CharSequence) { root.findViewById<TextView>(id).text = text }
        override fun visible(id: Int, shown: Boolean) { root.findViewById<View>(id).visibility = if (shown) View.VISIBLE else View.GONE }
        override fun textColor(id: Int, color: Int) = root.findViewById<TextView>(id).setTextColor(color)
        override fun background(id: Int, color: Int) = root.findViewById<View>(id).setBackgroundColor(color)
        override fun countdown(id: Int, endsAt: Long?, now: Long) { root.findViewById<TextView>(id).text = endsAt?.let { clock(it - now) } ?: "" }
        override fun progress(id: Int, max: Int, value: Int) = root.findViewById<ProgressBar>(id).run { this.max = max; progress = value }
        override fun image(id: Int, res: Int, description: CharSequence) = root.findViewById<ImageView>(id).run { setImageResource(res); contentDescription = description }
    }

    private fun widget(timers: List<WingTimer>, pilot: Pilot?): View {
        val view = paparazzi.inflate<View>(R.layout.timer_widget)
        drawTimerFace(paparazzi.context, timerWidgetFace(timers, pilot, now), widgetPilotColor(paparazzi.context, pilot), now, ViewSink(view))
        return view
    }

    @Test fun faces() {
        val ctx = paparazzi.context
        val px = { dp: Int -> (dp * ctx.resources.displayMetrics.density).toInt() }
        val sleeper = WingTimer("s", "sleeper", "Sleeper gas", now - 5 * MIN - 13 * SEC, 15 * MIN, owner = me.id)
        val wreck = WingTimer("d", "despawn", "Wreck", now - MIN, 2 * 60 * MIN, owner = me.id)
        val ghost = WingTimer("g", "gas", "Ghost site", now - 12 * MIN, 20 * MIN, owner = Pilot.Decxus.id)
        val paused = WingTimer("p", "cyno", "Cyno", now - 4 * MIN, 10 * MIN, pausedAt = now - MIN, owner = me.id)
        val faces = listOf(
            widget(listOf(sleeper, wreck), me) to 168,
            widget(listOf(ghost), me) to 168,
            widget(listOf(paused), me) to 168,
            widget(listOf(WingTimer("m", "mining", "Mining cycle", now - 10 * MIN, 150 * SEC, owner = me.id)), me) to 168,
            widget(listOf(wreck), me) to 110,
        )
        // A dark wallpaper, two widgets a row, at a 2×2 cell's size (168dp) or the minimum (110dp), with the launcher's gap.
        val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(0x10, 0x14, 0x18)); setPadding(px(16), px(16), px(16), px(16)) }
        faces.chunked(2).forEach { pair ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, (f, size) ->
                row.addView(FrameLayout(ctx).apply { addView(f, FrameLayout.LayoutParams(px(size), px(size))) },
                    LinearLayout.LayoutParams(px(size), px(size)).apply { if (i > 0) marginStart = px(16) })
            }
            grid.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(16) })
        }
        paparazzi.snapshot(grid)
    }
}
