package com.th4rv4.zukinav.motion

/**
 * One ride's lean and g-force, put together from its motion file (see
 * [MotionStore]). A ride can be several stretches (the bike switched off and
 * on again), each with its own summary line: peaks take the highest, counts
 * add up.
 */
data class RideMotion(
    val rightDeg: Double,
    val leftDeg: Double,
    val cornerG: Double,
    val brakeG: Double,
    val brakes: Int,
    val accelG: Double,
    val accels: Int,
    // How the sensors did, for "How It's Doing"
    val minutes: Long,
    val hz: Double,
    val gaps: Int,
    val maxGapMs: Long,
    val gpsPoorS: Long,
    val bodySkippedS: Long,
    val stops: Int,
    val forwardAfterS: Long?,
    val relearns: Int,
    /** Seconds of the weak-GPS time in which the phone carried the speed on and lean was still measured; 0 on rides saved before this. */
    val bridgedS: Long = 0,
) {
    val maxLeanDeg: Double get() = maxOf(rightDeg, leftDeg)

    /** A hard braking (B) or acceleration (A) where it happened. */
    data class Event(
        val braking: Boolean, val at: Long, val g: Double, val lat: Double, val lng: Double,
        /** Speeds (km/h, on the dash's scale) before and after, and how long it took; null on rides saved before these were kept. */
        val fromKmh: Int? = null, val toKmh: Int? = null, val seconds: Double? = null,
    ) {
        /** "73 → 27 km/h in 4 s", or null when the speeds weren't kept. */
        val speedText: String? get() = if (fromKmh != null && toKmh != null && seconds != null) speedLine(fromKmh, toKmh, seconds) else null
    }

    companion object {
        /** "73 → 27 km/h in 4 s": whole seconds from ten up, half seconds below. */
        fun speedLine(fromKmh: Int, toKmh: Int, seconds: Double): String {
            val s = Math.round(seconds * 2) / 2.0
            val secs = if (s % 1.0 == 0.0) s.toInt().toString() else String.format(java.util.Locale.US, "%.1f", s)
            return "$fromKmh → $toKmh km/h in $secs s"
        }

        /** The once-a-second lean readings: time and degrees, right positive. */
        fun leans(lines: List<String>): List<Pair<Long, Double>> = lines.mapNotNull { line ->
            if (!line.startsWith("L ")) return@mapNotNull null
            val p = line.split(' ')
            val at = p.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            val tenths = p.getOrNull(2)?.toIntOrNull() ?: return@mapNotNull null
            at to tenths / 10.0
        }

        /** The hard brakings and accelerations, with where they happened. */
        fun events(lines: List<String>): List<Event> = lines.mapNotNull { line ->
            if (!line.startsWith("E ")) return@mapNotNull null
            val p = line.split(' ')
            if (p.size < 7) return@mapNotNull null
            Event(
                braking = p[1] == "B",
                at = p[2].toLongOrNull() ?: return@mapNotNull null,
                g = (p[3].toIntOrNull() ?: return@mapNotNull null) / 100.0,
                lat = p[5].toDoubleOrNull() ?: return@mapNotNull null,
                lng = p[6].toDoubleOrNull() ?: return@mapNotNull null,
                fromKmh = p.getOrNull(7)?.toIntOrNull(),
                toKmh = p.getOrNull(8)?.toIntOrNull(),
                seconds = p.getOrNull(4)?.toIntOrNull()?.let { it / 10.0 },
            )
        }

        /** Null when the ride has no finished stretch yet. */
        fun parse(lines: List<String>): RideMotion? {
            val stretches = lines.filter { it.startsWith("S ") }.map { line ->
                line.removePrefix("S ").split(' ').mapNotNull {
                    val i = it.indexOf('=')
                    if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
                }.toMap()
            }
            if (stretches.isEmpty()) return null
            fun d(m: Map<String, String>, k: String) = m[k]?.toDoubleOrNull() ?: 0.0
            fun l(m: Map<String, String>, k: String) = m[k]?.toLongOrNull() ?: 0L
            val minutes = stretches.sumOf { l(it, "minutes") }
            val hz = if (minutes > 0) stretches.sumOf { d(it, "hz") * l(it, "minutes") } / minutes else stretches.maxOf { d(it, "hz") }
            val right = stretches.maxOf { d(it, "right") }
            val left = stretches.maxOf { d(it, "left") }
            return RideMotion(
                rightDeg = right,
                leftDeg = left,
                // From the deepest lean held, so it always matches the lean shown.
                cornerG = kotlin.math.tan(Math.toRadians(maxOf(right, left))),
                brakeG = stretches.maxOf { d(it, "brakeG") },
                brakes = stretches.sumOf { l(it, "brakes").toInt() },
                accelG = stretches.maxOf { d(it, "accelG") },
                accels = stretches.sumOf { l(it, "accels").toInt() },
                minutes = minutes,
                hz = hz,
                gaps = stretches.sumOf { l(it, "gaps").toInt() },
                maxGapMs = stretches.maxOf { l(it, "maxGapMs") },
                gpsPoorS = stretches.sumOf { l(it, "gpsPoorS") },
                bodySkippedS = stretches.sumOf { d(it, "bodySkippedS").toLong() },
                stops = stretches.sumOf { l(it, "stops").toInt() },
                forwardAfterS = stretches.map { l(it, "forwardAfterS") }.firstOrNull { it >= 0 },
                relearns = stretches.sumOf { l(it, "relearns").toInt() },
                bridgedS = stretches.sumOf { l(it, "bridgedS") },
            )
        }
    }
}
