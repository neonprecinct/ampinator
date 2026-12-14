// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperRouteTest {
    private val wave = FloatArray(PaperRoute.WAVE)
    private val spec = FloatArray(PaperRoute.SPEC)

    @Test
    fun scrollAdvancesAtAConstantSpeed() {
        val quiet = PaperRoute(1)
        val loud = PaperRoute(99)
        val dt = 1f / 60f
        var previous = 0f
        repeat(180) {
            quiet.stepAnalyzed(dt, 0f, 0f, wave, spec)
            loud.stepAnalyzed(dt, 1.2f, 1f, wave, spec)
            assertEquals(quiet.scroll, loud.scroll, 1e-5f)
            assertTrue(quiet.scroll > previous)
            previous = quiet.scroll
        }
        assertEquals(180f * dt * PaperRoute.SPEED, quiet.scroll, 1e-4f)
    }

    @Test
    fun aLongGapDoesNotJumpTheStreetBackwardOrForward() {
        val route = PaperRoute(1)
        route.stepAnalyzed(1f, 0f, 0f, wave, spec)
        assertEquals(PaperRoute.MAX_DT * PaperRoute.SPEED, route.scroll, 1e-5f)
        val held = route.scroll
        route.stepAnalyzed(-2f, 0.9f, 0.9f, wave, spec)
        assertEquals(held, route.scroll, 0f)
    }

    @Test
    fun silenceNeverThrows() {
        val route = PaperRoute(4)
        repeat(300) { route.stepAnalyzed(1f / 60f, 0.08f, 0.02f, wave, spec) }
        assertEquals(0, route.throws)
        assertTrue(route.flights.isEmpty())
        assertTrue(route.cracks.isEmpty())
    }

    @Test
    fun aBassSpikeThrowsAPaper() {
        val route = PaperRoute(5)
        repeat(90) { route.stepAnalyzed(1f / 60f, 0.12f, 0.05f, wave, spec) }
        assertEquals(0, route.throws)
        repeat(6) { route.stepAnalyzed(1f / 60f, 0.95f, 0.8f, wave, spec) }
        assertEquals(1, route.throws)
        assertEquals(1, route.flights.size)
        assertTrue(route.flights[0].age < PaperRoute.FLIGHT_DUR)
    }

    @Test
    fun louderBeatsMissMoreOften() {
        val quiet = missesFor(0x51A7, 0.55f)
        val loud = missesFor(0x51A7, 1.05f)
        assertTrue("quiet=$quiet loud=$loud", quiet > 0)
        assertTrue("quiet=$quiet loud=$loud", loud > quiet + 4)
        assertTrue(loud < throwsFor(0x51A7, 1.05f))
    }

    @Test
    fun aCrackedWindowTakesTheNextPaperOnThePorch() {
        val route = PaperRoute(8)
        var porch = false
        var steps = 0
        while (!porch && steps < 9000) {
            val hit = steps % 18 < 3
            route.stepAnalyzed(1f / 60f, if (hit) 1.15f else 0.08f, if (hit) 0.9f else 0.05f, wave, spec)
            porch = route.flights.any { flight -> !flight.miss && route.cracks.any { it.house == flight.house } }
            steps++
        }
        assertTrue(
            "throws=${route.throws} misses=${route.misses} cracks=${route.cracks.map { it.house }} scroll=${route.scroll}",
            porch,
        )
    }

    @Test
    fun pedalsAndWheelsAdvanceWithDistanceNotWithTheMusic() {
        val quiet = PaperRoute(2)
        val loud = PaperRoute(2)
        val dt = 1f / 60f
        repeat(120) {
            quiet.stepAnalyzed(dt, 0f, 0f, wave, spec)
            loud.stepAnalyzed(dt, 1.2f, 1f, wave, spec)
        }
        assertEquals(quiet.pedalPhase, loud.pedalPhase, 1e-4f)
        assertEquals(quiet.wheelPhase, loud.wheelPhase, 1e-4f)
        assertTrue(quiet.pedalPhase > quiet.scroll * PaperRoute.PEDAL_PER_UNIT * 0.98f)
        assertTrue(quiet.wheelPhase > quiet.pedalPhase * 1.4f)
    }

    @Test
    fun aFastDenseTrackDoesNotSprayPapers() {
        val route = PaperRoute(0x51A7)
        val times = ArrayList<Float>()
        var thrown = 0
        var previousHouses = emptyList<Int>()
        val dumpPath = System.getenv("PAPER_DUMP")
        val dump = if (dumpPath != null) FrameDump() else null
        val log = if (dumpPath != null) {
            val logFile = File("$dumpPath.log")
            logFile.parentFile?.mkdirs()
            logFile.printWriter()
        } else {
            null
        }
        val dt = 1f / 60f
        repeat(60 * 60) { frame ->
            val t = frame * dt
            val kick = t >= 0.40f && ((t - 0.40f) / 0.18f).let { n ->
                val phase = (t - 0.40f) - kotlin.math.floor(n).toFloat() * 0.18f
                phase < 0.04f
            }
            val n = if (t < 0.40f) 0 else kotlin.math.floor((t - 0.40f) / 0.18f).toInt()
            val bass = when {
                !kick -> 0.08f
                n % 4 == 3 -> 1.18f
                else -> 0.62f
            }
            route.stepAnalyzed(dt, bass, if (kick) 0.8f else 0.05f, wave, spec)
            if (dump != null && route.time <= 16.05f) dump.add(route)
            val houses = route.flights.map { it.house }
            assertEquals(houses.toSet().size, houses.size)
            if (route.throws > thrown) {
                if (times.isNotEmpty()) assertTrue(route.time - times.last() >= 0.60f)
                times.add(route.time)
                thrown = route.throws
                val flight = route.flights.lastOrNull()
                log?.println(
                    "THROW t=%.3f house=%d miss=%d bike=%.2f flights=%d".format(
                        route.time,
                        flight?.house ?: -1,
                        if (flight?.miss == true) 1 else 0,
                        route.bikeX,
                        route.flights.size,
                    ),
                )
            }
            if (log != null && frame % 15 == 0) {
                val near = route.obstacles.minByOrNull { abs(it.y - route.scroll) }
                log.println(
                    "t=%.3f bike=%.2f lean=%.2f near=%s dy=%.2f chase=%.2f".format(
                        route.time,
                        route.bikeX,
                        route.lean,
                        near?.let { kindName(it.kind) } ?: "-",
                        if (near == null) 0f else near.y - route.scroll,
                        near?.chase ?: 0f,
                    ),
                )
            }
            previousHouses = houses
        }
        if (dump != null && dumpPath != null) {
            dump.write(File(dumpPath))
            log?.close()
        }
        val housesPassed = floor(route.scroll / PaperRoute.SPACING).toInt()
        assertTrue("throws=${route.throws} houses=$housesPassed", route.throws > 8)
        assertTrue("throws=${route.throws} houses=$housesPassed misses=${route.misses}", route.throws <= housesPassed + route.misses + 2)
        assertTrue(route.misses > 0)
        assertTrue(route.throws > route.misses)
        assertTrue(previousHouses.size <= PaperRoute.FLIGHTS)
    }

    @Test
    fun theRiderWeavesAroundTrafficWithoutClipping() {
        val route = PaperRoute(11)
        var minX = route.bikeX
        var maxX = route.bikeX
        var sawPed = false
        var sawCar = false
        var sawDog = false
        var chasing = false
        val dt = 1f / 60f
        repeat(20 * 60) {
            route.stepAnalyzed(dt, 0.1f, 0.05f, wave, spec)
            if (route.bikeX < minX) minX = route.bikeX
            if (route.bikeX > maxX) maxX = route.bikeX
            for (ob in route.obstacles) {
                when (ob.kind) {
                    PaperRoute.KIND_PED -> sawPed = true
                    PaperRoute.KIND_PARKED, PaperRoute.KIND_CAR -> sawCar = true
                    PaperRoute.KIND_DOG -> sawDog = true
                }
                if (ob.kind == PaperRoute.KIND_DOG && ob.chase > 0.2f) {
                    chasing = true
                    assertTrue("dog speed vx=${ob.vx} vy=${ob.vy}", abs(ob.vx) + abs(ob.vy) > 0.25f)
                }
                val yOverlap = abs(ob.y - route.scroll) < ob.halfY + PaperRoute.BIKE_HALF_Y - 0.001f
                if (!yOverlap) continue
                val lo = ob.x - ob.halfX - PaperRoute.BIKE_HALF_X
                val hi = ob.x + ob.halfX + PaperRoute.BIKE_HALF_X
                assertTrue(
                    "clip kind=${ob.kind} bike=${route.bikeX} ob=${ob.x} y=${ob.y} scroll=${route.scroll}",
                    route.bikeX <= lo + 0.001f || route.bikeX >= hi - 0.001f,
                )
            }
        }
        assertTrue("range=${maxX - minX}", maxX - minX > 0.30f)
        assertTrue(sawPed && sawCar && sawDog && chasing)
        assertTrue(maxX > PaperRoute.SIDEWALK_X + 0.15f)
    }

    @Test
    fun aCrackedWindowHealsOnceTheHouseScrollsOff() {
        val route = PaperRoute(3)
        var guard = 0
        while (route.cracks.isEmpty() && guard < 8000) {
            val hit = guard % 36 < 4
            route.stepAnalyzed(1f / 60f, if (hit) 1.15f else 0.08f, 0.5f, wave, spec)
            guard++
        }
        val house = route.cracks.first().house
        val target = house * PaperRoute.SPACING + PaperRoute.CRACK_BEHIND + 0.05f
        var steps = 0
        while (route.scroll < target && steps < 20000) {
            route.stepAnalyzed(1f / 60f, 0.1f, 0.05f, wave, spec)
            steps++
        }
        assertTrue(route.cracks.none { it.house == house })
    }

    private fun missesFor(seed: Int, peak: Float): Int = drive(seed, peak).misses

    private fun throwsFor(seed: Int, peak: Float): Int = drive(seed, peak).throws

    private fun drive(seed: Int, peak: Float): PaperRoute {
        val route = PaperRoute(seed)
        repeat(7200) { frame ->
            val beat = frame % 180 < 4
            val bass = if (beat) peak else 0.1f
            route.stepAnalyzed(1f / 60f, bass, if (beat) 0.7f else 0.08f, wave, spec)
        }
        return route
    }

    private fun kindName(kind: Int): String = when (kind) {
        PaperRoute.KIND_PARKED -> "parked"
        PaperRoute.KIND_CAR -> "car"
        PaperRoute.KIND_PED -> "ped"
        PaperRoute.KIND_DOG -> "dog"
        else -> "?"
    }
}

private class FrameDump {
    private val body = ByteArrayOutputStream()
    private var frames = 0

    fun add(route: PaperRoute) {
        val u = PaperRoute.Uniforms()
        route.write(u)
        f(u.time); f(u.scroll); f(u.level); f(u.bass)
        u.bike.forEach(::f)
        u.wave.forEach(::f)
        u.spec.forEach(::f)
        u.flight.forEach(::f)
        u.spark.forEach(::f)
        u.kind.forEach(::f)
        u.crack.forEach(::f)
        u.obs.forEach(::f)
        u.obsExt.forEach(::f)
        frames++
    }

    fun write(file: File) {
        file.parentFile?.mkdirs()
        file.outputStream().use { out ->
            out.write(byteArrayOf('P'.code.toByte(), 'R'.code.toByte(), '0'.code.toByte(), '1'.code.toByte()))
            val n = frames
            out.write(n)
            out.write(n ushr 8)
            out.write(n ushr 16)
            out.write(n ushr 24)
            body.writeTo(out)
        }
    }

    private fun f(v: Float) {
        val bits = v.toRawBits()
        body.write(bits)
        body.write(bits ushr 8)
        body.write(bits ushr 16)
        body.write(bits ushr 24)
    }
}
