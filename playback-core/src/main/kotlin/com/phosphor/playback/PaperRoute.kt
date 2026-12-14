// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Morning Route: a steady scroll, beat-thrown papers, porch hits, and window cracks.
 * The picture is a full-resolution GL shader. This class only advances the world and fills
 * the uniforms that shader reads. Scroll speed does not follow the audio.
 *
 * World X runs across the street (negative on the far sidewalk). World Y runs along the street.
 * The shader subtracts [scroll] from Y. Keep the constants in sync with paper_route.frag.
 *
 * Throws are capped: a gap of [THROW_GAP], at most one paper in flight toward a house, and
 * about one throw per house the rider passes. A cracked house can take one later porch paper.
 * The rider eases sideways around cars, pedestrians, and dogs. Some dogs chase for a moment.
 */
class PaperRoute(seed: Int = 0x12345678) {
    var scroll: Float = 0f
        private set
    var time: Float = 0f
        private set
    var bikeX: Float = SIDEWALK_X
        private set
    var pedalPhase: Float = 0f
        private set
    var wheelPhase: Float = 0f
        private set
    var lean: Float = 0f
        private set

    internal val flights = ArrayList<Flight>(FLIGHTS)
    internal val bursts = ArrayList<Burst>(BURSTS)
    internal val cracks = ArrayList<Crack>(CRACKS)
    internal val obstacles = ArrayList<Obstacle>(24)
    internal var throws: Int = 0
    internal var misses: Int = 0

    private var rng: UInt = seed.toUInt()
    private var worldRng: UInt = seed.toUInt() xor 0xA5A5A5A5u
    private var bassAvg = 0.2f
    private var prevBass = 0.2f
    private var lastBeat = -10f
    private var lastThrow = -10f
    private var bassVis = 0f
    private var levelVis = 0f
    private var specPeak = 0.08f
    private var latVel = 0f
    private var spawnY = 0f
    private var scriptIndex = 0
    private val specVis = FloatArray(SPEC)
    private val waveVis = FloatArray(WAVE)
    private val scratchWave = FloatArray(WAVE)
    private val scratchSpec = FloatArray(SPEC)
    private var bassRaw = 0f
    private var levelRaw = 0f
    private val thrownHouses = HashSet<Int>()
    private val retriedHouses = HashSet<Int>()
    private val uploadIndex = IntArray(OBSTACLES)
    private val uploadKey = FloatArray(OBSTACLES)

    fun step(dt: Float, mono: FloatArray, frames: Int) {
        analyze(mono, frames)
        stepAnalyzed(dt, bassRaw, levelRaw, scratchWave, scratchSpec)
    }

    internal fun stepAnalyzed(dt: Float, bassIn: Float, levelIn: Float, waveIn: FloatArray, specIn: FloatArray) {
        val step = dt.coerceIn(0f, MAX_DT)
        scroll += step * SPEED
        time += step
        smooth(bassIn, levelIn, waveIn, specIn)
        ageFlights(step)
        ageBursts(step)
        dropCracks()
        updateObstacles(step)
        steer(step)
        val speed = sqrt(SPEED * SPEED + latVel * latVel)
        pedalPhase = wrapAngle(pedalPhase + speed * PEDAL_PER_UNIT * step)
        wheelPhase = wrapAngle(wheelPhase + speed * WHEEL_PER_UNIT * step)
        val edge = time - lastBeat > BEAT_GAP &&
            bassIn > max(bassAvg * 1.38f, BEAT_FLOOR) &&
            bassIn > prevBass * 1.12f
        prevBass = bassIn
        bassAvg = bassAvg * 0.985f + bassIn * 0.015f
        if (edge) {
            lastBeat = time
            maybeLaunch(bassIn)
        }
    }

    fun write(out: Uniforms) {
        out.time = time
        out.scroll = scroll
        out.level = levelVis
        out.bass = bassVis
        out.bike[0] = bikeX
        out.bike[1] = pedalPhase
        out.bike[2] = wheelPhase
        out.bike[3] = lean
        waveVis.copyInto(out.wave)
        specVis.copyInto(out.spec)
        for (i in 0 until FLIGHTS) {
            val o = i * 4
            if (i < flights.size) {
                val flight = flights[i]
                out.flight[o] = flight.endX
                out.flight[o + 1] = flight.endY
                out.flight[o + 2] = flight.endZ
                out.flight[o + 3] = flight.age
            } else {
                out.flight[o] = 0f
                out.flight[o + 1] = 0f
                out.flight[o + 2] = 0f
                out.flight[o + 3] = -1f
            }
        }
        for (i in 0 until BURSTS) {
            val o = i * 4
            if (i < bursts.size) {
                val burst = bursts[i]
                out.spark[o] = burst.x
                out.spark[o + 1] = burst.y
                out.spark[o + 2] = burst.z
                out.spark[o + 3] = burst.age
                out.kind[i] = burst.kind.toFloat()
            } else {
                out.spark[o] = 0f
                out.spark[o + 1] = 0f
                out.spark[o + 2] = 0f
                out.spark[o + 3] = -1f
                out.kind[i] = 0f
            }
        }
        for (i in 0 until CRACKS) {
            val o = i * 2
            if (i < cracks.size) {
                out.crack[o] = cracks[i].house.toFloat()
                out.crack[o + 1] = cracks[i].window.toFloat()
            } else {
                out.crack[o] = -999f
                out.crack[o + 1] = 0f
            }
        }
        writeObstacles(out)
    }

    private fun writeObstacles(out: Uniforms) {
        for (s in 0 until OBSTACLES) {
            uploadIndex[s] = -1
            uploadKey[s] = 1e9f
        }
        for (n in obstacles.indices) {
            val dist = abs(obstacles[n].y - scroll)
            if (dist > 8f) continue
            var slot = -1
            for (s in 0 until OBSTACLES) {
                if (dist < uploadKey[s]) {
                    slot = s
                    break
                }
            }
            if (slot < 0) continue
            for (s in OBSTACLES - 1 downTo slot + 1) {
                uploadKey[s] = uploadKey[s - 1]
                uploadIndex[s] = uploadIndex[s - 1]
            }
            uploadKey[slot] = dist
            uploadIndex[slot] = n
        }
        for (s in 0 until OBSTACLES) {
            val o = s * 4
            val n = uploadIndex[s]
            if (n < 0) {
                out.obs[o] = 0f
                out.obs[o + 1] = 0f
                out.obs[o + 2] = -1f
                out.obs[o + 3] = 0f
                out.obsExt[o] = 0f
                out.obsExt[o + 1] = 0f
                out.obsExt[o + 2] = 0f
                out.obsExt[o + 3] = 0f
                continue
            }
            val ob = obstacles[n]
            out.obs[o] = ob.x
            out.obs[o + 1] = ob.y
            out.obs[o + 2] = ob.kind.toFloat()
            out.obs[o + 3] = ob.hue
            out.obsExt[o] = ob.halfX
            out.obsExt[o + 1] = ob.halfY
            out.obsExt[o + 2] = ob.phase
            out.obsExt[o + 3] = when (ob.kind) {
                KIND_DOG -> if (ob.chase > 0.05f) ob.chase else ob.vy
                else -> ob.vy
            }
        }
    }

    private fun analyze(mono: FloatArray, frames: Int) {
        val n = frames.coerceIn(0, mono.size)
        if (n <= 0) {
            scratchWave.fill(0f)
            scratchSpec.fill(0f)
            bassRaw = 0f
            levelRaw = 0f
            return
        }
        val last = n - 1
        for (i in 0 until WAVE) {
            val idx = (i.toLong() * last / (WAVE - 1)).toInt()
            scratchWave[i] = mono[idx].coerceIn(-1f, 1f)
        }
        val nUse = n.coerceAtMost(256)
        var acc = 0.0
        for (i in 0 until nUse) {
            val s = mono[i].toDouble()
            acc += s * s
        }
        val rms = sqrt(acc / nUse).toFloat()
        bassRaw = (rms * 2.4f).coerceIn(0f, 1.5f)
        levelRaw = (rms * 1.8f).coerceIn(0f, 1f)
        for (b in 0 until SPEC) {
            val hz = 55.0 * Math.pow(2.0, b * 0.40)
            val w = 2.0 * PI * hz / SAMPLE_RATE
            val coeff = 2.0 * cos(w)
            var s1 = 0.0
            var s2 = 0.0
            for (i in 0 until nUse) {
                val s0 = mono[i] + coeff * s1 - s2
                s2 = s1
                s1 = s0
            }
            val power = s1 * s1 + s2 * s2 - coeff * s1 * s2
            val mag = sqrt(power.coerceAtLeast(0.0)) * 2.0 / nUse
            scratchSpec[b] = mag.toFloat().coerceIn(0f, 1.5f)
        }
    }

    private fun smooth(bassIn: Float, levelIn: Float, waveIn: FloatArray, specIn: FloatArray) {
        bassVis += (bassIn.coerceIn(0f, 1.5f) - bassVis) * 0.35f
        levelVis += (levelIn.coerceIn(0f, 1f) - levelVis) * 0.28f
        val waveN = min(WAVE, waveIn.size)
        for (i in 0 until WAVE) {
            val sample = if (i < waveN) waveIn[i] else 0f
            waveVis[i] += (sample.coerceIn(-1f, 1f) - waveVis[i]) * 0.62f
        }
        var peak = 0f
        val specN = min(SPEC, specIn.size)
        for (i in 0 until specN) peak = max(peak, specIn[i])
        specPeak = max(specPeak * 0.992f, peak)
        val div = specPeak.coerceAtLeast(0.05f)
        for (i in 0 until SPEC) {
            val sample = if (i < specN) specIn[i] else 0f
            val target = (sample / div).coerceIn(0f, 1f)
            specVis[i] += (target - specVis[i]) * 0.42f
        }
    }

    private fun ageFlights(step: Float) {
        var i = 0
        while (i < flights.size) {
            val flight = flights[i]
            flight.age += step
            if (flight.age >= flight.dur) {
                land(flight)
                flights.removeAt(i)
            } else {
                i++
            }
        }
    }

    private fun ageBursts(step: Float) {
        var i = 0
        while (i < bursts.size) {
            val burst = bursts[i]
            burst.age += step
            if (burst.age > BURST_LIFE) bursts.removeAt(i) else i++
        }
    }

    private fun dropCracks() {
        var i = 0
        while (i < cracks.size) {
            if (cracks[i].house * SPACING < scroll - CRACK_BEHIND) cracks.removeAt(i) else i++
        }
        val keep = floor((scroll - 4f) / SPACING).toInt()
        if (keep > 0) {
            thrownHouses.removeAll { it < keep }
            retriedHouses.removeAll { it < keep }
        }
    }

    private fun maybeLaunch(bassIn: Float) {
        if (time - lastThrow < THROW_GAP) return
        val house = targetHouse(scroll)
        if (house !in thrownHouses && flights.none { it.house == house }) {
            val cracked = cracks.any { it.house == house }
            val miss = !cracked && rand() < missChance(bassIn)
            spawnFlight(house, miss)
            thrownHouses.add(house)
            return
        }
        val retry = retryHouse(house)
        if (retry < 0 || flights.any { it.house == retry }) return
        spawnFlight(retry, miss = false)
        retriedHouses.add(retry)
    }

    /** A smashed house still ahead of the rider can take one porch paper, and nothing else. */
    private fun retryHouse(preferred: Int): Int {
        if (canRetry(preferred)) return preferred
        val prev = preferred - 1
        return if (canRetry(prev)) prev else -1
    }

    private fun canRetry(house: Int): Boolean {
        if (house <= 0 || house in retriedHouses || house !in thrownHouses) return false
        if (cracks.none { it.house == house }) return false
        return house * SPACING - scroll > 0.40f
    }

    private fun spawnFlight(house: Int, miss: Boolean) {
        lastThrow = time
        val (x, y, z) = if (miss) windowPos(house) else porchPos(house)
        throws++
        if (miss) misses++
        flights.add(Flight(x, y, z, 0f, FLIGHT_DUR, miss, house))
        while (flights.size > FLIGHTS) flights.removeAt(0)
    }

    private fun land(flight: Flight) {
        val kind = if (flight.miss) 1 else 0
        bursts.add(Burst(flight.endX, flight.endY, flight.endZ, 0f, kind))
        while (bursts.size > BURSTS) bursts.removeAt(0)
        if (flight.miss && cracks.none { it.house == flight.house }) {
            cracks.add(Crack(flight.house, SMASH_WINDOW))
            while (cracks.size > CRACKS) cracks.removeAt(0)
        }
    }

    private fun updateObstacles(step: Float) {
        spawnAhead()
        val bikeY = scroll
        for (ob in obstacles) {
            if (ob.kind == KIND_DOG && ob.chaser) updateDog(ob, step, bikeY)
            else {
                ob.x += ob.vx * step
                ob.y += ob.vy * step
            }
            val rate = when (ob.kind) {
                KIND_DOG -> if (ob.chase > 0f) 13f else 7f
                KIND_PED -> 5.6f
                KIND_CAR -> 9f
                else -> 0f
            }
            ob.phase += step * rate
        }
        obstacles.removeAll { it.y < scroll - DESPAWN_BEHIND || it.y > scroll + 10.5f }
    }

    private fun updateDog(ob: Obstacle, step: Float, bikeY: Float) {
        val dx = bikeX - ob.x
        val dy = bikeY - ob.y
        val dist = sqrt(dx * dx + dy * dy)
        if (ob.chase <= 0f && ob.chaseCool <= 0f && dist < 1.20f && dy > -0.40f && dy < 1.55f) {
            ob.chase = 1.10f
        }
        if (ob.chase > 0f) {
            ob.chase -= step
            if (ob.chase <= 0f) ob.chaseCool = 1.5f
            val sp = 0.78f
            val side = if (ob.spawnX <= bikeX) -1f else 1f
            val aimX = bikeX + side * 0.42f
            val aimY = bikeY - 0.10f
            val adx = aimX - ob.x
            val ady = aimY - ob.y
            val ad = sqrt(adx * adx + ady * ady).coerceAtLeast(0.001f)
            ob.vx = adx / ad * sp
            ob.vy = ady / ad * sp
        } else {
            if (ob.chaseCool > 0f) ob.chaseCool -= step
            relaxDog(ob, step)
        }
        ob.x += ob.vx * step
        ob.y += ob.vy * step
    }

    private fun relaxDog(ob: Obstacle, step: Float) {
        val blend = (step * 4f).coerceIn(0f, 1f)
        ob.vx += (0f - ob.vx) * blend
        ob.vy += (ob.baseVy - ob.vy) * blend
    }

    private fun spawnAhead() {
        while (true) {
            if (scriptIndex < SCRIPT.size) {
                val placed = SCRIPT[scriptIndex]
                if (placed.y > scroll + SPAWN_AHEAD) return
                addObstacle(placed.kind, placed.x, placed.y, placed.vy, placed.chaser, placed.hue)
                scriptIndex++
                spawnY = placed.y
                continue
            }
            val gap = 1.70f + worldRand() * 0.75f
            val next = spawnY + gap
            if (next > scroll + SPAWN_AHEAD) return
            spawnY = next
            val roll = worldRand()
            when {
                roll < 0.30f -> addObstacle(KIND_PARKED, -0.16f + (worldRand() - 0.5f) * 0.08f, spawnY, 0f, false, worldRand())
                roll < 0.52f -> {
                    val lane = if (worldRand() < 0.5f) 0.34f else 0.56f
                    val vy = if (worldRand() < 0.40f) -0.46f else 0.30f
                    addObstacle(KIND_CAR, lane, spawnY, vy, false, worldRand())
                }
                roll < 0.76f -> {
                    val vy = if (worldRand() < 0.45f) -0.06f else 0.13f
                    addObstacle(KIND_PED, SIDEWALK_X + (worldRand() - 0.5f) * 0.10f, spawnY, vy, false, worldRand())
                }
                else -> addObstacle(
                    KIND_DOG,
                    SIDEWALK_X + (worldRand() - 0.35f) * 0.16f,
                    spawnY,
                    0.07f,
                    worldRand() < 0.62f,
                    worldRand(),
                )
            }
        }
    }

    private fun addObstacle(kind: Int, x: Float, y: Float, vy: Float, chaser: Boolean, hue: Float) {
        val (hx, hy) = when (kind) {
            KIND_PARKED -> 0.16f to 0.34f
            KIND_CAR -> 0.16f to 0.36f
            KIND_PED -> 0.09f to 0.08f
            else -> 0.12f to 0.13f
        }
        obstacles.add(
            Obstacle(
                kind = kind,
                x = x,
                y = y,
                vx = 0f,
                vy = vy,
                phase = hue * 6.2f,
                hue = hue,
                chaser = chaser,
                chase = 0f,
                chaseCool = 0f,
                halfX = hx,
                halfY = hy,
                spawnX = x,
                baseVy = vy,
            ),
        )
    }

    private fun steer(step: Float) {
        val bikeY = scroll
        blocksFor(bikeY)
        var keep = if (blockN > 0) 1 else 0
        while (keep < blockN && blockT[keep] < blockT[0] + 0.38f) keep++
        val target = nearestFree(SIDEWALK_X, keep)
        val omega = 9.4f
        val zeta = 1.06f
        val accel = omega * omega * (target - bikeX) - 2f * zeta * omega * latVel
        latVel = (latVel + accel * step).coerceIn(-LAT_MAX, LAT_MAX)
        bikeX = (bikeX + latVel * step).coerceIn(X_MIN, X_MAX)
        resolve(bikeY)
        val aim = (latVel / LAT_MAX).coerceIn(-1f, 1f)
        val blend = (step * 8f).coerceIn(0f, 1f)
        lean += (aim - lean) * blend
    }

    private fun nearestFree(preferred: Float, n: Int): Float {
        if (n <= 0) return preferred.coerceIn(X_MIN, X_MAX)
        for (i in 0 until n) {
            freeLo[i] = blockLo[i]
            freeHi[i] = blockHi[i]
        }
        for (i in 1 until n) {
            val lo = freeLo[i]
            val hi = freeHi[i]
            var j = i
            while (j > 0 && freeLo[j - 1] > lo) {
                freeLo[j] = freeLo[j - 1]
                freeHi[j] = freeHi[j - 1]
                j--
            }
            freeLo[j] = lo
            freeHi[j] = hi
        }
        var w = 0
        for (i in 0 until n) {
            if (w == 0 || freeLo[i] > freeHi[w - 1]) {
                freeLo[w] = freeLo[i]
                freeHi[w] = freeHi[i]
                w++
            } else if (freeHi[i] > freeHi[w - 1]) {
                freeHi[w - 1] = freeHi[i]
            }
        }
        var spot = preferred.coerceIn(X_MIN, X_MAX)
        for (i in 0 until w) {
            if (spot <= freeLo[i] || spot >= freeHi[i]) continue
            val left = freeLo[i]
            val right = freeHi[i]
            val sidewalkBlocked = SIDEWALK_X > left && SIDEWALK_X < right
            if (sidewalkBlocked) {
                val intoStreet = (right + 0.18f).coerceAtMost(X_MAX)
                spot = when {
                    !inside(intoStreet, w) -> intoStreet
                    right <= X_MAX && !inside(right, w) -> right
                    left >= X_MIN && !inside(left, w) -> left
                    else -> right.coerceIn(X_MIN, X_MAX)
                }
            } else {
                val leftOk = left >= X_MIN && !inside(left, w)
                val rightOk = right <= X_MAX && !inside(right, w)
                spot = when {
                    leftOk && rightOk -> if (abs(left - SIDEWALK_X) <= abs(right - SIDEWALK_X)) left else right
                    leftOk -> left
                    rightOk -> right
                    else -> right.coerceIn(X_MIN, X_MAX)
                }
            }
        }
        return spot.coerceIn(X_MIN, X_MAX)
    }

    private fun inside(x: Float, n: Int): Boolean {
        for (i in 0 until n) {
            if (x > freeLo[i] && x < freeHi[i]) return true
        }
        return false
    }

    private fun blocksFor(bikeY: Float) {
        var n = 0
        for (ob in obstacles) {
            val rel = ob.y - bikeY
            val reach = ob.halfY + BIKE_HALF_Y
            val front = rel - reach
            val closing = SPEED - ob.vy
            val tHit = when {
                front <= 0f && rel > -reach -> 0f
                closing > 0.05f && front > 0f -> front / closing
                else -> 99f
            }
            if (tHit > LOOK_AHEAD) continue
            if (n >= MAX_BLOCKS) break
            val pad = BIKE_HALF_X + CLEARANCE
            blockT[n] = tHit
            blockLo[n] = ob.x - ob.halfX - pad
            blockHi[n] = ob.x + ob.halfX + pad
            blockSide[n] = if (ob.x < 0.10f) 1 else 0
            n++
        }
        for (i in 1 until n) {
            val t = blockT[i]
            val lo = blockLo[i]
            val hi = blockHi[i]
            val side = blockSide[i]
            var j = i
            while (j > 0 && blockT[j - 1] > t) {
                blockT[j] = blockT[j - 1]
                blockLo[j] = blockLo[j - 1]
                blockHi[j] = blockHi[j - 1]
                blockSide[j] = blockSide[j - 1]
                j--
            }
            blockT[j] = t
            blockLo[j] = lo
            blockHi[j] = hi
            blockSide[j] = side
        }
        blockN = n
    }

    private fun resolve(bikeY: Float) {
        var n = 0
        for (ob in obstacles) {
            val reachY = ob.halfY + BIKE_HALF_Y
            if (abs(ob.y - bikeY) >= reachY) continue
            if (n >= MAX_BLOCKS) break
            blockLo[n] = ob.x - ob.halfX - BIKE_HALF_X
            blockHi[n] = ob.x + ob.halfX + BIKE_HALF_X
            n++
        }
        if (n == 0) return
        val free = nearestFree(bikeX, n)
        if (free != bikeX) {
            bikeX = free
            latVel *= 0.2f
        }
    }

    private fun rand(): Float {
        rng = rng * 1664525u + 1013904223u
        return ((rng shr 8) and 0xFFFFFFu).toFloat() / 16777216f
    }

    private fun worldRand(): Float {
        worldRng = worldRng * 1664525u + 1013904223u
        return ((worldRng shr 8) and 0xFFFFFFu).toFloat() / 16777216f
    }

    internal class Obstacle(
        val kind: Int,
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var phase: Float,
        val hue: Float,
        val chaser: Boolean,
        var chase: Float,
        var chaseCool: Float,
        val halfX: Float,
        val halfY: Float,
        val spawnX: Float,
        val baseVy: Float,
    )

    internal data class Flight(
        val endX: Float,
        val endY: Float,
        val endZ: Float,
        var age: Float,
        val dur: Float,
        val miss: Boolean,
        val house: Int,
    )

    internal data class Burst(
        val x: Float,
        val y: Float,
        val z: Float,
        var age: Float,
        val kind: Int,
    )

    internal data class Crack(val house: Int, val window: Int)

    class Uniforms {
        var time = 0f
        var scroll = 0f
        var level = 0f
        var bass = 0f
        val bike = FloatArray(4)
        val wave = FloatArray(WAVE)
        val spec = FloatArray(SPEC)
        val flight = FloatArray(FLIGHTS * 4)
        val spark = FloatArray(BURSTS * 4)
        val kind = FloatArray(BURSTS)
        val crack = FloatArray(CRACKS * 2)
        val obs = FloatArray(OBSTACLES * 4)
        val obsExt = FloatArray(OBSTACLES * 4)
    }

    private var blockN = 0
    private val blockT = FloatArray(MAX_BLOCKS)
    private val blockLo = FloatArray(MAX_BLOCKS)
    private val blockHi = FloatArray(MAX_BLOCKS)
    private val blockSide = IntArray(MAX_BLOCKS)
    private val freeLo = FloatArray(MAX_BLOCKS)
    private val freeHi = FloatArray(MAX_BLOCKS)

    companion object {
        const val SPEED = 0.95f
        const val SPACING = 1.50f
        const val FAR_FACE = -0.62f
        const val NEAR_FACE = 1.02f
        const val DEPTH = 0.82f
        const val HOUSE_LEN = 0.92f
        const val WALL = 0.58f
        const val PEAK = 0.30f
        const val BIKE_X = -0.24f
        const val SIDEWALK_X = BIKE_X
        const val FLIGHT_DUR = 0.72f
        const val BURST_LIFE = 0.58f
        const val CRACK_BEHIND = 1.35f
        const val BEAT_GAP = 0.32f
        const val THROW_GAP = 0.72f
        const val BEAT_FLOOR = 0.42f
        const val MAX_DT = 0.05f
        const val FLIGHTS = 4
        const val BURSTS = 6
        const val CRACKS = 6
        const val WAVE = 32
        const val SPEC = 16
        const val SMASH_WINDOW = 1
        const val SAMPLE_RATE = 44100.0
        const val WIN_V0 = 0.56f
        const val WIN_V1 = 0.80f
        const val WIN_Z0 = 0.52f
        const val WIN_Z1 = 0.88f
        const val OBSTACLES = 12
        const val KIND_PARKED = 0
        const val KIND_CAR = 1
        const val KIND_PED = 2
        const val KIND_DOG = 3
        const val BIKE_HALF_X = 0.11f
        const val BIKE_HALF_Y = 0.18f
        const val CLEARANCE = 0.05f
        const val LOOK_AHEAD = 0.95f
        const val LAT_MAX = 1.35f
        const val X_MIN = -0.48f
        const val X_MAX = 0.70f
        const val PEDAL_PER_UNIT = 13.4f
        const val WHEEL_PER_UNIT = 22.5f
        const val SPAWN_AHEAD = 7.4f
        const val DESPAWN_BEHIND = 2.3f
        private const val MAX_BLOCKS = 16

        private data class Scripted(
            val y: Float,
            val kind: Int,
            val x: Float,
            val vy: Float,
            val chaser: Boolean,
            val hue: Float,
        )

        private val SCRIPT = arrayOf(
            Scripted(1.15f, KIND_PED, -0.22f, 0.12f, false, 0.12f),
            Scripted(2.75f, KIND_PARKED, -0.10f, 0f, false, 0.62f),
            Scripted(4.45f, KIND_DOG, -0.34f, 0.05f, true, 0.10f),
            Scripted(6.15f, KIND_CAR, 0.36f, 0.30f, false, 0.78f),
            Scripted(7.70f, KIND_PED, -0.16f, -0.05f, false, 0.42f),
            Scripted(9.30f, KIND_PARKED, -0.12f, 0f, false, 0.28f),
            Scripted(10.95f, KIND_DOG, -0.20f, 0.04f, true, 0.84f),
            Scripted(12.55f, KIND_CAR, 0.54f, -0.48f, false, 0.20f),
        )

        internal fun missChance(bass: Float): Float {
            val t = ((bass - 0.40f) / 0.75f).coerceIn(0f, 1f)
            return 0.08f + 0.74f * t
        }

        internal fun targetHouse(scroll: Float): Int {
            return floor((scroll + 0.70f) / SPACING).toInt() + 1
        }

        internal fun porchPos(house: Int): Triple<Float, Float, Float> {
            val y0 = house * SPACING
            return Triple(NEAR_FACE - 0.30f, y0 + 0.50f * HOUSE_LEN, 0.08f)
        }

        internal fun windowPos(house: Int): Triple<Float, Float, Float> {
            val y0 = house * SPACING
            val y = y0 + (WIN_V0 + WIN_V1) * 0.5f * HOUSE_LEN
            val z = (WIN_Z0 + WIN_Z1) * 0.5f * WALL
            return Triple(NEAR_FACE - 0.02f, y, z)
        }

        private fun wrapAngle(angle: Float): Float {
            val cycle = (PI * 32.0).toFloat()
            return if (angle > cycle) angle - cycle else angle
        }
    }
}
