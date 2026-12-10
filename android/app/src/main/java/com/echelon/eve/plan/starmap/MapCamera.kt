package com.echelon.eve.plan.starmap

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The 2D map's camera: map units to screen pixels by one [scale] and an offset ([x], [y]). Pure, so pan, pinch, fit
 * and hit tests are unit-tested (the site's ui/gestures.js zoomBox, panBox and fitBox). [min] and [max] bound the scale.
 */
data class MapCamera(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f, val min: Float = 0.01f, val max: Float = 100f) {
    fun screenX(mx: Float) = mx * scale + x
    fun screenY(my: Float) = my * scale + y
    fun mapX(sx: Float) = (sx - x) / scale
    fun mapY(sy: Float) = (sy - y) / scale

    fun pan(dx: Float, dy: Float) = copy(x = x + dx, y = y + dy)

    /** Zooms by [factor] keeping the map point under ([fx], [fy]) where it is: the pinch centre stays under the fingers. */
    fun zoom(factor: Float, fx: Float, fy: Float): MapCamera {
        val s = (scale * factor).coerceIn(min, max)
        val k = s / scale
        return copy(scale = s, x = fx - (fx - x) * k, y = fy - (fy - y) * k)
    }

    /** Puts map point ([mx], [my]) at the view's centre, zoomed in to at least [atLeast] (never out). */
    fun centerOn(mx: Float, my: Float, viewW: Float, viewH: Float, atLeast: Float = scale): MapCamera {
        val s = max(scale, atLeast).coerceIn(min, max)
        return copy(scale = s, x = viewW / 2 - mx * s, y = viewH / 2 - my * s)
    }

    companion object {
        /** How far out past "whole region" a pinch may go. */
        const val ZOOM_OUT = 0.5f

        /**
         * The whole [w]×[h] map centred in a [viewW]×[viewH] view, [pad] pixels clear on each side; zoom runs from half of
         * that up to [maxScale] (pixels per map unit).
         */
        fun fit(w: Float, h: Float, viewW: Float, viewH: Float, pad: Float, maxScale: Float): MapCamera {
            if (w <= 0f || h <= 0f || viewW <= 0f || viewH <= 0f) return MapCamera()
            val s = min(min((viewW - 2 * pad).coerceAtLeast(1f) / w, (viewH - 2 * pad).coerceAtLeast(1f) / h), maxScale)
            return MapCamera(s, (viewW - w * s) / 2, (viewH - h * s) / 2, min = s * ZOOM_OUT, max = max(maxScale, s))
        }
    }
}

/** Text level of detail from density-independent pixels per map unit (ui/mapstate.js lod): names go below 0.6, security below 0.8. */
enum class MapLod { Min, Low, Full;
    companion object { fun of(dpPerUnit: Float) = if (dpPerUnit < 0.6f) Min else if (dpPerUnit < 0.8f) Low else Full }
}

/** The node nearest the screen point ([sx], [sy]) within [radius] pixels, or null: a tap selects it. */
fun MapCamera.nearest(nodes: List<MapNode>, sx: Float, sy: Float, radius: Float): MapNode? {
    var best: MapNode? = null
    var bestD = radius
    for (n in nodes) {
        val d = hypot(screenX(n.x) - sx, screenY(n.y) - sy)
        if (d <= bestD) { bestD = d; best = n }
    }
    return best
}

/** The labelled exit nearest the screen point within [radius] pixels: a tap on a neighbour's name opens that region. */
fun MapCamera.nearestExit(exits: List<MapExit>, sx: Float, sy: Float, radius: Float): MapExit? =
    exits.filter { it.label }.minByOrNull { hypot(screenX(it.x) - sx, screenY(it.y) - sy) }?.takeIf { hypot(screenX(it.x) - sx, screenY(it.y) - sy) <= radius }
