package com.th4rv4.zukinav.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MotionMathTest {

    @Test fun leanFromSpeedAndTurning() {
        // 60 km/h around a 50 m bend: v²/r = 5.56 m/s², about 29.5°.
        val v = 60 / 3.6
        val yaw = v / 50.0
        assertEquals(-29.5, MotionMath.leanDeg(v, yaw), 0.3)   // turning left (counter-clockwise) leans left
        assertEquals(29.5, MotionMath.leanDeg(v, -yaw), 0.3)
        assertEquals(0.57, MotionMath.lateralG(v, yaw), 0.01)
    }

    @Test fun gpsTurningWrapsAroundNorth() {
        // 350° -> 10° in 1 s is 20° to the right: clockwise, so negative.
        assertEquals(-Math.toRadians(20.0), MotionMath.gpsYawRate(350.0, 10.0, 1.0), 1e-9)
        assertEquals(Math.toRadians(20.0), MotionMath.gpsYawRate(10.0, 350.0, 1.0), 1e-9)
    }

    @Test fun onlyHeldLeanCounts() {
        val p = SustainedPeak(500)
        // A single 45° spike among 20° doesn't count.
        var t = 0L
        repeat(30) { p.add(t, if (it == 10) 45.0 else 20.0); t += 20 }
        assertEquals(20.0, p.right, 0.01)
        // 35° held for 0.6 s does.
        repeat(30) { p.add(t, 35.0); t += 20 }
        assertEquals(35.0, p.right, 0.01)
        assertEquals(0.0, p.left, 0.01)
    }

    @Test fun switchingSidesIsNotAHeldLean() {
        val p = SustainedPeak(500)
        var t = 0L
        repeat(40) { p.add(t, if (it % 2 == 0) 30.0 else -30.0); t += 20 }
        assertEquals(0.0, p.right, 0.01)
        assertEquals(0.0, p.left, 0.01)
    }

    @Test fun eachStretchStartsItsOwnPeak() {
        val p = SustainedPeak(500)
        var t = 0L
        repeat(40) { p.add(t, 34.0); t += 20 }
        assertEquals(34.0, p.right, 0.01)
        p.reset()
        repeat(40) { p.add(t, 12.0); t += 20 }
        assertEquals(12.0, p.right, 0.01)
        assertEquals(0.0, p.left, 0.01)
    }

    @Test fun forwardIsLearnedFromGpsWhicheverWayThePhoneSits() {
        // Phone upside down and sideways in a pocket: the bike's front is the phone's -y axis.
        val l = ForwardLearner()
        listOf(2.0, -3.0, 1.5, -2.5, 1.2, -1.8).forEach { a -> l.add(doubleArrayOf(0.1, -a, 0.2), a) }
        val f = l.forward()!!
        assertTrue(f[1] < -0.95)
        // Small speed changes teach nothing.
        val quiet = ForwardLearner()
        repeat(10) { quiet.add(doubleArrayOf(0.0, 1.0, 0.0), 0.3) }
        assertNull(quiet.forward())
    }

    @Test fun shortJoltsAreNotHardBraking() {
        val e = HardEvents()
        // A leg swing: -0.8 g for 0.2 s.
        var t = 0L
        val out = ArrayList<HardEvents.Candidate>()
        repeat(10) { e.add(t, if (it < 10) -0.8 else 0.0)?.let(out::add); t += 20 }
        e.add(t, 0.0)?.let(out::add)
        assertTrue(out.isEmpty())
    }

    @Test fun realBrakingIsFoundAndCheckedAgainstGps() {
        val e = HardEvents()
        var t = 0L
        var c: HardEvents.Candidate? = null
        repeat(60) { c = c ?: e.add(t, -0.55); t += 20 }   // 1.2 s at -0.55 g
        c = c ?: e.add(t, 0.0)
        val found = c!!
        assertEquals(HardEvents.Kind.BRAKING, found.kind)
        assertEquals(0.55, found.peakG, 1e-9)
        assertTrue(HardEvents.confirmed(found, -0.40))
        // GPS saw almost no slowing: a pothole or body movement.
        assertFalse(HardEvents.confirmed(found, -0.05))
    }

    @Test fun gpsAloneWhenForwardIsntKnownYet() {
        assertEquals(HardEvents.Kind.BRAKING, HardEvents.fromGps(-0.45))
        assertEquals(HardEvents.Kind.ACCELERATION, HardEvents.fromGps(0.35))
        assertNull(HardEvents.fromGps(-0.2))
        assertTrue(abs(MotionMath.alpha(0.02, 0.25) - 0.074) < 0.001)
    }

    @Test fun aRideSplitByAStopAddsUp() {
        val lines = listOf(
            "L 1 120",
            "S minutes=10 hz=50 gaps=0 maxGapMs=0 gpsPoorS=20 bodySkippedS=3 bias=0.0010 stops=2 forwardAfterS=-1 relearns=0 right=32 left=28 cornerG=0.61 brakeG=0.45 brakes=1 accelG=0.00 accels=0 ignored=2",
            "E B 2 45 12 32.1 76.4",
            "S minutes=20 hz=47 gaps=2 maxGapMs=1400 gpsPoorS=10 bodySkippedS=4 bias=0.0012 stops=3 forwardAfterS=55 relearns=1 right=41 left=38 cornerG=0.74 brakeG=0.62 brakes=2 accelG=0.38 accels=1 ignored=1",
        )
        val m = RideMotion.parse(lines)!!
        assertEquals(41.0, m.rightDeg, 0.0)
        assertEquals(38.0, m.leftDeg, 0.0)
        assertEquals(41.0, m.maxLeanDeg, 0.0)
        assertEquals(0.62, m.brakeG, 0.0)
        assertEquals(3, m.brakes)
        assertEquals(1, m.accels)
        assertEquals(30L, m.minutes)
        assertEquals(48.0, m.hz, 0.01)
        assertEquals(2, m.gaps)
        assertEquals(30L, m.gpsPoorS)
        assertEquals(5, m.stops)
        assertEquals(55L, m.forwardAfterS)
        assertNull(RideMotion.parse(listOf("L 1 2")))
    }
}
