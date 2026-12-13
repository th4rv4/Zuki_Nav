package com.th4rv4.zukinav.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt

/**
 * The maths behind lean angle, cornering and braking, kept free of Android
 * so it can be tested on its own.
 *
 * Lean comes from how fast the bike turns and how fast it goes:
 * lean = atan(speed × turn rate / g). That holds wherever the phone is
 * (pocket, bag, tank bag, mount), because the turn rate is taken around the
 * real-world vertical, not around the phone.
 */
object MotionMath {
    const val G = 9.81

    /** Below this, speed × turn rate means nothing (U-turns, parking, feet down). */
    const val MIN_LEAN_KMH = 15.0

    /** Anything past this is a glitch, not a lean a road bike can hold. */
    const val MAX_LEAN_DEG = 60.0

    /**
     * Lean in degrees, right positive. [yawRate] is rad/s around the world's
     * vertical, counter-clockwise (a left turn) positive, as Android reports it.
     */
    fun leanDeg(speedMs: Double, yawRate: Double): Double =
        -Math.toDegrees(atan(speedMs * yawRate / G))

    /** Sideways (cornering) pull in g. */
    fun lateralG(speedMs: Double, yawRate: Double): Double = abs(speedMs * yawRate) / G

    /** Turn rate GPS saw between two bearings (degrees, clockwise from north), rad/s counter-clockwise. */
    fun gpsYawRate(bearingFrom: Double, bearingTo: Double, dtS: Double): Double {
        var d = bearingTo - bearingFrom
        while (d > 180) d -= 360
        while (d < -180) d += 360
        return -Math.toRadians(d) / dtS
    }

    fun norm(x: Double, y: Double, z: Double) = sqrt(x * x + y * y + z * z)

    fun degBetween(a: DoubleArray, b: DoubleArray): Double {
        val na = norm(a[0], a[1], a[2]); val nb = norm(b[0], b[1], b[2])
        if (na == 0.0 || nb == 0.0) return 0.0
        val c = ((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (na * nb)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(kotlin.math.acos(c))
    }

    /** One-pole low-pass: how much of a new sample to take after [dtS] with time constant [tauS]. */
    fun alpha(dtS: Double, tauS: Double): Double = dtS / (tauS + dtS)

    const val RAD = PI / 180
}

/**
 * The deepest lean that was held, not a single spike: a value only counts
 * once it lasted [windowMs] without dropping below it (same side throughout).
 */
class SustainedPeak(private val windowMs: Long = 500L) {
    private val samples = ArrayDeque<Pair<Long, Double>>()
    var right = 0.0; private set
    var left = 0.0; private set

    fun add(at: Long, value: Double) {
        samples.addLast(at to value)
        while (samples.isNotEmpty() && at - samples.first().first > windowMs) samples.removeFirst()
        if (samples.size < 2 || at - samples.first().first < windowMs * 0.8) return
        val allRight = samples.all { it.second > 0 }
        val allLeft = samples.all { it.second < 0 }
        if (!allRight && !allLeft) return
        val held = samples.minOf { abs(it.second) }
        if (allRight && held > right) right = held
        if (allLeft && held > left) left = held
    }

    fun clearWindow() = samples.clear()

    /** A new stretch of riding starts from nothing. */
    fun reset() {
        samples.clear(); right = 0.0; left = 0.0
    }
}

/**
 * Learns which way the bike's front is, as seen by the phone, wherever it
 * sits. When GPS says the bike sped up or slowed down, the phone felt a push
 * along that line: adding those pushes up (signed by GPS) points forward.
 */
class ForwardLearner {
    private val sum = DoubleArray(3)
    var samples = 0; private set

    /** [push]: the phone's average acceleration (gravity removed) over a GPS step; [gpsAccel]: m/s² GPS saw. */
    fun add(push: DoubleArray, gpsAccel: Double) {
        if (abs(gpsAccel) < MIN_GPS_ACCEL) return
        for (i in 0..2) sum[i] += push[i] * gpsAccel
        samples++
    }

    val locked: Boolean get() = samples >= LOCK_SAMPLES

    /** Unit vector to the bike's front in the phone's own axes, once locked. */
    fun forward(): DoubleArray? {
        if (!locked) return null
        val n = MotionMath.norm(sum[0], sum[1], sum[2])
        if (n == 0.0) return null
        return doubleArrayOf(sum[0] / n, sum[1] / n, sum[2] / n)
    }

    fun reset() {
        sum.fill(0.0)
        samples = 0
    }

    companion object {
        /** GPS speed changing at least this much (m/s²) is a clear push. */
        const val MIN_GPS_ACCEL = 0.8
        const val LOCK_SAMPLES = 6
    }
}

/**
 * Hard braking and hard acceleration. The phone's push has to stay past the
 * mark for a while, and GPS has to agree the speed really changed: a leg
 * swing, a pothole or a body shift moves the phone but not the bike's speed.
 */
class HardEvents {
    enum class Kind { BRAKING, ACCELERATION }

    data class Event(val kind: Kind, val at: Long, val peakG: Double, val seconds: Double)

    /** A push past the mark that hasn't been checked against GPS yet. */
    data class Candidate(val kind: Kind, val startAt: Long, val endAt: Long, val peakG: Double)

    private var kind: Kind? = null
    private var startAt = 0L
    private var peak = 0.0
    private var lastAt = 0L

    /** Feeds the phone's forward push in g (braking negative); returns a finished candidate, if any. */
    fun add(at: Long, longG: Double): Candidate? {
        lastAt = at
        val now = when {
            longG <= -BRAKE_G -> Kind.BRAKING
            longG >= ACCEL_G -> Kind.ACCELERATION
            else -> null
        }
        val k = kind
        if (k == null) {
            if (now != null) { kind = now; startAt = at; peak = abs(longG) }
            return null
        }
        val stillIn = if (k == Kind.BRAKING) longG <= -BRAKE_G * RELEASE else longG >= ACCEL_G * RELEASE
        if (stillIn) {
            peak = maxOf(peak, abs(longG))
            return null
        }
        kind = null
        if (at - startAt < MIN_MS) return null
        return Candidate(k, startAt, at, peak)
    }

    fun reset() { kind = null }

    companion object {
        const val BRAKE_G = 0.40
        const val ACCEL_G = 0.30
        /** Once started, an event lasts until the push drops below this share of the mark. */
        const val RELEASE = 0.6
        const val MIN_MS = 500L
        /** GPS has to show at least this share of the phone's peak, averaged over the event. */
        const val GPS_AGREE = 0.45

        /** GPS check: [gpsG] is the speed change GPS saw over the event, in g (braking negative). */
        fun confirmed(c: Candidate, gpsG: Double): Boolean = when (c.kind) {
            Kind.BRAKING -> gpsG <= -c.peakG * GPS_AGREE
            Kind.ACCELERATION -> gpsG >= c.peakG * GPS_AGREE
        }

        /** Without a learned forward yet: GPS alone, over one step. */
        fun fromGps(gpsG: Double): Kind? = when {
            gpsG <= -BRAKE_G -> Kind.BRAKING
            gpsG >= ACCEL_G -> Kind.ACCELERATION
            else -> null
        }
    }
}
