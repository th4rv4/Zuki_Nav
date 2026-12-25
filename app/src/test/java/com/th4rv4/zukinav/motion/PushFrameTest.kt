package com.th4rv4.zukinav.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class PushFrameTest {

    /**
     * A made-up ride: the sensors' frame is [offset] rad off, and the bike follows
     * [accel] (m/s²) and [turn] (rad/s, left positive). GPS reports what was true
     * [PushFrame.LAG_MS] ago, once a second.
     */
    private fun ride(
        offset: Double, seconds: Int, speed0: Double = 12.0,
        bump: (Double) -> Double = { 0.0 }, turn: (Double) -> Double = { 0.0 }, accel: (Double) -> Double,
    ): PushFrame {
        val f = PushFrame()
        var v = speed0; var h = 0.3
        val past = ArrayDeque<Triple<Long, Double, Double>>()
        for (at in 20L..seconds * 1000L step 20) {
            val t = at / 1000.0
            val a = accel(t); val w = turn(t)
            v = (v + a * 0.02).coerceAtLeast(0.0); h += w * 0.02
            past.addLast(Triple(at, v, h))
            f.turned(w * 0.02)
            val along = a + bump(t); val left = v * w
            val d = h + offset
            f.push(at, along * cos(d) - left * sin(d), along * sin(d) + left * cos(d))
            if (at % 1000 == 0L) {
                val then = past.last { it.first <= at - PushFrame.LAG_MS }
                f.fix(at, then.second, 1.0, -Math.toDegrees(then.third))
            }
        }
        return f
    }

    private fun wave(t: Double) = 1.5 * sin(t)

    private fun pushes(f: PushFrame, seconds: Int): List<HardEvents.Candidate> {
        val e = HardEvents()
        return f.alongBetween(0, seconds * 1000L).mapNotNull { (at, g) -> e.add(at, g) }
    }

    @Test fun findsForwardHoweverThePhoneSits() {
        for (offset in listOf(0.0, 1.2, 3.0, -2.0)) {
            val f = ride(offset, 20) { wave(it) }
            assertTrue(f.ready)
            assertEquals(wave(20.0), f.alongNow()!!, 0.15)
        }
    }

    @Test fun cornersTeachItToo() {
        // Steady speed the whole way, just bends.
        val f = ride(2.0, 20, turn = { 0.25 * sin(it) }) { 0.0 }
        assertTrue(f.ready)
        assertEquals(0.0, f.alongNow()!!, 0.4)
    }

    @Test fun ridingStraightAndSteadyTeachesNothing() {
        val f = ride(1.0, 20) { 0.0 }
        assertFalse(f.ready)
        assertNull(f.alongNow())
    }

    @Test fun aShortBrakeForAPotholeCounts() {
        // 1.1 s at 0.5 g near the end.
        val f = ride(1.0, 16, speed0 = 14.0) { if (it < 10) wave(it) else if (it in 12.0..13.1) -4.9 else 0.0 }
        val c = pushes(f, 16).single { it.kind == HardEvents.Kind.BRAKING }
        assertEquals(0.48, c.peakG, 0.04)
        val s = f.speedsAround(true, c.startAt, c.endAt)!!
        assertEquals(5.4, s.fromMs - s.toMs, 0.4)
        assertTrue(HardEvents.speedAgrees(c, s.fromMs, s.toMs))
    }

    @Test fun thePotholeItselfDoesNot() {
        // The phone is shoved back just as hard, but the bike keeps its speed.
        val f = ride(1.0, 16, speed0 = 14.0, bump = { if (it in 12.0..12.6) -6.0 else 0.0 }) { if (it < 10) wave(it) else 0.0 }
        for (c in pushes(f, 16)) {
            val s = f.speedsAround(c.kind == HardEvents.Kind.BRAKING, c.startAt, c.endAt)!!
            assertFalse(HardEvents.speedAgrees(c, s.fromMs, s.toMs))
        }
    }

    @Test fun gpsJumpingByItselfIsNotALaunch() {
        val f = ride(1.0, 14) { if (it < 10) wave(it) else 0.0 }
        // GPS catches up by 17 km/h in one second; the phone felt nothing.
        f.fix(15_000, 17.0, 2.4, 0.0)
        assertTrue(pushes(f, 14).none { it.kind == HardEvents.Kind.ACCELERATION && it.startAt > 11_000 })
        assertTrue(f.heldPush(12_000, 14_000) < 0.05)
    }

    @Test fun anEasySqueezeIsNotHardBraking() {
        val e = HardEvents()
        var c: HardEvents.Candidate? = null
        for (at in 0..3_000L step 20) c = e.add(at, if (at in 500..2_000) -0.3 else 0.0) ?: c
        assertNull(c)
    }

    @Test fun aLongFirmBrakeCountsJustUnderTheMark() {
        fun brake(g: Double, ms: Int): HardEvents.Candidate? {
            val e = HardEvents()
            var c: HardEvents.Candidate? = null
            for (at in 0..5_000L step 20) c = e.add(at, if (at in 500..500 + ms) -g else 0.0) ?: c
            return c
        }
        // 80 to 20 km/h in one go, held at 0.38 g.
        assertEquals(HardEvents.Kind.BRAKING, brake(0.38, 3_000)?.kind)
        // Let go sooner, or squeezed softer, it's an ordinary slowdown.
        assertNull(brake(0.38, 1_000))
        assertNull(brake(0.31, 3_000))
    }

    @Test fun phoneHandlingAtAStopIsIgnored() {
        val c = HardEvents.Candidate(HardEvents.Kind.ACCELERATION, 0, 700, 0.8, 3.0)
        assertFalse(HardEvents.speedAgrees(c, 0.0, 2.0))
    }

    @Test fun theSecondsShownFitTheSpeedsAndTheG() {
        // 25 km/h can't be gained in 1 s at 0.36 g: it takes 2.
        assertEquals(2.0, HardEvents.secondsFor(1.0, 0, 25, 0.36), 0.0)
        // A push long enough for its change keeps its own time.
        assertEquals(3.9, HardEvents.secondsFor(3.9, 82, 24, 0.46), 0.0)
    }

    @Test fun aRealLeanStaysAndABodyTwistComesDown() {
        val w = 0.35
        val f = ride(0.7, 14, turn = { if (it < 10) 0.25 * sin(it) else if (it > 12) w else 0.0 }) { if (it < 10) wave(it) else 0.0 }
        val v = 12.0 + (0 until 500).sumOf { wave(it * 0.02) * 0.02 }
        val lean = MotionMath.leanDeg(v, w)
        // The made-up push has none of the loss SIDE_SHARE makes up for, so it reads a little deep.
        assertEquals(lean, f.checkedLean(14_000, lean), 4.0)
        // Straight on, but the gyro says 35 degrees: the rider twisted round.
        val g = ride(0.7, 14, turn = { if (it < 10) 0.25 * sin(it) else 0.0 }) { if (it < 10) wave(it) else 0.0 }
        assertTrue(abs(g.checkedLean(14_000, 35.0)) < 20)
    }

    @Test fun withoutForwardADeepLeanStillNeedsAPush() {
        val f = ride(0.0, 5) { 0.0 }
        assertEquals(2.0, f.checkedLean(5_000, 35.0), 0.5)
        assertEquals(-1.0, f.checkedLean(5_000, -1.0), 0.01)
    }
}
