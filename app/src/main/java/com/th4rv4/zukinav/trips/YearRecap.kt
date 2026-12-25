package com.th4rv4.zukinav.trips

import com.th4rv4.zukinav.fuel.FuelBook
import com.th4rv4.zukinav.fuel.Refill
import com.th4rv4.zukinav.motion.RideMotion
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId

/** One year of riding, for the Year Recap slides. Pure Kotlin, no Android. */
data class YearRecap(
    val year: Int,
    val km: Double,
    val rides: Int,
    val ridingSeconds: Long,
    /** The day of the year's first ride. */
    val since: LocalDate,
    /** The year's rides, longest first. */
    val trips: List<Trip>,
    /** Every month from the first ride to the last, with its km and rides. */
    val months: List<MonthTotal>,
    /** The day and time ridden most, like "Sunday mornings"; null with only a few rides. */
    val habit: String?,
    /** Most days in a row with a ride. */
    val streakDays: Int,
    val topSpeedKmh: Int,
    /** The ride with the hottest engine, if the dash sent temperatures. */
    val hottest: Trip?,
    /** Days with at least one ride. */
    val daysRidden: Int,
    /** The day with the most km. */
    val busiest: DayTotal,
    /** Average engine temperature over the time spent moving, if the dash sent temperatures. */
    val avgEngineC: Int?,
    /** Refills in the year, and their litres when every one of them has litres. */
    val refills: Int,
    val litres: Double?,
    /** Rides with Lean & G-Force readings. */
    val measured: Int,
    val leftDeg: Double,
    val rightDeg: Double,
    val brake: RideMotion.Event?,
    val launch: RideMotion.Event?,
    /** Cornering g at the deepest lean; 0 without one. */
    val cornerG: Double,
    val kmpl: Double?,
) {
    data class MonthTotal(val month: Month, val km: Double, val rides: Int)

    data class DayTotal(val date: LocalDate, val km: Double)

    /** What was measured on one ride with Lean & G-Force on. */
    class Motion(val summary: RideMotion?, val events: List<RideMotion.Event>)

    /**
     * In the order they show: from what every saved ride has, deeper and
     * deeper into what the bike and the phone measured, then all of it on one.
     */
    enum class Slide { TOTAL, MONTH, RIDING, BIGGEST, ROADS, MACHINE, MOTION, SUMMARY }

    val biggest: Trip get() = trips.first()
    val bestMonth: MonthTotal get() = months.maxByOrNull { it.km }!!
    /** The ride with the most time on the bike, stops left out. */
    val longestTime: Trip get() = trips.maxByOrNull { it.ridingSeconds }!!
    /** 0 when no lean was measured. */
    val maxLeanDeg: Double get() = maxOf(leftDeg, rightDeg)

    /** The app wasn't there from January, so the year says when it starts. */
    val partial: Boolean get() = since.monthValue > 1

    /**
     * Only the slides this year has the data for, given how many rides have a
     * route. A feature that wasn't there yet, or was off, has no slide.
     */
    fun slides(routes: Int): List<Slide> = Slide.entries.filter {
        when (it) {
            Slide.RIDING -> rides >= 2
            Slide.ROADS -> routes >= MIN_ROADS
            Slide.MACHINE -> hottest != null || kmpl != null
            Slide.MOTION -> maxLeanDeg > 0 || brake != null || launch != null
            else -> true
        }
    }

    companion object {
        /** Fewer routes than this look lost on a slide of their own. */
        const val MIN_ROADS = 3

        /** Fewer rides than this don't make a habit. */
        private const val MIN_HABIT_RIDES = 5

        /** The year being offered: this one from 25 December, last one until 15 January; else null. */
        fun offered(today: LocalDate = LocalDate.now()): Int? = when {
            today.monthValue == 12 && today.dayOfMonth >= 25 -> today.year
            today.monthValue == 1 && today.dayOfMonth <= 15 -> today.year - 1
            else -> null
        }

        /** Rides from this day on are always kept, so the recap has the whole year. */
        fun keepSince(today: LocalDate): LocalDate =
            LocalDate.of(if (today.monthValue == 1) today.year - 1 else today.year, 1, 1)

        fun tripsOf(all: List<Trip>, year: Int, zone: ZoneId = ZoneId.systemDefault()): List<Trip> =
            all.filter { day(it.start, zone).year == year }

        /** Null for a year without rides. [motion] is by trip id. */
        fun of(
            all: List<Trip>,
            year: Int,
            motion: Map<Long, Motion> = emptyMap(),
            refills: List<Refill> = emptyList(),
            zone: ZoneId = ZoneId.systemDefault(),
        ): YearRecap? {
            val mine = tripsOf(all, year, zone).sortedByDescending { it.distanceKm }
            if (mine.isEmpty()) return null
            val days = mine.map { day(it.start, zone) }.distinct().sorted()
            val byMonth = mine.groupBy { day(it.start, zone).month }
            val measured = mine.mapNotNull { motion[it.id] }
            // Without speeds it's from before braking and acceleration were
            // checked against more than GPS, so it may not have happened.
            val events = measured.flatMap { it.events }.filter { it.speedText != null }
            val warm = mine.filter { it.avgEngineC != null && it.movingSeconds > 0 }
            val fills = refills.filter { day(it.at, zone).year == year }
            return YearRecap(
                year = year,
                km = mine.sumOf { it.distanceKm },
                rides = mine.size,
                ridingSeconds = mine.sumOf { it.ridingSeconds },
                since = days.first(),
                trips = mine,
                months = (days.first().monthValue..days.last().monthValue).map { m ->
                    val rides = byMonth[Month.of(m)].orEmpty()
                    MonthTotal(Month.of(m), rides.sumOf { it.distanceKm }, rides.size)
                },
                habit = habit(mine, zone),
                streakDays = streak(days),
                topSpeedKmh = mine.maxOf { it.topSpeedKmh },
                hottest = mine.filter { it.maxEngineC != null }.maxByOrNull { it.maxEngineC!! },
                daysRidden = days.size,
                busiest = mine.groupBy { day(it.start, zone) }.map { (d, t) -> DayTotal(d, t.sumOf { it.distanceKm }) }.maxByOrNull { it.km }!!,
                avgEngineC = if (warm.isEmpty()) null
                else Math.round(warm.sumOf { it.avgEngineC!!.toDouble() * it.movingSeconds } / warm.sumOf { it.movingSeconds }).toInt(),
                refills = fills.size,
                litres = if (fills.isNotEmpty() && fills.all { it.litres != null }) fills.sumOf { it.litres!! } else null,
                measured = measured.count { it.summary != null },
                leftDeg = measured.maxOfOrNull { it.summary?.leftDeg ?: 0.0 } ?: 0.0,
                rightDeg = measured.maxOfOrNull { it.summary?.rightDeg ?: 0.0 } ?: 0.0,
                brake = events.filter { it.braking }.maxByOrNull { it.g },
                launch = events.filter { !it.braking }.maxByOrNull { it.g },
                cornerG = measured.maxOfOrNull { it.summary?.cornerG ?: 0.0 } ?: 0.0,
                kmpl = FuelBook.mileage(fills).average,
            )
        }

        /** The most days in a row in [days], which are sorted and distinct. */
        fun streak(days: List<LocalDate>): Int {
            var best = 0
            var run = 0
            var last: LocalDate? = null
            for (d in days) {
                run = if (last?.plusDays(1) == d) run + 1 else 1
                best = maxOf(best, run)
                last = d
            }
            return best
        }

        private fun habit(trips: List<Trip>, zone: ZoneId): String? {
            if (trips.size < MIN_HABIT_RIDES) return null
            val starts = trips.map { Instant.ofEpochMilli(it.rideStart).atZone(zone) }
            val (weekday, on) = starts.groupBy { it.dayOfWeek }.maxByOrNull { it.value.size } ?: return null
            val part = on.groupBy { part(it.hour) }.maxByOrNull { it.value.size }?.key ?: return null
            return "${name(weekday)} $part"
        }

        private fun part(hour: Int) = when (hour) {
            in 4..11 -> "mornings"
            in 12..16 -> "afternoons"
            in 17..20 -> "evenings"
            else -> "nights"
        }

        private fun name(d: DayOfWeek) = d.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US)

        private fun day(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    }
}
