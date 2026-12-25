package com.th4rv4.zukinav.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The phone's push told in the bike's own directions: along the road and sideways.
 *
 * The motion sensors already hold a level frame that stays put while the bike
 * turns in it, but which way that frame points is anyone's guess. GPS knows
 * which way the bike is heading, how its speed changes and how fast it turns,
 * so it knows what push the bike must have felt, and comparing that with the
 * push the phone did feel gives the angle between the two. Every corner
 * teaches it as well as every start and stop, and it doesn't care how the
 * phone sits, so a phone that shifts in the pocket changes nothing.
 *
 * GPS speed and heading arrive about [LAG_MS] late, so all of this looks at
 * the push a moment before each fix.
 */
class PushFrame {
    /** One reading: [x], [y] the smoothed level push (m/s²) and [yaw] the turning added up so far (rad). */
    private class Sample(val at: Long, val x: Double, val y: Double, val rawX: Double, val rawY: Double, val yaw: Double)
    /** A fix, at the moment it was true of the bike. [heading] is rad, counter-clockwise, not wrapped. */
    private class Fix(val at: Long, val speed: Double, val speedAcc: Double, val heading: Double?)

    private val samples = ArrayDeque<Sample>()
    private val fixes = ArrayDeque<Fix>()
    private var sx = 0.0
    private var sy = 0.0
    private var lastAt = 0L
    private var yaw = 0.0

    // The angle, as a running sum of "push felt" against "push expected".
    private var re = 0.0
    private var im = 0.0
    private var weight = 0.0
    private var taughtAt = 0L

    val ready: Boolean get() = weight >= MIN_WEIGHT && (re != 0.0 || im != 0.0)

    /** How much has been learned, for the raw file. */
    val learned: Int get() = weight.toInt()

    fun reset() {
        samples.clear(); fixes.clear(); sx = 0.0; sy = 0.0; lastAt = 0; yaw = 0.0; forget()
    }

    /** The sensors paused: their frame may point somewhere else now. */
    fun forget() { re = 0.0; im = 0.0; weight = 0.0; taughtAt = 0 }

    /** The bike turned by [rad] (counter-clockwise positive). */
    fun turned(rad: Double) { yaw += rad }

    /** One push reading, level part only, in the sensors' own frame (m/s²). */
    fun push(at: Long, x: Double, y: Double) {
        val dt = if (lastAt == 0L) 0.02 else ((at - lastAt) / 1000.0).coerceIn(0.001, 0.5)
        lastAt = at
        val k = MotionMath.alpha(dt, SMOOTH_S)
        sx += k * (x - sx); sy += k * (y - sy)
        samples.addLast(Sample(at, sx, sy, x, y, yaw))
        while (samples.isNotEmpty() && at - samples.first().at > KEEP_MS) samples.removeFirst()
    }

    /** A GPS fix that has just arrived. [bearingDeg] is clockwise from north. */
    fun fix(arrivedAt: Long, speed: Double, speedAcc: Double, bearingDeg: Double?) {
        val prev = fixes.lastOrNull()
        val usable = bearingDeg != null && speed >= MIN_HEADING_MS && speedAcc <= HEADING_SPEED_ACC
        val heading = if (!usable) null else {
            val h = -Math.toRadians(bearingDeg!!)
            val near = fixes.lastOrNull { it.heading != null }?.heading
            if (near == null) h else near + wrap(h - near)
        }
        val now = Fix(arrivedAt - LAG_MS, speed, speedAcc, heading)
        fixes.addLast(now)
        while (fixes.size > 2 && now.at - fixes.first().at > KEEP_MS + 5_000) fixes.removeFirst()
        if (prev != null) teach(prev, now)
    }

    private fun teach(a: Fix, b: Fix) {
        val dt = (b.at - a.at) / 1000.0
        val ha = a.heading ?: return
        val hb = b.heading ?: return
        if (dt < 0.5 || dt > 1.6) return
        val v = (a.speed + b.speed) / 2
        if (v < MIN_TEACH_MS) return
        var x = 0.0; var y = 0.0; var n = 0
        for (s in samples) if (s.at >= a.at && s.at < b.at) { x += s.rawX; y += s.rawY; n++ }
        if (n < 10) return
        x /= n; y /= n
        // What the bike must have felt: along the road, and to its left.
        val along = (b.speed - a.speed) / dt
        val left = v * (hb - ha) / dt
        val h = (ha + hb) / 2
        val ex = along * cos(h) - left * sin(h)
        val ey = along * sin(h) + left * cos(h)
        if (taughtAt != 0L) {
            val keep = exp(-(b.at - taughtAt) / 1000.0 / FORGET_S)
            re *= keep; im *= keep; weight *= keep
        }
        taughtAt = b.at
        // A fix less sure of its speed teaches less.
        val trust = min(1.0, SURE_SPEED_ACC / max(a.speedAcc, b.speedAcc).coerceAtLeast(0.1)).let { it * it }
        re += trust * (x * ex + y * ey)
        im += trust * (y * ex - x * ey)
        weight += trust * (ex * ex + ey * ey)
    }

    /** Which way the bike pointed at [at] in the sensors' frame, or null when GPS hasn't said yet. */
    private fun forwardAt(at: Long, yawThen: Double): Double? {
        if (!ready) return null
        var before: Fix? = null
        var after: Fix? = null
        for (f in fixes) {
            if (f.heading == null) continue
            if (f.at <= at) before = f else { after = f; break }
        }
        val h = when {
            before != null && after != null ->
                before.heading!! + (after.heading!! - before.heading) * (at - before.at) / (after.at - before.at).toDouble()
            // Since the last fix the gyro says how far it has turned.
            before != null -> before.heading!! + (yawThen - yawAt(before.at))
            after != null -> after.heading!!
            else -> return null
        }
        return h + atan2(im, re)
    }

    private fun yawAt(at: Long): Double {
        for (i in samples.indices.reversed()) if (samples[i].at <= at) return samples[i].yaw
        return samples.firstOrNull()?.yaw ?: yaw
    }

    /** The newest reading's unsmoothed push along the road (m/s²), or null when forward isn't known. */
    fun alongNow(): Double? {
        val s = samples.lastOrNull() ?: return null
        val f = forwardAt(s.at, s.yaw) ?: return null
        return s.rawX * cos(f) + s.rawY * sin(f)
    }

    /** Every reading after [from] up to [to]: its time and the smoothed push along the road in g (braking negative). */
    fun alongBetween(from: Long, to: Long): List<Pair<Long, Double>> {
        val out = ArrayList<Pair<Long, Double>>()
        for (s in samples) {
            if (s.at <= from || s.at > to) continue
            val f = forwardAt(s.at, s.yaw) ?: continue
            out += s.at to (s.x * cos(f) + s.y * sin(f)) / MotionMath.G
        }
        return out
    }

    /** The hardest level push in any direction that lasted 0.5 s between [from] and [to], in g. */
    fun heldPush(from: Long, to: Long): Double {
        val window = ArrayDeque<Pair<Long, Double>>()
        var best = 0.0
        for (s in samples) {
            if (s.at < from || s.at > to) continue
            window.addLast(s.at to hypot(s.x, s.y) / MotionMath.G)
            while (s.at - window.first().first > 500) window.removeFirst()
            if (s.at - window.first().first >= 400) best = maxOf(best, window.minOf { it.second })
        }
        return best
    }

    /**
     * The lean at [at] once the push has had its say. [leanDeg] is what speed and
     * turning give, right positive. Twisting in the seat turns the phone but
     * doesn't push it sideways, so a deep lean the push doesn't back comes down.
     */
    fun checkedLean(at: Long, leanDeg: Double): Double {
        val s = sampleAt(at) ?: return leanDeg
        val f = forwardAt(s.at, s.yaw)
        if (f == null) {
            // Forward not known yet: the whole level push is the most the sideways part can be.
            val most = Math.toDegrees(atan(hypot(s.x, s.y) / MotionMath.G)) / SIDE_SHARE + 2.0
            return leanDeg.coerceIn(-most, most)
        }
        val left = -s.x * sin(f) + s.y * cos(f)
        val side = -Math.toDegrees(atan(left / MotionMath.G)) / SIDE_SHARE
        return (leanDeg + side) / 2
    }

    private fun sampleAt(at: Long): Sample? {
        for (i in samples.indices.reversed()) if (samples[i].at <= at) return samples[i].takeIf { at - it.at < 200 }
        return null
    }

    /** The newest moment both the push and the heading are known for. */
    val knownUntil: Long get() = fixes.lastOrNull()?.at ?: 0L

    /**
     * What GPS says the speed (m/s) was before and after a push from [start] to
     * [end]. GPS smooths a sharp change over a second or so, so for braking this
     * takes the highest just before and the lowest just after. Null when there is
     * no fix close enough on either side.
     */
    fun speedsAround(braking: Boolean, start: Long, end: Long): SpeedChange? {
        val before = fixes.filter { it.at >= start - 1_300 && it.at <= start + 300 }
        val after = fixes.filter { it.at >= end - 300 && it.at <= end + 1_300 }
        if (before.isEmpty() || after.isEmpty()) return null
        val from = if (braking) before.maxBy { it.speed } else before.minBy { it.speed }
        val to = if (braking) after.minBy { it.speed } else after.maxBy { it.speed }
        return SpeedChange(from.speed, to.speed, max(from.speedAcc, to.speedAcc))
    }

    data class SpeedChange(val fromMs: Double, val toMs: Double, val speedAcc: Double)

    companion object {
        /** How late GPS speed and heading are (measured over 22 test recordings). */
        const val LAG_MS = 350L
        const val SMOOTH_S = 0.25
        /** How long readings are kept, for events that are settled later. */
        const val KEEP_MS = 16_000L
        /** What was learned fades over about this long, so gyro drift can't build up. */
        const val FORGET_S = 60.0
        /** Enough clear pushes (m/s² squared, added up) before the angle is trusted. */
        const val MIN_WEIGHT = 10.0
        const val MIN_TEACH_MS = 3.0
        /** Slower than this GPS heading is noise. */
        const val MIN_HEADING_MS = 2.5
        const val HEADING_SPEED_ACC = 3.0
        /** Fixes this sure of their speed (m/s) teach in full. */
        const val SURE_SPEED_ACC = 1.5
        /** The sideways push reads this share of the real one: in a long corner some of it is taken for gravity. */
        const val SIDE_SHARE = 0.82

        private fun wrap(a: Double): Double {
            var d = a
            while (d > PI) d -= 2 * PI
            while (d < -PI) d += 2 * PI
            return d
        }
    }
}

/**
 * Hard braking and hard acceleration. The push along the road has to stay past
 * the mark for a moment (or, for braking, just under it for longer), and the speed has to really change: a pothole or
 * a leg swing pushes the phone but takes no speed off the bike.
 */
class HardEvents {
    enum class Kind { BRAKING, ACCELERATION }

    /** A push past the mark that hasn't been checked against the speed yet. */
    data class Candidate(
        val kind: Kind, val startAt: Long, val endAt: Long, val peakG: Double,
        /** How much speed (m/s) the push adds up to from squeeze to release, always positive. */
        val changeMs: Double,
    )

    private var side = 0          // -1 slowing, 1 speeding up, 0 neither
    private var startAt = 0L
    private var lastAt = 0L
    private var peak = 0.0
    private var change = 0.0
    private var overSince = 0L
    private var held = false
    private var longMs = 0.0

    /** Feeds the push along the road in g (braking negative); returns a finished candidate, if any. */
    fun add(at: Long, longG: Double): Candidate? {
        val dtS = ((at - lastAt) / 1000.0).coerceIn(0.0, 0.5)
        val now = when {
            longG <= -BRAKE_G * RELEASE -> -1
            longG >= ACCEL_G * RELEASE -> 1
            else -> 0
        }
        var done: Candidate? = null
        if (now != side) {
            if (side != 0 && held) done = Candidate(if (side < 0) Kind.BRAKING else Kind.ACCELERATION, startAt, lastAt, peak, change)
            side = now; startAt = at; peak = 0.0; change = 0.0; overSince = 0; held = false; longMs = 0.0
        }
        lastAt = at
        if (now == 0) return done
        val g = abs(longG)
        peak = maxOf(peak, g)
        change += g * MotionMath.G * dtS
        if (g >= if (now < 0) BRAKE_G else ACCEL_G) overSince = if (overSince == 0L) at else overSince
        // Dipping under the mark for a moment is fine as long as the push isn't let go.
        if (overSince != 0L && at - overSince >= MIN_MS) held = true
        // A long firm squeeze is hard braking too, even if it stays just under the mark.
        if (now < 0 && g >= LONG_BRAKE_G) longMs += dtS * 1000
        if (longMs >= LONG_BRAKE_MS) held = true
        return done
    }

    fun reset() { side = 0; held = false; overSince = 0; longMs = 0.0 }

    companion object {
        const val BRAKE_G = 0.40
        const val ACCEL_G = 0.30
        /** Braking a little softer than [BRAKE_G] counts once it has been held this long, e.g. 80 to 20 km/h in one go. */
        const val LONG_BRAKE_G = 0.34
        const val LONG_BRAKE_MS = 1_500.0
        /** A push lasts from, and until, this share of the mark. */
        const val RELEASE = 0.6
        /** Short, because the speed check is what weeds out bumps: a brake for a pothole can be this quick. */
        const val MIN_MS = 300L
        /** The speed has to change by at least this share of what the push adds up to. */
        const val SPEED_AGREE = 0.6
        /** Pushes worth less speed than this (m/s, about 7 km/h) are nudges. */
        const val MIN_CHANGE_MS = 2.0
        /** Slower than this (m/s) before and after, it's the phone being handled at a stop. */
        const val MIN_MOVING_MS = 2.5

        /** Did the speed go from [fromMs] to [toMs] the way the push says? */
        fun speedAgrees(c: Candidate, fromMs: Double, toMs: Double): Boolean {
            if (c.changeMs < MIN_CHANGE_MS || maxOf(fromMs, toMs) < MIN_MOVING_MS) return false
            val changed = if (c.kind == Kind.BRAKING) fromMs - toMs else toMs - fromMs
            return changed >= c.changeMs * SPEED_AGREE
        }

        /**
         * The seconds to show beside a speed change: [pushS], how long the push was felt, but
         * never less than the change needs at [peakG], in half seconds. GPS shows a sharp change
         * spread out wider than the push, so the push alone can be too short for it.
         */
        fun secondsFor(pushS: Double, fromKmh: Int, toKmh: Int, peakG: Double): Double {
            if (peakG <= 0) return pushS
            val least = abs(toKmh - fromKmh) / 3.6 / (peakG * MotionMath.G)
            return if (pushS >= least) pushS else ceil(least * 2) / 2
        }
    }
}
