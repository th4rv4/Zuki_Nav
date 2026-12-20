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

    private fun runsOf(speedsKmh: List<Int>, strict: (Int) -> Boolean = { true }): List<SpeedRuns.Run> {
        val r = SpeedRuns()
        val out = ArrayList<SpeedRuns.Run>()
        speedsKmh.forEachIndexed { i, v -> r.add(i * 1000L, v / 3.6, strict(i))?.let { out += it } }
        return out
    }

    @Test fun hardStopIsJoinedUpAcrossSeconds() {
        // 73 down to 35 in three seconds, then easing off: 0.36 g on average.
        val runs = runsOf(listOf(73, 62, 48, 35, 30, 27, 27, 27))
        assertEquals(1, runs.size)
        val run = runs[0]
        assertEquals(HardEvents.Kind.BRAKING, run.kind)
        assertEquals(3.0, run.seconds, 0.01)
        assertEquals(73.0, run.fromMs * 3.6, 0.01)
        assertEquals(35.0, run.toMs * 3.6, 0.01)
        assertEquals(0.36, run.g, 0.01)
        assertFalse(run.relaxed)
    }

    @Test fun hardLaunchIsFound() {
        val runs = runsOf(listOf(0, 0, 14, 28, 41, 44, 45))
        assertEquals(1, runs.size)
        assertEquals(HardEvents.Kind.ACCELERATION, runs[0].kind)
        assertEquals(41.0, runs[0].toMs * 3.6, 0.01)
    }

    @Test fun aSharpLaunchThatEasesOffStillCounts() {
        // 0 to 15 in one second (0.42 g), then gentler: the average is low, the peak is not.
        val runs = runsOf(listOf(0, 0, 15, 22, 28, 33, 39, 43))
        assertEquals(1, runs.size)
        assertEquals(0.42, runs[0].peakG, 0.01)
        assertEquals(28.0, runs[0].toMs * 3.6, 0.01)
    }

    @Test fun dashSeesALaunchEvenWhenItsReadingsLandMidRun() {
        // GPS: 30 to 60 in two seconds; the dash read 37 before and 57 mid-run, then 71.
        val run = runsOf(listOf(30, 30, 51, 60, 65), { true })[0]
        val d = DashTrack()
        d.add(-4000, 37); d.add(1000, 57); d.add(6000, 71)
        assertEquals(DashTrack.Verdict.AGREES, d.check(run, 6_100))
    }

    @Test fun everydayStopsAndLaunchesAreNotHard() {
        assertTrue(runsOf(listOf(32, 25, 18, 11, 9, 8)).isEmpty())      // 0.2 g
        assertTrue(runsOf(listOf(0, 8, 16, 24, 30, 34, 36)).isEmpty())  // 0.23 g
        assertTrue(runsOf(listOf(50, 50, 51, 50, 49)).isEmpty())
    }

    @Test fun aRunThatLeansOnAShakyFixIsMarked() {
        val runs = runsOf(listOf(73, 62, 48, 35, 30, 27, 27)) { it >= 2 }
        assertEquals(1, runs.size)
        assertTrue(runs[0].relaxed)
    }

    @Test fun aGapInFixesEndsTheRun() {
        val r = SpeedRuns()
        assertNull(r.add(0, 73 / 3.6, true))
        assertNull(r.add(1000, 67 / 3.6, true))
        assertNull(r.add(10_000, 20 / 3.6, true))   // ten seconds later: not one stop
        assertNull(r.add(11_000, 20 / 3.6, true))
    }

    @Test fun dashAgreesWithARealStop() {
        val run = runsOf(listOf(73, 62, 48, 35, 30, 27, 27), { it >= 2 })[0]
        val d = DashTrack()
        d.add(-1000, 80)
        assertEquals(DashTrack.Verdict.WAIT, d.check(run, 3_500))
        d.add(4000, 28)
        assertEquals(DashTrack.Verdict.AGREES, d.check(run, 4_100))
    }

    @Test fun dashDisagreesWhenSpeedBarelyMoved() {
        val run = runsOf(listOf(73, 62, 48, 35, 30, 27, 27), { it >= 2 })[0]
        val d = DashTrack()
        d.add(-500, 78)
        d.add(4500, 77)
        assertEquals(DashTrack.Verdict.WAIT, d.check(run, 5_000))        // the next reading may still show it
        assertEquals(DashTrack.Verdict.DISAGREES, d.check(run, 9_500))
    }

    @Test fun dashWithNothingNearbyGivesNoAnswer() {
        val run = runsOf(listOf(73, 62, 48, 35, 30, 27, 27), { it >= 2 })[0]
        val d = DashTrack()
        assertEquals(DashTrack.Verdict.NO_DATA, d.check(run, 4_000))
        d.add(-500, 80)
        assertEquals(DashTrack.Verdict.NO_DATA, d.check(run, 30_000))   // gave up waiting
    }

    @Test fun dashScaleIsLearnedFromSteadyRiding() {
        val d = DashTrack()
        repeat(60) { d.learn(54, 50 / 3.6) }   // dash 54 when GPS says 50: 1.08
        assertEquals(1.08, d.scale, 0.01)
        repeat(60) { d.learn(60, 50 / 3.6) }   // 1.2
        assertEquals(1.2, d.scale, 0.02)
        d.learn(10, 3.0 / 3.6)                 // too slow to learn from
        assertEquals(1.2, d.scale, 0.02)
    }

    @Test fun speedLineReadsLikeTheRiderSaysIt() {
        assertEquals("73 → 27 km/h in 4 s", RideMotion.speedLine(73, 27, 4.0))
        assertEquals("78 → 23 km/h in 1.5 s", RideMotion.speedLine(78, 23, 1.5))
        assertEquals("0 → 41 km/h in 3 s", RideMotion.speedLine(0, 41, 3.2))
    }

    @Test fun hardEventsKeepTheirSpeedsAndOldOnesStillRead() {
        val e = RideMotion.events(listOf(
            "E B 1000 36 40 31.5 76.2 73 35",
            "E A 2000 42 30 31.6 76.3",
        ))
        assertEquals(2, e.size)
        assertEquals("73 → 35 km/h in 4 s", e[0].speedText)
        assertEquals(0.36, e[0].g, 0.001)
        assertNull(e[1].speedText)
        assertFalse(e[1].braking)
    }

    // Gravity held by the gyro, so a long hard braking isn't taken for a tilt.

    private val tiltedGravity = doubleArrayOf(0.0, -5.3, -8.25)   // phone lying tilted: |g| = 9.81
    private val forwardAxis = doubleArrayOf(0.0, 8.25 / 9.81, -5.3 / 9.81)   // level: square to gravity, as the road is

    @Test fun aLongHardBrakingIsNotMistakenForATilt() {
        val gh = GravityHold()
        val out = DoubleArray(3)
        var t = 0L
        val step = 20_000_000L   // 50 Hz
        repeat(150) {   // 3 s steady
            t += step
            gh.onGyro(t, 0.0, 0.0, 0.0)
            gh.onAccel(t, tiltedGravity[0], tiltedGravity[1], tiltedGravity[2], out)
        }
        // 4 s of 0.36 g braking: the phone feels the push on top of gravity.
        val push = -0.36 * MotionMath.G
        var seen = 0.0
        repeat(200) {
            t += step
            gh.onGyro(t, 0.0, 0.0, 0.0)
            val a = DoubleArray(3) { tiltedGravity[it] + push * forwardAxis[it] }
            assertTrue(gh.onAccel(t, a[0], a[1], a[2], out))
            seen += (out[0] * forwardAxis[0] + out[1] * forwardAxis[1] + out[2] * forwardAxis[2]) * 0.02
        }
        // Speed change the phone saw: -0.36 g for 4 s is -14.1 m/s; a tilt-following filter would show a small share of it.
        assertEquals(push * 4.0, seen, abs(push * 4.0) * 0.12)
    }

    @Test fun gravityTurnsWithThePhone() {
        val gh = GravityHold()
        val out = DoubleArray(3)
        var t = 0L
        val step = 10_000_000L   // 100 Hz
        val w = Math.toRadians(45.0)   // phone rolling over 45°/s about its x axis for 2 s
        var worst = 0.0
        for (i in 0 until 400) {
            t += step
            val th = if (i < 100) 0.0 else w * (i - 100) * 0.01
            gh.onGyro(t, if (i < 100) 0.0 else w, 0.0, 0.0)
            val ok = gh.onAccel(t, 0.0, MotionMath.G * kotlin.math.sin(th), MotionMath.G * kotlin.math.cos(th), out)
            if (ok && i > 100) worst = maxOf(worst, MotionMath.norm(out[0], out[1], out[2]))
        }
        assertTrue("worst leftover $worst", worst < 0.3)
    }

    @Test fun gravityNeedsASteadyFirstReading() {
        val gh = GravityHold()
        val out = DoubleArray(3)
        assertFalse(gh.onAccel(1_000_000L, 0.0, 0.0, 14.0, out))   // being shaken: not gravity
        assertTrue(gh.onAccel(2_000_000L, 0.0, 0.0, 9.8, out))
    }

    @Test fun gravityIsReadAgainAfterTheSensorsPause() {
        val gh = GravityHold()
        val out = DoubleArray(3)
        var t = 0L
        repeat(50) { t += 20_000_000L; gh.onGyro(t, 0.0, 0.0, 0.0); gh.onAccel(t, 0.0, 0.0, 9.81, out) }
        // Two seconds with no gyro, and the phone has turned onto its side meanwhile.
        t += 2_000_000_000L
        gh.onGyro(t, 0.0, 0.0, 0.0)
        assertTrue(gh.onAccel(t, 9.81, 0.0, 0.0, out))
        assertTrue("left over ${MotionMath.norm(out[0], out[1], out[2])}", MotionMath.norm(out[0], out[1], out[2]) < 0.01)
    }

    // The speed carried on from the last good fix.

    @Test fun phoneCarriesTheSpeedOnWhileGpsIsOut() {
        val b = SpeedBridge()
        assertNull(b.speed(0))
        var at = 0L
        repeat(30) { at += 20; b.add(at, 0.0, 0.02) }   // steady before the fix
        b.anchor(at, 20.0)
        repeat(100) { at += 20; b.add(at, -5.0, 0.02) }   // 2 s of -5 m/s²
        assertEquals(10.0, b.speed(at)!!, 0.5)
    }

    @Test fun theLastHalfSecondBeforeTheFixIsCountedToo() {
        // GPS speed is about half a second old when it arrives, so a hard braking already under way is still counted.
        val b = SpeedBridge()
        var at = 0L
        repeat(25) { at += 20; b.add(at, -6.0, 0.02) }   // 0.5 s of -6 m/s²
        b.anchor(at, 20.0)
        assertEquals(17.0, b.speed(at)!!, 0.4)
    }

    @Test fun theBridgeGivesUpAfterSixSeconds() {
        val b = SpeedBridge()
        b.anchor(1_000, 15.0)
        assertEquals(15.0, b.speed(6_900)!!, 0.01)
        assertNull(b.speed(7_100))
        b.anchor(8_000, 15.0)
        b.clear()
        assertNull(b.speed(8_100))
    }

    @Test fun theBridgeNeverGoesBelowZero() {
        val b = SpeedBridge()
        b.anchor(0, 3.0)
        var at = 0L
        repeat(100) { at += 20; b.add(at, -8.0, 0.02) }
        assertEquals(0.0, b.speed(at)!!, 0.0)
    }
}
