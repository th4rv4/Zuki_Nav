package com.th4rv4.zukinav.ui

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import com.th4rv4.zukinav.thermal.ThermalSession
import kotlin.math.min

/** Shared scale for the thermal views: 20 to 130 °C, stretched if a reading goes past it. */
private object HeatScale {
    const val MIN = 20
    const val MAX = 130
    val stops = floatArrayOf(0f, 0.38f, 0.7f, 0.82f, 1f)
    val colors get() = intArrayOf(EngineHeatView.COLD, EngineHeatView.NORMAL, EngineHeatView.NORMAL, EngineHeatView.WARM, EngineHeatView.HOT)
}

/**
 * Big engine temperature gauge for the Thermals tab: a 270° arc in the
 * cold-to-hot colours with a glowing marker at the reading, and the number in
 * the middle in [numberColor].
 */
class ThermalGaugeView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val stroke = 12 * d
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(8 * d, BlurMaskFilter.Blur.NORMAL) }
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = DashFonts.numbers
    }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        letterSpacing = 0.2f
    }
    private val oval = RectF()
    private var tempC: Int? = null
    /** Set when showing the last ride, not a live reading: lights the arc up to it and says so under the number. */
    private var caption: String? = null
    var numberColor = Color.WHITE

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun set(c: Int?, color: Int) {
        tempC = c
        caption = null
        numberColor = color
        contentDescription = c?.let { "Engine $it degrees Celsius" } ?: "Engine temperature: bike not connected"
        invalidate()
    }

    /** The bike is off: the last ride's hottest point, with [label] (e.g. "Last ride's max") under it. */
    fun setLast(c: Int, label: String) {
        tempC = c
        caption = label
        numberColor = Palette.TEXT_SOFT
        contentDescription = "Bike not connected. $label: $c degrees Celsius"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val size = min(width.toFloat(), height * 1.18f)
        val r = size / 2 - stroke
        val cx = width / 2f
        val cy = r + stroke
        oval.set(cx - r, cy - r, cx + r, cy + r)
        // Gradient around the arc: SweepGradient would start at 3 o'clock, so a
        // left-to-right linear one reads the same on a gauge that opens at the bottom.
        arc.shader = LinearGradient(cx - r, 0f, cx + r, 0f, HeatScale.colors, HeatScale.stops, Shader.TileMode.CLAMP)
        val t = tempC
        val top = maxOf(HeatScale.MAX, (t ?: 0) + 5)
        val frac = if (t == null) 0f else ((t - HeatScale.MIN).toFloat() / (top - HeatScale.MIN)).coerceIn(0f, 1f)
        if (caption != null) {
            // Last ride: lit up to its hottest point, dim beyond.
            arc.alpha = 60
            canvas.drawArc(oval, 135f, 270f, false, arc)
            arc.alpha = 235
            canvas.drawArc(oval, 135f, 270f * frac, false, arc)
        } else {
            arc.alpha = if (t == null) 60 else 235
            canvas.drawArc(oval, 135f, 270f, false, arc)
        }

        if (t != null) {
            val angle = Math.toRadians((135 + 270 * frac).toDouble())
            val x = cx + r * Math.cos(angle).toFloat()
            val y = cy + r * Math.sin(angle).toFloat()
            if (!Palette.isLight) {
                dotGlow.color = Color.WHITE
                canvas.drawCircle(x, y, stroke * 0.75f, dotGlow)
            }
            dot.color = if (Palette.isLight) Palette.TEXT else Color.WHITE
            canvas.drawCircle(x, y, stroke * 0.55f, dot)
        }
        number.color = if (t == null) Palette.MUTED else numberColor
        number.textSize = r * 0.62f
        canvas.drawText(t?.toString() ?: "--", cx, cy + number.textSize * 0.32f, number)
        unit.color = Palette.MUTED
        unit.textSize = 11 * d
        canvas.drawText("°C", cx, cy + number.textSize * 0.32f + 18 * d, unit)
        caption?.let {
            unit.textSize = 12 * d
            val spacing = unit.letterSpacing
            unit.letterSpacing = 0f
            canvas.drawText(it, cx, cy + number.textSize * 0.32f + 38 * d, unit)
            unit.letterSpacing = spacing
        }
    }
}

/**
 * Temp Monitor: engine temperature over the last 30 minutes as a line, with
 * the rider's warm-up and heat limits as dashed lines.
 */
class TempGraphView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * d
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val limit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * d
        pathEffect = DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = 10 * d
    }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 12 * d
    }
    // The scale: temperatures down the left with faint grid lines, times along the bottom.
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f * d }
    private val scale = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10 * d }
    private var samples: List<ThermalSession.Sample> = emptyList()
    private var warmC = 0
    private var hotC = 0

    fun set(s: List<ThermalSession.Sample>, warm: Int, hot: Int) {
        samples = s
        warmC = warm
        hotC = hot
        contentDescription = if (s.isEmpty()) "No engine readings yet" else
            "Engine temperature over the last ${((s.last().at - s.first().at) / 60_000) + 1} minutes"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (samples.size < 2) {
            empty.color = Palette.MUTED
            canvas.drawText("Readings appear here while you ride", w / 2, h / 2, empty)
            return
        }
        val temps = samples.map { it.tempC }
        // Zoomed to the readings: a limit only widens the graph when it's within 15° of
        // them. One far away (Hot 150 on a 97° ride) is noted with an arrow instead.
        val near = 15
        val showHot = hotC > 0 && hotC <= temps.max() + near
        val showWarm = warmC > 0 && warmC >= temps.min() - near
        var lo = minOf(temps.min(), if (showWarm) warmC else Int.MAX_VALUE) - 5
        var hi = maxOf(temps.max(), if (showHot) hotC else 0) + 5
        if (hi - lo < 20) { hi += 10; lo -= 10 }
        val t0 = samples.first().at
        val span = (samples.last().at - t0).coerceAtLeast(1).toFloat()
        // Room above the top for a limit's label, so "Hot 150" isn't cut off at the edge,
        // on the left for the temperatures and at the bottom for the times.
        val topPad = label.textSize + 6 * d
        val bottomPad = scale.textSize + 8 * d
        val left = scale.measureText("000°") + 6 * d
        val plotH = h - topPad - bottomPad
        fun yf(c: Float) = topPad + plotH * (1 - (c - lo) / (hi - lo).toFloat())
        fun y(c: Int) = yf(c.toFloat())
        fun x(at: Long) = left + (at - t0) / span * (w - left)

        // Temperature steps: the finest that keeps labels at least 16 dp apart, so a
        // very hot summer ride (or a high Hot limit) widens the steps instead of crowding them.
        val step = listOf(10, 20, 25, 50, 100).firstOrNull { plotH * it / (hi - lo) >= 16 * d } ?: 100
        scale.color = Palette.MUTED
        scale.textAlign = Paint.Align.LEFT
        grid.color = Accents.withAlpha(Palette.TEXT, 0x16)
        var mark = (lo / step + 1) * step
        while (mark < hi) {
            val yy = y(mark)
            if (yy > topPad - 2 * d && yy < topPad + plotH + 2 * d) {
                canvas.drawLine(left, yy, w, yy, grid)
                canvas.drawText("$mark°", 0f, yy + scale.textSize / 3, scale)
            }
            mark += step
        }
        // Start, middle and end times.
        val fmt = java.text.SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", java.util.Locale.US)
        val ty = h - 2 * d
        for ((frac, align) in listOf(0f to Paint.Align.LEFT, 0.5f to Paint.Align.CENTER, 1f to Paint.Align.RIGHT)) {
            scale.textAlign = align
            canvas.drawText(fmt.format(java.util.Date(t0 + (span * frac).toLong())), left + (w - left) * frac, ty, scale)
        }

        fun limitLine(c: Int, color: Int, text: String, atLeft: Boolean = false) {
            if (c <= 0) return
            limit.color = color
            val yy = y(c)
            canvas.drawLine(left, yy, w, yy, limit)
            label.color = color
            label.textAlign = if (atLeft) Paint.Align.LEFT else Paint.Align.RIGHT
            canvas.drawText(text, if (atLeft) left + 2 * d else w - 2 * d, yy - 4 * d, label)
        }
        if (showHot) limitLine(hotC, EngineHeatView.HOT, "Hot $hotC")
        // Limits set close together: the Warm-Up label moves to the left so the two don't overlap.
        val close = showHot && showWarm && y(warmC) - y(hotC) < label.textSize + 6 * d
        if (showWarm) limitLine(warmC, EngineHeatView.COLD, "Warm-Up $warmC", atLeft = close)
        // Limits off the graph: just their label, with an arrow pointing where they are.
        label.textAlign = Paint.Align.RIGHT
        if (hotC > 0 && !showHot) {
            label.color = EngineHeatView.HOT
            canvas.drawText("Hot $hotC ↑", w - 2 * d, topPad - 4 * d, label)
        }
        if (warmC > 0 && !showWarm) {
            label.color = EngineHeatView.COLD
            canvas.drawText("Warm-Up $warmC ↓", w - 2 * d, topPad + plotH - 4 * d, label)
        }

        // The dash sends whole degrees, which draws as steps. Average the readings into
        // one point per few dp, then join them with gentle curves.
        val buckets = ((w - left) / (6 * d)).toInt().coerceAtLeast(2)
        val sums = DoubleArray(buckets)
        val counts = IntArray(buckets)
        val times = LongArray(buckets)
        for (s in samples) {
            val b = (((s.at - t0) / span) * (buckets - 1)).toInt().coerceIn(0, buckets - 1)
            sums[b] += s.tempC.toDouble(); counts[b]++; times[b] += s.at - t0
        }
        val pts = (0 until buckets).filter { counts[it] > 0 }
            .map { x(t0 + times[it] / counts[it]) to (sums[it] / counts[it]).toFloat() }
        // A light moving average over neighbours takes out the last of the steps.
        val smooth = pts.indices.map { i ->
            val from = maxOf(0, i - 2); val to = minOf(pts.lastIndex, i + 2)
            pts[i].first to (from..to).map { pts[it].second }.average().toFloat()
        }
        val path = Path()
        smooth.forEachIndexed { i, (px, c) ->
            val py = yf(c)
            if (i == 0) { path.moveTo(px, py); return@forEachIndexed }
            val (qx, qc) = smooth[i - 1]
            val mx = (qx + px) / 2
            path.cubicTo(mx, yf(qc), mx, py, px, py)
        }
        val area = Path(path).apply {
            lineTo(smooth.last().first, topPad + plotH)
            lineTo(smooth.first().first, topPad + plotH)
            close()
        }
        fill.shader = LinearGradient(0f, 0f, 0f, h, Accents.withAlpha(Palette.ACCENT_MID, 0x40), Accents.withAlpha(Palette.ACCENT_MID, 0), Shader.TileMode.CLAMP)
        canvas.drawPath(area, fill)
        line.color = Palette.ACCENT_MID
        canvas.drawPath(path, line)
    }
}

/**
 * [TripHeatBarsView] that swipes sideways to older rides. It opens on the
 * newest ones, at the right, and keeps its place when rides are added at
 * either end.
 */
class TripBarsScroller(ctx: Context, what: String, suffix: String = "") : android.widget.HorizontalScrollView(ctx) {
    val bars = TripHeatBarsView(ctx, what, suffix)
    private var laidOut = 0

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        // The bars fade out on a side that has more of them.
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength((20 * ctx.resources.displayMetrics.density).toInt())
        addView(bars, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
    }

    fun toNewest() { post { scrollTo(bars.width, 0) } }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        bars.viewport = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (bars.width != laidOut) {
            val x = scrollX + bars.width - laidOut
            laidOut = bars.width
            scrollTo(x, 0)
        }
    }
}

/**
 * One bar per ride, oldest first: its highest engine temperature, or [what]
 * else is shown. Tapping a bar calls [onPick] with its index. [suffix] goes
 * after each bar's number, e.g. "°".
 */
class TripHeatBarsView(ctx: Context, private val what: String, private val suffix: String) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = DashFonts.numbers
        textSize = 11 * d
    }
    private val rect = RectF()
    private var values: List<Int> = emptyList()
    private var colorOf: (Int) -> Int = { Palette.ACCENT_MID }
    var onPick: ((Int) -> Unit)? = null
    /** The width on screen; the bars run wider than this once there are more than fit. */
    var viewport = 0
        set(v) { if (field != v) { field = v; requestLayout() } }
    /** The bar whose trip the page is showing: outlined, the rest dimmed. Null: none picked. */
    var selected: Int? = null
        set(v) { field = v; invalidate() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun set(v: List<Int>, color: (Int) -> Int) {
        if (v.size != values.size) requestLayout()
        values = v
        colorOf = color
        contentDescription = "$what, last rides: " + v.takeLast(FIT).joinToString { "$it degrees" }
        invalidate()
    }

    /** Up to [FIT] bars share the width. With more, half of the next one shows, so it's clear there are older rides. */
    private fun barWidth(): Float {
        val gap = 8 * d
        return if (values.size <= FIT) (viewport - gap * (values.size - 1)) / values.size.coerceAtLeast(1)
        else (viewport - gap * FIT) / (FIT + 0.5f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val all = values.size * (barWidth() + 8 * d) - 8 * d
        setMeasuredDimension(maxOf(viewport, all.toInt()), getDefaultSize(suggestedMinimumHeight, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        if (values.isEmpty()) return
        val gap = 8 * d
        val w = barWidth()
        val top = 16 * d
        val lo = (values.min() - 15).coerceAtLeast(0)
        val hi = values.max()
        values.forEachIndexed { i, v ->
            val frac = ((v - lo).toFloat() / (hi - lo).coerceAtLeast(1)).coerceIn(0.15f, 1f)
            val left = i * (w + gap)
            val barTop = top + (height - top) * (1 - frac)
            rect.set(left, barTop, left + w, height.toFloat())
            val sel = selected
            val dim = sel != null && sel != i
            bar.shader = LinearGradient(0f, barTop, 0f, height.toFloat(), colorOf(v), Palette.ACCENT, Shader.TileMode.CLAMP)
            bar.alpha = if (dim) 90 else 255
            canvas.drawRoundRect(rect, 5 * d, 5 * d, bar)
            if (sel == i) {
                ring.color = Palette.TEXT
                ring.strokeWidth = 2 * d
                rect.set(maxOf(d, rect.left - 3 * d), rect.top - 3 * d, minOf(width - d, rect.right + 3 * d), height - d)
                canvas.drawRoundRect(rect, 7 * d, 7 * d, ring)
            }
            label.color = if (sel == i) Palette.TEXT else Palette.MUTED
            label.alpha = if (dim) 140 else 255
            canvas.drawText(v.toString() + suffix, left + w / 2, barTop - (if (sel == i) 7 else 4) * d, label)
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (values.isEmpty() || onPick == null) return false
        if (e.action == MotionEvent.ACTION_UP) {
            val gap = 8 * d
            val i = (e.x / (barWidth() + gap)).toInt().coerceIn(0, values.size - 1)
            performClick()
            onPick?.invoke(i)
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    companion object {
        /** How many bars fit on screen at once. */
        const val FIT = 8
    }
}
