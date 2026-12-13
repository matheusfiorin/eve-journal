package com.echelon.eve.plan.starmap

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// The 3D star map's maths, ported from the site (map.js projector, frame and easeStep; mapview.js StarMap's camera).
// Pure, so projection, orbit, zoom, pan and picking are unit-tested; Region3D only draws what this computes.

/** A system's 3D position in light-years (map.positions). */
data class Placed(val id: Long, val x: Float, val y: Float, val z: Float) {
    companion object {
        /** The bridge's [[id, x, y, z], …]. */
        fun parseAll(e: JsonElement): List<Placed> = e.jsonArray.map {
            val a = it.jsonArray
            Placed(a[0].jsonPrimitive.long, a[1].jsonPrimitive.float, a[2].jsonPrimitive.float, a[3].jsonPrimitive.float)
        }
    }
}

/** Where to point the camera and how far the systems reach from there: their bounding sphere (map.js frame). */
data class Frame3D(val x: Float, val y: Float, val z: Float, val radius: Float) {
    companion object {
        fun of(points: List<Placed>): Frame3D {
            if (points.isEmpty()) return Frame3D(0f, 0f, 0f, 1f)
            var sx = 0.0; var sy = 0.0; var sz = 0.0
            for (p in points) { sx += p.x; sy += p.y; sz += p.z }
            val n = points.size
            val cx = sx / n; val cy = sy / n; val cz = sz / n
            var r = 1.0
            for (p in points) { val dx = p.x - cx; val dy = p.y - cy; val dz = p.z - cz; r = max(r, sqrt(dx * dx + dy * dy + dz * dz)) }
            return Frame3D(cx.toFloat(), cy.toFloat(), cz.toFloat(), r.toFloat())
        }
    }
}

/** A point on screen: pixels, its depth in front of the camera, and [scale] (pixels per light-year there). */
data class Projected(val x: Float, val y: Float, val depth: Float, val scale: Float)

/**
 * The 3D camera: it orbits ([yaw], [pitch]) a point ([x], [y], [z]) from [distance] light-years away. Every change
 * returns a new camera; zoom stays within [MIN_DISTANCE]..[MAX_DISTANCE] (the site's ZOOM_3D) and pitch within ±[MAX_PITCH].
 */
data class Camera3D(
    val yaw: Float = 0.6f,
    val pitch: Float = 0.55f,
    val distance: Float = 300f,
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
) {
    /** One finger: [dx], [dy] in density-independent pixels turn the map (0.006 rad per pixel, as the site). */
    fun orbit(dx: Float, dy: Float) = copy(yaw = yaw + dx * ORBIT_PER_DP, pitch = (pitch + dy * ORBIT_PER_DP).coerceIn(-MAX_PITCH, MAX_PITCH))

    /** Multiplies the distance by [factor] (below 1 moves in), within the zoom limits. */
    fun zoomBy(factor: Float) = copy(distance = (distance * factor).coerceIn(MIN_DISTANCE, MAX_DISTANCE))

    /** Two fingers: moves the point the camera orbits in the camera's own plane, so the map follows the fingers ([fov] as the projector's). */
    fun pan(dx: Float, dy: Float, fov: Float): Camera3D {
        val k = distance / fov
        val cy = cos(yaw); val sy = sin(yaw); val sp = sin(pitch); val cp = cos(pitch)
        // right = (cy, 0, -sy), up = (-sy·sp, cp, -cy·sp)
        return copy(
            x = x + (-dx * k * cy + dy * k * (-sy * sp)),
            y = y + dy * k * cp,
            z = z + (-dx * k * -sy + dy * k * (-cy * sp)),
        )
    }

    /** The slow turn of an idle map over [dtMs] milliseconds. */
    fun turn(dtMs: Float) = copy(yaw = yaw + TURN_PER_FRAME * dtMs / FRAME_MS)

    /** Points at [f] from far enough back to see all of it (the site's fly). */
    fun framing(f: Frame3D) = copy(x = f.x, y = f.y, z = f.z, distance = max(12f, f.radius * 2.6f).coerceIn(MIN_DISTANCE, MAX_DISTANCE))

    /** Moves [share] of the way to [goal]'s centre and distance (the site eases those, never the angles). */
    fun easeToward(goal: Camera3D, share: Float) = copy(
        x = x + (goal.x - x) * share, y = y + (goal.y - y) * share, z = z + (goal.z - z) * share,
        distance = distance + (goal.distance - distance) * share,
    )

    /** True when [goal]'s centre and distance are reached (the site's 1% of the distance, 0.01 ly). */
    fun reached(goal: Camera3D) = abs(goal.distance - distance) <= 0.01f * distance &&
        abs(goal.x - x) <= 0.01f && abs(goal.y - y) <= 0.01f && abs(goal.z - z) <= 0.01f

    fun projector(width: Float, height: Float) = Projector(this, width, height)

    /** The system nearest the screen point ([sx], [sy]) within [radius] pixels in a [width]×[height] view, or null: a tap selects it. */
    fun nearest(points: List<Placed>, width: Float, height: Float, sx: Float, sy: Float, radius: Float): Long? {
        val pr = projector(width, height)
        var best: Long? = null
        var bestD = radius
        for (p in points) {
            val q = pr.project(p.x, p.y, p.z) ?: continue
            val d = hypot(q.x - sx, q.y - sy)
            if (d <= bestD) { bestD = d; best = p.id }
        }
        return best
    }

    companion object {
        const val MIN_DISTANCE = 8f
        const val MAX_DISTANCE = 2000f
        const val MAX_PITCH = 1.45f
        const val ORBIT_PER_DP = 0.006f
        /** The field of view: this share of the view's shorter side, in pixels, is the focal length. */
        const val FOV_SHARE = 1.1f
        /** A slow turn lasts this long in all (ms); a touch pauses it for [IDLE_MS]. */
        const val SPIN_MS = 10_000f
        const val IDLE_MS = 4_000L
        private const val TURN_PER_FRAME = 0.0012f
        private const val FRAME_MS = 1000f / 60f

        /** The share of the remaining way covered in [dtMs] (12% per 60 Hz frame), whatever the frame rate (map.js easeStep). */
        fun easeStep(dtMs: Float, perFrame: Float = 0.12f): Float = 1f - (1f - perFrame).pow(max(0f, dtMs) / FRAME_MS)
    }
}

/** The camera's perspective for a [width]×[height] view: the same maths as map.js projector(). */
class Projector(cam: Camera3D, val width: Float, val height: Float) {
    val fov: Float = min(width, height) * Camera3D.FOV_SHARE
    private val cosYaw = cos(cam.yaw)
    private val sinYaw = sin(cam.yaw)
    private val cosPitch = cos(cam.pitch)
    private val sinPitch = sin(cam.pitch)
    private val ox = cam.x
    private val oy = cam.y
    private val oz = cam.z
    private val away = cam.distance
    private val hw = width / 2
    private val hh = height / 2

    /** The point on screen, or null when it is behind the camera. */
    fun project(x: Float, y: Float, z: Float): Projected? {
        val dx = x - ox; val dy = y - oy; val dz = z - oz
        val rx = dx * cosYaw - dz * sinYaw; val rz = dx * sinYaw + dz * cosYaw
        val depth = dy * sinPitch + rz * cosPitch + away
        if (depth <= 1f) return null
        val scale = fov / depth
        return Projected(hw + rx * scale, hh - (dy * cosPitch - rz * sinPitch) * scale, depth, scale)
    }

    /** Every point at once into reused arrays (no allocation per frame): x, y and scale; x is NaN behind the camera. */
    fun projectAll(points: List<Placed>, outX: FloatArray, outY: FloatArray, outScale: FloatArray) {
        for (i in points.indices) {
            val p = points[i]
            val dx = p.x - ox; val dy = p.y - oy; val dz = p.z - oz
            val rx = dx * cosYaw - dz * sinYaw; val rz = dx * sinYaw + dz * cosYaw
            val depth = dy * sinPitch + rz * cosPitch + away
            if (depth <= 1f) { outX[i] = Float.NaN; outY[i] = Float.NaN; outScale[i] = 0f; continue }
            val scale = fov / depth
            outX[i] = hw + rx * scale; outY[i] = hh - (dy * cosPitch - rz * sinPitch) * scale; outScale[i] = scale
        }
    }
}
