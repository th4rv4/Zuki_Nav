package com.th4rv4.zukinav.trips

import com.th4rv4.zukinav.motion.RideMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.ZoneId

class YearRecapTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    private fun trip(at: String, km: Double, engine: Int? = null): Trip {
        val s = LocalDateTime.parse(at).atZone(zone).toInstant().toEpochMilli()
        return Trip(s, s + 3_600_000, km, 3000, 60, 0, km.toInt(), maxEngineC = engine)
    }

    private val rides = listOf(
        trip("2025-12-31T23:50", 500.0),
        trip("2026-11-09T08:00", 10.0),
        trip("2026-11-15T07:00", 80.0, 98),
        trip("2026-11-22T07:30", 20.0),
        trip("2026-12-06T09:00", 12.0, 104),
        trip("2026-12-07T18:00", 8.0),
        trip("2026-12-08T18:00", 8.0),
        trip("2027-01-01T00:10", 900.0),
    )

    @Test fun countsOnlyThatYear() {
        val r = YearRecap.of(rides, 2026, zone = zone)!!
        assertEquals(6, r.rides)
        assertEquals(138.0, r.km, 0.001)
        assertEquals(80.0, r.biggest.distanceKm, 0.0)
        assertEquals(LocalDate.of(2026, 11, 9), r.since)
        assertTrue(r.partial)
        assertEquals(listOf(Month.NOVEMBER, Month.DECEMBER), r.months.map { it.month })
        assertEquals(Month.NOVEMBER, r.bestMonth.month)
        assertEquals(104, r.hottest?.maxEngineC)
        assertEquals("Sunday mornings", r.habit)
        assertEquals(3, r.streakDays)
        assertEquals(6, r.daysRidden)
        assertEquals(YearRecap.DayTotal(LocalDate.of(2026, 11, 15), 80.0), r.busiest)
        assertNull(YearRecap.of(rides, 2024, zone = zone))
    }

    @Test fun takesTheHardestOfEveryRide() {
        val m = mapOf(
            rides[1].id to YearRecap.Motion(null, listOf(RideMotion.Event(true, 1, 0.45, null, null, 60, 30, 2.0), RideMotion.Event(false, 2, 0.31, null, null, 14, 35, 2.5), RideMotion.Event(false, 5, 0.51, null, null))),
            rides[2].id to YearRecap.Motion(null, listOf(RideMotion.Event(true, 3, 0.58, null, null, 68, 30, 2.0))),
            rides[0].id to YearRecap.Motion(null, listOf(RideMotion.Event(true, 4, 0.9, null, null, 90, 20, 2.0))),
        )
        val r = YearRecap.of(rides, 2026, m, zone = zone)!!
        assertEquals(0.58, r.brake!!.g, 0.0)
        // The 0.51 has no speeds: saved before launches were checked, so it doesn't count.
        assertEquals(0.31, r.launch!!.g, 0.0)
    }

    @Test fun onlySlidesWithDataShow() {
        val plain = YearRecap.of(listOf(trip("2026-03-01T08:00", 5.0), trip("2026-04-01T08:00", 6.0)), 2026, zone = zone)!!
        assertEquals(
            listOf(YearRecap.Slide.TOTAL, YearRecap.Slide.MONTH, YearRecap.Slide.RIDING, YearRecap.Slide.BIGGEST, YearRecap.Slide.SUMMARY),
            plain.slides(0),
        )
        assertTrue(YearRecap.Slide.ROADS in plain.slides(3))
        assertNull(plain.habit)
        assertNull(plain.hottest)
        assertNull(plain.kmpl)
        assertNull(plain.litres)
        // Temperatures bring the engine slide, a hard brake the motion one.
        val m = mapOf(rides[1].id to YearRecap.Motion(null, listOf(RideMotion.Event(true, 1, 0.45, null, null, 60, 30, 2.0))))
        assertEquals(YearRecap.Slide.entries, YearRecap.of(rides, 2026, m, zone = zone)!!.slides(3))
        assertFalse(YearRecap.Slide.MOTION in YearRecap.of(rides, 2026, zone = zone)!!.slides(3))
    }

    @Test fun offeredAroundNewYear() {
        assertNull(YearRecap.offered(LocalDate.of(2026, 12, 24)))
        assertEquals(2026, YearRecap.offered(LocalDate.of(2026, 12, 25)))
        assertEquals(2026, YearRecap.offered(LocalDate.of(2027, 1, 15)))
        assertNull(YearRecap.offered(LocalDate.of(2027, 1, 16)))
    }

    @Test fun keepsTheYearUntilTheRecapIsOver() {
        assertEquals(LocalDate.of(2026, 1, 1), YearRecap.keepSince(LocalDate.of(2026, 12, 31)))
        assertEquals(LocalDate.of(2026, 1, 1), YearRecap.keepSince(LocalDate.of(2027, 1, 31)))
        assertEquals(LocalDate.of(2027, 1, 1), YearRecap.keepSince(LocalDate.of(2027, 2, 1)))
    }
}
