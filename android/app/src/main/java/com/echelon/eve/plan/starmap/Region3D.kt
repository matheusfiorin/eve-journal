package com.echelon.eve.plan.starmap

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.echelon.eve.core.model.SolarSystem
import com.echelon.eve.ui.format.secColor
import com.echelon.eve.ui.motion.rememberHaptics
import com.echelon.eve.ui.theme.Echelon
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min

/** A tap selects the nearest system this close (the site's reach on touch screens). */
private val TAP_REACH = 22.dp
/** Names show once systems are this far apart per light-year (dp), nearest first, never overlapping. */
private const val LABEL_DP_PER_LY = 4f
/** A search, a gate or Locate me moves in to at most this share of the whole-region distance. */
private const val FOCUS_SHARE = 0.45f
private const val FRAME_MS = 1000f / 60f

/** Animation bookkeeping that never needs a redraw by itself: what is left of the slow turn, and until when a touch holds it. */
private class Turn(var left: Float, var idleUntil: Long = 0L)

/** Per-frame scratch, reused so a frame allocates no arrays: projected x, y and scale per system, the label boxes drawn so far, and the order names are tried in. */
private class Scratch(n: Int) {
    val x = FloatArray(n)
    val y = FloatArray(n)
    val s = FloatArray(n)
    val boxes = FloatArray(n * 4)
    val order = IntArray(n)
}

/**
 * The region in 3D (the site's "Region in 3D"): gates as lines, systems as security-coloured dots, rings for the
 * selection and the pilot, names when the systems are far enough apart. One finger orbits, a pinch zooms, two fingers
 * move the map, a tap selects the nearest system within 22 dp (or clears the selection). It turns slowly for ten seconds
 * at first (not with reduced motion; a touch pauses it for four) and only redraws while something moves.
 *
 * Stateless apart from its camera: [systems] are the region's positions (map.positions; keep the same list instance
 * until the region changes, since a new list reframes the camera), [edges] its gates (RegionMap.edges), [known] gives
 * names and security. [fits] and [focus] are counters: a change of [fits] moves back to the whole region, a change of
 * [focus] moves to [selected].
 */
@Composable
fun Region3D(
    systems: List<Placed>,
    edges: List<MapEdge>,
    known: Map<Long, SolarSystem>,
    selected: Long?,
    here: Long?,
    onSelect: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    fits: Int = 0,
    focus: Int = 0,
    description: String = "Region in 3D",
    focusFrom: Int = focus,
) {
    val c = Echelon.colors
    val reduce = Echelon.reduceMotion
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val home = remember(systems) { Camera3D().framing(Frame3D.of(systems)) }
    var cam by remember(systems) { mutableStateOf(home) }
    var goal by remember(systems) { mutableStateOf<Camera3D?>(null) }
    // Grows when a gesture starts or ends, so the turn waits and then picks up again.
    var touches by remember { mutableIntStateOf(0) }
    val turn = remember { Turn(if (reduce) 0f else Camera3D.SPIN_MS) }
    val current by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)

    // Only later changes move the camera: counts already above zero when the view first shows are old taps. [focusFrom]
    // is the focus count from before: the caller's count when 3D was opened, so a pick that loads a new region still flies.
    val fitsAtStart = remember { fits }
    val focusAtStart = remember { focusFrom }
    LaunchedEffect(fits) { if (fits != fitsAtStart) goal = home }
    LaunchedEffect(focus) {
        if (focus == focusAtStart) return@LaunchedEffect
        val p = selected?.let { id -> systems.firstOrNull { it.id == id } } ?: return@LaunchedEffect
        val from = goal ?: cam
        goal = from.copy(x = p.x, y = p.y, z = p.z, distance = min(from.distance, home.distance * FOCUS_SHARE).coerceAtLeast(Camera3D.MIN_DISTANCE))
    }
    // Frames run only while the camera eases toward a goal or the slow turn has time left; then this returns.
    LaunchedEffect(systems, goal, touches, reduce) {
        val target = goal
        if (target == null && (reduce || turn.left <= 0f)) return@LaunchedEffect
        if (target == null) { val wait = turn.idleUntil - SystemClock.uptimeMillis(); if (wait > 0) delay(wait) }
        var last = 0L
        while (true) {
            val t = withFrameNanos { it }
            val dt = if (last == 0L) FRAME_MS else min(100f, (t - last) / 1_000_000f)
            last = t
            var next = cam
            val spinning = !reduce && turn.left > 0f && SystemClock.uptimeMillis() >= turn.idleUntil
            if (spinning) { next = next.turn(dt); turn.left -= dt }
            val g = goal
            if (g != null) {
                next = next.easeToward(g, if (reduce) 1f else Camera3D.easeStep(dt))
                if (next.reached(g)) {
                    cam = next.copy(x = g.x, y = g.y, z = g.z, distance = g.distance)
                    goal = null // restarts this effect, which carries on turning if there is turn left
                    break
                }
            } else if (!spinning) break
            cam = next
        }
    }

    val nameStyle = Echelon.type.label.copy(color = c.textMuted)
    val index: Map<Long, Int> = remember(systems) { HashMap<Long, Int>(systems.size * 2).apply { systems.forEachIndexed { i, p -> put(p.id, i) } } }
    val gates: IntArray = remember(systems, edges) {
        val out = ArrayList<Int>(edges.size * 3)
        for (e in edges) { val a = index[e.a] ?: continue; val b = index[e.b] ?: continue; out += a; out += b; out += if (e.cross) 1 else 0 }
        out.toIntArray()
    }
    val dots: List<Color> = remember(systems, known) { systems.map { secColor(known[it.id]?.sec ?: 0.0) } }
    val names: List<TextLayoutResult> = remember(systems, known, nameStyle, measurer, density.density, density.fontScale) { systems.map { measurer.measure(known[it.id]?.name ?: "${it.id}", nameStyle) } }
    val scratch = remember(systems) { Scratch(systems.size) }
    val dotMin = with(density) { 2.dp.toPx() }
    val dotMax = with(density) { 5.dp.toPx() }
    val ring = with(density) { 11.dp.toPx() }
    val hereRing = with(density) { 15.dp.toPx() }
    val gap = with(density) { 6.dp.toPx() }
    val stroke = with(density) { 1.dp.toPx() }
    val ringStroke = with(density) { 1.5.dp.toPx() }
    val labelMin = LABEL_DP_PER_LY * density.density
    val dash = remember(density) { PathEffect.dashPathEffect(floatArrayOf(with(density) { 4.dp.toPx() }, with(density) { 4.dp.toPx() })) }

    Canvas(
        modifier.fillMaxSize()
            .semantics { contentDescription = description }
            .pointerInput(systems) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var moving = false
                    var multi = false
                    var travel = Offset.Zero
                    var stretch = 1f
                    try {
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) multi = true
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            if (!moving) {
                                travel += pan
                                stretch *= zoom
                                val slop = viewConfiguration.touchSlop
                                if (travel.getDistance() > slop || abs(1f - stretch) * event.calculateCentroidSize(useCurrent = false) > slop) {
                                    moving = true
                                    goal = null
                                    turn.idleUntil = Long.MAX_VALUE
                                    touches++
                                }
                            }
                            if (moving) {
                                val fov = min(size.width, size.height) * Camera3D.FOV_SHARE
                                // Once two fingers were down, the one left after a lift doesn't start turning the map. Orbit is per dp
                                // (this.density: the gesture scope's, not the composable's Density above).
                                if (pressed >= 2) cam = cam.zoomBy(1f / zoom).pan(pan.x, pan.y, fov)
                                else if (!multi) cam = cam.orbit(pan.x / this.density, pan.y / this.density)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        // Also when the gesture is cancelled mid-drag (pointerInput restarting), or the turn would stay held.
                        if (moving) { turn.idleUntil = SystemClock.uptimeMillis() + Camera3D.IDLE_MS; touches++ }
                    }
                }
            }
            .pointerInput(systems) {
                detectTapGestures(onTap = { p ->
                    val id = cam.nearest(systems, size.width.toFloat(), size.height.toFloat(), p.x, p.y, TAP_REACH.toPx())
                    when {
                        id != null -> { haptics.select(); select(id) }
                        current != null -> select(null)
                    }
                })
            },
    ) {
        val n = systems.size
        if (n == 0) return@Canvas
        val sx = scratch.x; val sy = scratch.y; val ss = scratch.s
        cam.projector(size.width, size.height).projectAll(systems, sx, sy, ss)
        fun onScreen(i: Int, margin: Float = 40f) = !sx[i].isNaN() && sx[i] > -margin && sy[i] > -margin && sx[i] < size.width + margin && sy[i] < size.height + margin
        // Gates: solid inside a constellation, dashed between constellations, as on the 2D map.
        var g = 0
        while (g < gates.size) {
            val a = gates[g]; val b = gates[g + 1]; val cross = gates[g + 2] == 1
            g += 3
            if (sx[a].isNaN() || sx[b].isNaN()) continue
            drawLine(c.lineStrong, Offset(sx[a], sy[a]), Offset(sx[b], sy[b]), stroke, pathEffect = if (cross) dash else null)
        }
        // Where the pilot is, then the selection, under the dots.
        val hereAt = here?.let { index[it] }
        val selAt = selected?.let { index[it] }
        if (hereAt != null && !sx[hereAt].isNaN()) drawCircle(c.ok, hereRing, Offset(sx[hereAt], sy[hereAt]), style = Stroke(ringStroke))
        if (selAt != null && !sx[selAt].isNaN()) {
            val p = Offset(sx[selAt], sy[selAt])
            drawCircle(c.accentSoft, ring, p); drawCircle(c.accent, ring, p, style = Stroke(ringStroke * 1.4f))
        }
        for (i in 0 until n) {
            if (!onScreen(i)) continue
            drawCircle(dots[i], (ss[i] * 0.45f).coerceIn(dotMin, dotMax), Offset(sx[i], sy[i]))
        }
        // Names: the selection and the pilot's system always, then the nearest first, skipping any that would overlap.
        val boxes = scratch.boxes
        var taken = 0
        fun place(i: Int, always: Boolean, color: Color) {
            val t = names[i]
            val left = sx[i] + gap; val top = sy[i] - gap - t.size.height
            val right = left + t.size.width; val bottom = top + t.size.height
            if (!always) for (k in 0 until taken) {
                val o = k * 4
                if (left < boxes[o + 2] + gap && boxes[o] < right + gap && top < boxes[o + 3] && boxes[o + 1] < bottom) return
            }
            val o = taken * 4
            boxes[o] = left; boxes[o + 1] = top; boxes[o + 2] = right; boxes[o + 3] = bottom
            taken++
            drawText(t, color = color, topLeft = Offset(left, top))
        }
        if (selAt != null && onScreen(selAt, 0f)) place(selAt, true, c.text)
        if (hereAt != null && hereAt != selAt && onScreen(hereAt, 0f)) place(hereAt, true, c.text)
        // The rest, nearest (largest scale) first: an insertion sort of indices in the scratch array, so no list per frame.
        val order = scratch.order
        var m = 0
        for (i in 0 until n) {
            if (i == selAt || i == hereAt || ss[i] < labelMin || !onScreen(i, 0f)) continue
            var j = m
            while (j > 0 && ss[order[j - 1]] < ss[i]) { order[j] = order[j - 1]; j-- }
            order[j] = i
            m++
        }
        for (k in 0 until m) place(order[k], false, Color.Unspecified)
    }
}
