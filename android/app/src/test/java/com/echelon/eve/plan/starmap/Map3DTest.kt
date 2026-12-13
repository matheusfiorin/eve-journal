package com.echelon.eve.plan.starmap

import com.echelon.eve.core.js.PlannerBridge
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sqrt

/** The 3D map's camera and projector (map.js projector, frame, easeStep; mapview.js orbit, zoom, pan, pick) and its bridge call. */
class Map3DTest {
    companion object {
        // StarMapLogicTest's fixture: The Forge (Jita, Perimeter, Tama) and Domain (Niarja, Amarr), with 3D positions.
        private const val UNIVERSE = """{"systems":{"30000142":["Jita",0.946,10000002,[30000144],0,[0,0,0],[0,0],20000020],"30000144":["Perimeter",0.95,10000002,[30000142,30003504,30002813],4,[1,0,1],[4,0],20000020],"30003504":["Niarja",0.5,10000043,[30000144,30002187],3,[3,1,4],[8,4],20000322],"30002187":["Amarr",1,10000043,[30003504],0,[5,1,7],[12,6],20000322],"30002813":["Tama",0.3,10000002,[30000144],5,[2,-1,-2],[4,-5],20000021]},"regions":{"10000002":"The Forge","10000043":"Domain"},"constellations":{"20000020":["Kimotoro",10000002]},"stations":[]}"""
        private lateinit var bridge: PlannerBridge

        @BeforeClass @JvmStatic fun load() { bridge = PlannerBridge(File("src/main/assets/planners.js").readText()) }
        @AfterClass @JvmStatic fun close() = bridge.close()
    }

    /** The camera's distance to the point it orbits, read back from the projection's depth. */
    private fun dist(a: Camera3D, x: Float, y: Float, z: Float) = a.projector(800f, 600f).project(x, y, z)!!.depth

    @Test fun theCentreProjectsToTheMiddleOfTheView() {
        val cam = Camera3D(yaw = 1.1f, pitch = -0.4f, distance = 50f, x = 3f, y = -2f, z = 7f)
        val p = cam.projector(800f, 600f).project(3f, -2f, 7f)!!
        assertEquals(400f, p.x, 1e-3f); assertEquals(300f, p.y, 1e-3f)
        assertEquals(50f, p.depth, 1e-3f)
        assertEquals(600f * Camera3D.FOV_SHARE / 50f, p.scale, 1e-4f)
        // Up in space is up on screen; a point behind the camera has no place on it.
        assertTrue(Camera3D(yaw = 0f, pitch = 0f, distance = 50f).projector(800f, 600f).project(0f, 5f, 0f)!!.y < 300f)
        assertNull(Camera3D(yaw = 0f, pitch = 0f, distance = 50f).projector(800f, 600f).project(0f, 0f, -60f))
    }

    @Test fun projectAllMatchesProjectAndMarksPointsBehindTheCamera() {
        val cam = Camera3D(yaw = 0.3f, pitch = 0.2f, distance = 20f)
        val pts = listOf(Placed(1, 1f, 2f, 3f), Placed(2, 0f, 0f, -40f), Placed(3, -5f, 1f, 2f))
        val x = FloatArray(3); val y = FloatArray(3); val s = FloatArray(3)
        val pr = cam.projector(500f, 900f)
        pr.projectAll(pts, x, y, s)
        for (i in listOf(0, 2)) {
            val p = pr.project(pts[i].x, pts[i].y, pts[i].z)!!
            assertEquals(p.x, x[i], 1e-4f); assertEquals(p.y, y[i], 1e-4f); assertEquals(p.scale, s[i], 1e-5f)
        }
        assertTrue(x[1].isNaN())
        assertNull(pr.project(0f, 0f, -40f))
    }

    @Test fun orbitKeepsTheDistanceAndClampsThePitch() {
        val cam = Camera3D(yaw = 0.6f, pitch = 0.55f, distance = 120f, x = 1f, y = 2f, z = 3f)
        val turned = cam.orbit(150f, -80f)
        assertEquals(0.6f + 150f * 0.006f, turned.yaw, 1e-5f)
        assertEquals(0.55f - 80f * 0.006f, turned.pitch, 1e-5f)
        assertEquals(120f, dist(turned, 1f, 2f, 3f), 1e-3f)
        // The centre stays in the middle whatever the angle.
        val p = turned.projector(800f, 600f).project(1f, 2f, 3f)!!
        assertEquals(400f, p.x, 1e-3f); assertEquals(300f, p.y, 1e-3f)
        assertEquals(Camera3D.MAX_PITCH, cam.orbit(0f, 10_000f).pitch, 0f)
        assertEquals(-Camera3D.MAX_PITCH, cam.orbit(0f, -10_000f).pitch, 0f)
        // A full turn of yaw comes back to the same view.
        val full = cam.orbit((2 * PI / 0.006).toFloat(), 0f).projector(800f, 600f).project(5f, 0f, 0f)!!
        val same = cam.projector(800f, 600f).project(5f, 0f, 0f)!!
        assertEquals(same.x, full.x, 0.05f); assertEquals(same.y, full.y, 0.05f)
    }

    @Test fun zoomStaysWithinTheSitesLimits() {
        val cam = Camera3D(distance = 100f)
        assertEquals(80f, cam.zoomBy(0.8f).distance, 1e-4f)
        assertEquals(Camera3D.MIN_DISTANCE, cam.zoomBy(0.001f).distance, 0f)
        assertEquals(Camera3D.MAX_DISTANCE, cam.zoomBy(1000f).distance, 0f)
        assertEquals(8f, Camera3D.MIN_DISTANCE, 0f); assertEquals(2000f, Camera3D.MAX_DISTANCE, 0f)
    }

    @Test fun panMovesTheMapWithTheFingers() {
        val cam = Camera3D(yaw = 0.9f, pitch = 0.3f, distance = 60f)
        val pr = cam.projector(800f, 600f)
        val before = pr.project(0f, 0f, 0f)!!
        val moved = cam.pan(40f, -25f, pr.fov)
        val after = moved.projector(800f, 600f).project(0f, 0f, 0f)!!
        // The old centre follows the fingers: 40 px right, 25 px up.
        assertEquals(before.x + 40f, after.x, 1e-2f); assertEquals(before.y - 25f, after.y, 1e-2f)
        assertEquals(60f, moved.distance, 0f)
    }

    @Test fun easingIsFrameRateIndependentAndReachesTheGoal() {
        assertEquals(0.12f, Camera3D.easeStep(1000f / 60f), 1e-5f)
        // Two 60 Hz frames cover what one 30 Hz frame does.
        val two = 1f - (1f - Camera3D.easeStep(1000f / 60f)) * (1f - Camera3D.easeStep(1000f / 60f))
        assertEquals(two, Camera3D.easeStep(2000f / 60f), 1e-5f)
        assertEquals(0f, Camera3D.easeStep(-5f), 0f)
        val goal = Camera3D(distance = 40f, x = 10f, y = 0f, z = -5f)
        var cam = Camera3D(distance = 300f)
        var frames = 0
        while (!cam.reached(goal) && frames < 1000) { cam = cam.easeToward(goal, Camera3D.easeStep(1000f / 60f)); frames++ }
        assertTrue("eased in $frames frames", frames in 10..200)
        assertEquals(0.6f, cam.yaw, 0f)
        assertEquals(cam.yaw + 0.0012f * 2, cam.turn(2000f / 60f).yaw, 1e-6f)
    }

    @Test fun aTapPicksTheNearestProjectedSystemWithinReach() {
        val cam = Camera3D(yaw = 0f, pitch = 0f, distance = 50f)
        val pts = listOf(Placed(1, 0f, 0f, 0f), Placed(2, 2f, 0f, 0f), Placed(3, 0f, 0f, -80f))
        val pr = cam.projector(800f, 600f)
        val two = pr.project(2f, 0f, 0f)!!
        assertEquals(2L, cam.nearest(pts, 800f, 600f, two.x - 3f, two.y + 4f, 22f))
        assertEquals(1L, cam.nearest(pts, 800f, 600f, 402f, 301f, 22f))
        assertNull(cam.nearest(pts, 800f, 600f, 100f, 100f, 22f))
        // Behind the camera never counts, even where it would land.
        assertNull(Camera3D(yaw = 0f, pitch = 0f, distance = 50f).nearest(listOf(Placed(9, 0f, 0f, -80f)), 800f, 600f, 400f, 300f, 1e6f))
    }

    @Test fun positionsAndFramingMatchTheBridge() = runTest {
        bridge.loadUniverse(UNIVERSE)
        val forge = Placed.parseAll(Json.parseToJsonElement(bridge.callRaw("map.positions", """{"region":10000002}""")))
        assertEquals(listOf(Placed(30000142, 0f, 0f, 0f), Placed(30000144, 1f, 0f, 1f), Placed(30002813, 2f, -1f, -2f)), forge)
        assertEquals(5, Placed.parseAll(Json.parseToJsonElement(bridge.callRaw("map.positions", "{}"))).size)

        // The Kotlin frame is the web's frame (map.frame): centre (1, -1/3, -1/3), radius √(1 + 4/9 + 25/9).
        val f = Frame3D.of(forge)
        val web = Json.parseToJsonElement(bridge.callRaw("map.frame", """{"ids":[30000142,30000144,30002813]}""")).jsonObject
        val centre = web.getValue("center").jsonArray.map { it.jsonPrimitive.float }
        assertEquals(3, centre.size)
        assertEquals(centre[0], f.x, 1e-5f); assertEquals(centre[1], f.y, 1e-5f); assertEquals(centre[2], f.z, 1e-5f)
        assertEquals(web.getValue("radius").jsonPrimitive.float, f.radius, 1e-5f)
        assertEquals(sqrt(38f / 9f), f.radius, 1e-5f)
        // Framing points at the centre from 2.6 radii back (12 ly at least), and the region sits in the middle.
        val cam = Camera3D().framing(f)
        assertEquals(12f, cam.distance, 0f)
        assertEquals(30f, Camera3D().framing(Frame3D(0f, 0f, 0f, 30f / 2.6f)).distance, 1e-3f)
        val mid = cam.projector(800f, 600f).project(f.x, f.y, f.z)
        assertNotNull(mid); assertEquals(400f, mid!!.x, 1e-3f)
        // Nothing to frame: the origin, one light-year round, as the web.
        assertEquals(Frame3D(0f, 0f, 0f, 1f), Frame3D.of(emptyList()))
    }
}
