package com.th4rv4.zukinav.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.th4rv4.zukinav.trips.Route
import com.th4rv4.zukinav.trips.RoutePoint
import com.th4rv4.zukinav.trips.Trip
import com.th4rv4.zukinav.trips.TripFormat
import com.th4rv4.zukinav.trips.YearRecap
import com.th4rv4.zukinav.trips.YearRecap.Slide
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * The Year Recap slides as 1080 × 1920 images, the size of a story, on a
 * dark, light or transparent background like the trip doodle.
 *
 * @param roads short versions of the year's routes, longest ride first
 * @param hero the full route of the longest ride that has one
 * @param biggest the full route of the longest ride, empty if it has none
 * @param accent the accent's three colours, see [Accents.resolve]
 */
class YearImage(
    private val r: YearRecap,
    private val roads: List<List<RoutePoint>>,
    private val hero: List<RoutePoint>,
    private val biggest: List<RoutePoint>,
    private val accent: (light: Boolean) -> IntArray,
) {

    fun render(slide: Slide, background: Int, topSpeed: Boolean, scale: Float = 1f): Bitmap {
        val bmp = Bitmap.createBitmap((WIDTH * scale).toInt(), (HEIGHT * scale).toInt(), Bitmap.Config.ARGB_8888)
        Drawing(Canvas(bmp), scale, background).draw(slide, topSpeed)
        return bmp
    }

    /** One slide being drawn. Every measure is in pixels of the full-size image. */
    private inner class Drawing(private val c: Canvas, private val u: Float, private val background: Int) {
        private val light = background == ShareImage.BG_LIGHT
        private val clear = background == ShareImage.BG_TRANSPARENT
        private val ink = if (light) Color.rgb(20, 22, 30) else Color.WHITE
        private val soft = when {
            light -> Color.rgb(88, 94, 108)
            clear -> Color.rgb(230, 232, 240)
            else -> Color.rgb(185, 192, 206)
        }
        private val a = accent(light)
        /** Quiet fills: bars, tracks and rows. */
        private val fill = when {
            light -> Color.argb(28, 16, 24, 40)
            clear -> Color.argb(110, 10, 12, 18)
            else -> Color.argb(30, 255, 255, 255)
        }

        fun draw(slide: Slide, topSpeed: Boolean) {
            c.scale(u, u)
            backdrop(slide.ordinal)
            when (slide) {
                Slide.TOTAL -> total()
                Slide.MONTH -> month()
                Slide.RIDING -> riding(topSpeed)
                Slide.BIGGEST -> biggest()
                Slide.ROADS -> roads()
                Slide.MACHINE -> machine()
                Slide.MOTION -> motion()
                Slide.SUMMARY -> summary()
            }
            text("Zuki Nav", LEFT, 1836f, 42f, ink, 600)
            text(r.year.toString(), RIGHT, 1836f, 42f, soft, 500, Paint.Align.RIGHT)
        }

        private fun total() {
            val drawn = doodle(hero, RectF(110f, 150f, 970f, 860f), 15f, ends = true)
            if (!drawn) mark()
            val y = 1040f
            text("Your year on two wheels", LEFT, y, 57f, soft, 500)
            gradientText(whole(r.km), LEFT - 6f, y + 232f, 272f)
            text("kilometres", LEFT, y + 390f, 90f, ink, 700)
            if (r.partial) text("Since " + r.since.format(DAY_MONTH), LEFT, y + 460f, 44f, soft)
            pair(LEFT, y + 580f, r.rides.toString(), if (r.rides == 1) "ride" else "rides")
            pair(400f, y + 580f, TripFormat.shortDuration(r.ridingSeconds), "riding")
        }

        private fun roads() {
            title("Every road you took", "Your rides, drawn one by one")
            val shown = roads.take(MAX_ROADS)
            // Few routes are drawn larger.
            val cols = when { shown.size <= 6 -> 2; shown.size <= 15 -> 3; shown.size <= 24 -> 4; else -> 5 }
            val rows = (shown.size + cols - 1) / cols
            val cell = minOf((RIGHT - LEFT) / cols, 1330f / rows)
            val pad = cell * 0.13f
            shown.forEachIndexed { i, pts ->
                val x = LEFT + (i % cols) * (RIGHT - LEFT) / cols
                val y = 370f + (i / cols) * cell
                val color = when (i % 6) { 1 -> a[1]; 3 -> a[2]; 5 -> a[0]; else -> ink }
                doodle(pts, RectF(x + pad, y + pad, x + cell - pad, y + cell - pad), if (cols >= 4) 6f else 9f, color)
            }
            val more = r.rides - shown.size
            if (more > 0) text("+$more more ${if (more == 1) "ride" else "rides"}", LEFT, 1752f, 42f, soft, 500)
        }

        private fun biggest() {
            val t = r.biggest
            title("Your biggest ride", date(t).format(WEEKDAY))
            val drawn = biggest.size >= 2
            if (drawn) {
                ShareImage.drawRoute(c, Route.thin(biggest, 160), 110f, 390f, 970f, 1160f, ShareImage.LINE_SPEED, 16f, clear, light)
            }
            val y = if (drawn) 1410f else 560f
            text(TripFormat.distance(t.distanceKm), LEFT - 4f, y, 192f, ink, 800)
            pair(LEFT, y + 170f, TripFormat.shortDuration(t.ridingSeconds), "riding")
            // No stops is worth showing, but on rides saved before stops were
            // kept (those have no movedAt either) a 0 would only mean "not known".
            val stopsKnown = t.stops > 0 || t.movedAt != null
            listOfNotNull(
                if (stopsKnown) t.stops.toString() to (if (t.stops == 1) "stop" else "stops") else null,
                t.averageKmh?.let { "${it.toInt()} km/h" to "average" },
            ).forEachIndexed { i, (value, label) -> pair(420f + i * 240f, y + 170f, value, label) }
            if (drawn || r.rides < 2) return
            text("Your next longest", LEFT, 960f, 54f, ink, 700)
            r.trips.drop(1).take(3).forEachIndexed { i, n -> row(1010f + i * ROW, date(n).format(WEEKDAY), null, TripFormat.distance(n.distanceKm)) }
        }

        private fun month() {
            val best = r.bestMonth
            title("Your best month", null)
            gradientText(best.month.getDisplayName(TextStyle.FULL, Locale.US), LEFT - 4f, 420f, 174f)
            text("${km(best.km)} over ${best.rides} ${if (best.rides == 1) "ride" else "rides"}", LEFT, 512f, 48f, soft)
            val slot = minOf((RIGHT - LEFT) / r.months.size, 190f)
            val w = slot * 0.72f
            r.months.forEachIndexed { i, m ->
                val x = LEFT + i * slot
                val h = (m.km / best.km * 570).toFloat().coerceAtLeast(10f)
                val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = fill
                    if (m === best) {
                        color = Color.WHITE
                        shader = LinearGradient(0f, 1210f - h, 0f, 1210f, a[2], a[0], Shader.TileMode.CLAMP)
                    }
                }
                val round = minOf(18f, h / 2)
                c.drawRoundRect(RectF(x, 1210f - h, x + w, 1210f), round, round, bar)
                val name = m.month.getDisplayName(if (r.months.size > 6) TextStyle.NARROW else TextStyle.SHORT, Locale.US)
                text(name, x + w / 2, 1270f, 38f, if (m === best) ink else soft, if (m === best) 700 else 400, Paint.Align.CENTER)
            }
            var y = 1420f
            r.habit?.let {
                text("You ride most on", LEFT, y, 45f, soft)
                text(it, LEFT, y + 90f, 84f, ink, 700)
                y += 200f
            }
            if (r.streakDays >= 2) {
                text("Longest streak", LEFT, y, 45f, soft)
                text("${r.streakDays} days in a row", LEFT, y + 78f, 66f, ink, 700)
            }
        }

        private fun riding(topSpeed: Boolean) {
            title("You on the road", "How you rode this year")
            rows(380f, listOfNotNull(
                Triple("Days on the bike", null, r.daysRidden.toString()),
                Triple("Average ride", null, TripFormat.distance(r.km / r.rides)),
                Triple("Biggest day", r.busiest.date.format(DAY_MONTH), km(r.busiest.km)),
                Triple("Longest in the saddle", date(r.longestTime).format(DAY_MONTH), TripFormat.shortDuration(r.longestTime.ridingSeconds)),
                if (topSpeed && r.topSpeedKmh > 0) Triple("Top speed", null, "${r.topSpeedKmh} km/h") else null,
            ))
        }

        private fun machine() {
            val hot = r.hottest
            val mileage = r.kmpl?.let { String.format(Locale.US, "%.1f km/l", it) }
            title(if (hot == null) "Your fuel" else if (mileage == null) "Your engine" else "Your engine and fuel", null)
            // The big number, then the rest in rows.
            gradientText(if (hot != null) "${hot.maxEngineC} °C" else mileage!!, LEFT - 4f, 480f, 230f)
            text(if (hot != null) "hottest engine, ${date(hot).format(DAY_MONTH)}" else "average mileage", LEFT, 570f, 48f, soft)
            rows(690f, listOfNotNull(
                r.avgEngineC?.takeIf { hot != null }?.let { Triple("Average engine temp", null, "$it °C") },
                mileage?.takeIf { hot != null }?.let { Triple("Average mileage", null, it) },
                if (r.refills > 0) Triple("Refills", null, r.refills.toString()) else null,
                r.litres?.let { Triple("Fuel filled", null, String.format(Locale.US, "%.1f L", it)) },
            ))
        }

        private fun motion() {
            title("You and the bike", if (r.measured > 0) "Lean and g-force over ${r.measured} ${if (r.measured == 1) "ride" else "rides"}" else "Lean and g-force")
            var y = 380f
            if (r.maxLeanDeg > 0) {
                arc(r.leftDeg.toFloat(), r.rightDeg.toFloat())
                text("${r.maxLeanDeg.toInt()}°", 552f, 750f, 216f, ink, 800, Paint.Align.CENTER)
                text("max lean", 540f, 834f, 48f, soft, 500, Paint.Align.CENTER)
                text("${r.leftDeg.toInt()}° left · ${r.rightDeg.toInt()}° right", 540f, 900f, 42f, soft, 400, Paint.Align.CENTER)
                y = 990f
            }
            fun g(v: Double) = String.format(Locale.US, "%.2f g", v)
            rows(y, listOfNotNull(
                if (r.maxLeanDeg > 0 && r.cornerG > 0) Triple("Hardest corner", null, g(r.cornerG)) else null,
                r.brake?.let { Triple("Hardest brake", speeds(it), g(it.g)) },
                r.launch?.let { Triple("Hardest launch", speeds(it), g(it.g)) },
            ))
        }

        private fun summary() {
            doodle(hero, RectF(610f, 170f, 990f, 500f), 12f, ends = true)
            text("My ${r.year}", LEFT - 2f, 270f, 114f, ink, 800)
            text("on two wheels", LEFT, 350f, 54f, soft)
            if (r.partial) text("Since " + r.since.format(DAY_MONTH), LEFT, 420f, 42f, soft)
            val stats = listOfNotNull(
                "Distance" to km(r.km),
                "Rides" to r.rides.toString(),
                "Riding Time" to TripFormat.shortDuration(r.ridingSeconds),
                "Longest Ride" to TripFormat.distance(r.biggest.distanceKm),
                "Best Month" to r.bestMonth.month.getDisplayName(TextStyle.FULL, Locale.US),
                if (r.streakDays >= 2) "Longest Streak" to "${r.streakDays} days" else null,
                r.kmpl?.let { "Mileage" to String.format(Locale.US, "%.1f km/l", it) },
                if (r.maxLeanDeg > 0) "Max Lean" to "${r.maxLeanDeg.toInt()}°" else null,
                "Days Ridden" to r.daysRidden.toString(),
            ).take(8)
            stats.forEachIndexed { i, (label, value) ->
                val x = if (i % 2 == 0) LEFT else 558f
                val y = 640f + (i / 2) * 282f
                text(label, x, y, 45f, soft, 500)
                if (i == 0) gradientText(value, x, y + 104f, 88f, 440f) else text(value, x, y + 104f, 88f, ink, 800, max = 440f)
            }
        }

        // ---- pieces ---------------------------------------------------------

        private fun backdrop(i: Int) {
            if (clear) return
            c.drawColor(if (light) Color.rgb(244, 245, 248) else Color.rgb(9, 12, 20))
            // Two soft glows in the accent, in different corners on each slide.
            val spots = listOf(
                floatArrayOf(1f, 0f, 0f, 1f), floatArrayOf(0f, 0f, 1f, 1f), floatArrayOf(.95f, .1f, 0f, .9f),
                floatArrayOf(.5f, 0f, 1f, 1f), floatArrayOf(0f, .1f, 1f, .9f), floatArrayOf(1f, 0f, 0f, 1f),
            )[i % 6]
            val strong = if (light) 60 else 150
            glow(spots[0] * WIDTH, spots[1] * HEIGHT, if (i % 3 == 2) a[2] else a[0], strong)
            glow(spots[2] * WIDTH, spots[3] * HEIGHT, if (i % 3 == 0) a[2] else a[0], strong * 2 / 3)
        }

        private fun glow(x: Float, y: Float, color: Int, alpha: Int) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
                shader = RadialGradient(x, y, 1150f, Accents.withAlpha(color, alpha), Accents.withAlpha(color, 0), Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), p)
        }

        private fun title(s: String, sub: String?) {
            text(s, LEFT, 216f, 84f, ink, 700)
            sub?.let { text(it, LEFT, 296f, 46f, soft) }
        }

        /** Label, a detail under it, and the value. */
        private fun rows(from: Float, list: List<Triple<String, String?, String>>) =
            list.forEachIndexed { i, (label, detail, value) -> row(from + i * ROW, label, detail, value) }

        /** A line in a rounded box: what it is on the left, how much on the right. */
        private fun row(y: Float, label: String, detail: String?, value: String) {
            c.drawRoundRect(RectF(LEFT, y, RIGHT, y + 186f), 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
            text(label, 124f, if (detail == null) y + 109f else y + 82f, 46f, if (detail == null) ink else soft, 500)
            detail?.let { text(it, 124f, y + 142f, 42f, soft) }
            text(value, 956f, y + 119f, 78f, ink, 700, Paint.Align.RIGHT)
        }

        /** The app's gauge and arrow, where a route would be when none was recorded. */
        private fun mark() {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = 60f
                color = Color.WHITE
                shader = LinearGradient(300f, 0f, 780f, 0f, a[1], a[2], Shader.TileMode.CLAMP)
            }
            c.drawArc(RectF(300f, 260f, 780f, 740f), 142f, 256f, false, p)
            val arrow = Path().apply {
                moveTo(540f, 640f); lineTo(540f, 390f)
                moveTo(450f, 480f); lineTo(540f, 390f); lineTo(630f, 480f)
            }
            c.drawPath(arrow, Paint(p).apply { shader = null; color = ink; strokeWidth = 48f })
        }

        /** A value with its small label underneath. */
        private fun pair(x: Float, y: Float, value: String, label: String) {
            text(value, x, y, 72f, ink, 700)
            text(label, x, y + 62f, 43f, soft)
        }

        private fun paint(size: Float, color: Int, weight: Int, align: Paint.Align) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            textAlign = align
            typeface = Typeface.create(Typeface.SANS_SERIF, weight, false)
            if (size > 100f) letterSpacing = -0.02f
            if (clear) setShadowLayer(size * 0.1f + 3f, 0f, 3f, Color.argb(150, 0, 0, 0))
        }

        /** Text on its baseline, made smaller if it would run past [max]. */
        private fun text(
            s: String, x: Float, y: Float, size: Float, color: Int, weight: Int = 400,
            align: Paint.Align = Paint.Align.LEFT, max: Float = RIGHT - LEFT,
        ) = c.drawText(s, x, y, paint(size, color, weight, align).fit(s, max))

        private fun gradientText(s: String, x: Float, y: Float, size: Float, max: Float = RIGHT - LEFT) {
            val p = paint(size, Color.WHITE, 800, Paint.Align.LEFT).fit(s, max)
            p.shader = LinearGradient(x, 0f, x + p.measureText(s), 0f, a[1], a[2], Shader.TileMode.CLAMP)
            c.drawText(s, x, y, p)
        }

        private fun Paint.fit(s: String, max: Float): Paint {
            val w = measureText(s)
            if (w > max) textSize *= max / w
            return this
        }

        /** A route fitted into [box], in one colour or the accent's gradient. False if there's nothing to draw. */
        private fun doodle(points: List<RoutePoint>, box: RectF, width: Float, color: Int? = null, ends: Boolean = false): Boolean {
            if (points.size < 2) return false
            // A few hundred points at most: more only draws the GPS jitter.
            val xy = Route.project(Route.thin(points, 160))
            val minX = xy.minOf { it.first }
            val minY = xy.minOf { it.second }
            val spanX = (xy.maxOf { it.first } - minX).coerceAtLeast(1.0)
            val spanY = (xy.maxOf { it.second } - minY).coerceAtLeast(1.0)
            val s = minOf(box.width() / spanX, box.height() / spanY)
            val ox = box.left + (box.width() - spanX * s) / 2
            val oy = box.top + (box.height() - spanY * s) / 2
            fun x(i: Int) = (ox + (xy[i].first - minX) * s).toFloat()
            fun y(i: Int) = (oy + (xy[i].second - minY) * s).toFloat()
            val path = Path().apply {
                moveTo(x(0), y(0))
                for (i in 1 until xy.size) lineTo(x(i), y(i))
            }
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = width
            }
            if (clear) {
                c.drawPath(path, Paint(p).apply { this.color = Color.argb(90, 0, 0, 0); strokeWidth = width * 1.6f })
            }
            if (color != null) p.color = color else {
                p.color = Color.WHITE
                p.shader = LinearGradient(box.left, 0f, box.right, 0f, a[1], a[2], Shader.TileMode.CLAMP)
            }
            c.drawPath(path, p)
            if (ends) {
                val dot = Paint(Paint.ANTI_ALIAS_FLAG)
                dot.color = Color.rgb(74, 222, 154)
                c.drawCircle(x(0), y(0), width * 1.4f, dot)
                dot.color = a[2]
                c.drawCircle(x(xy.size - 1), y(xy.size - 1), width * 1.4f, dot)
            }
            return true
        }

        /** The lean protractor: how far to each side, on a track of 60° both ways. */
        private fun arc(left: Float, right: Float) {
            val box = RectF(180f, 426f, 900f, 1146f)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeWidth = 36f
                color = fill
            }
            c.drawArc(box, 210f, 120f, false, p)
            val l = left.coerceIn(0f, 60f)
            val r = right.coerceIn(0f, 60f)
            p.color = Color.WHITE
            p.shader = LinearGradient(box.left, 0f, box.right, 0f, a[1], a[2], Shader.TileMode.CLAMP)
            c.drawArc(box, 270f - l, l + r, false, p)
        }
    }

    private fun whole(km: Double) = if (km < 10) String.format(Locale.US, "%.1f", km) else String.format(Locale.US, "%,d", km.toInt())
    private fun km(km: Double) = whole(km) + " km"
    private fun date(t: Trip): LocalDate = Instant.ofEpochMilli(t.start).atZone(ZoneId.systemDefault()).toLocalDate()
    private fun speeds(e: com.th4rv4.zukinav.motion.RideMotion.Event) =
        if (e.fromKmh != null && e.toKmh != null) "${e.fromKmh} → ${e.toKmh} km/h" else null

    companion object {
        const val WIDTH = 1080
        const val HEIGHT = 1920

        /** How many routes fit on the roads slide. */
        const val MAX_ROADS = 35

        private const val LEFT = 72f
        private const val RIGHT = 1008f
        private const val ROW = 214f
        private val DAY_MONTH = DateTimeFormatter.ofPattern("d MMMM", Locale.US)
        private val WEEKDAY = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.US)
    }
}
