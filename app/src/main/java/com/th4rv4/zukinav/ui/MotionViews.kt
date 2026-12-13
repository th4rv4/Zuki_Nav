package com.th4rv4.zukinav.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import android.view.animation.DecelerateInterpolator
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private fun Context.dpf(v: Float) = v * resources.displayMetrics.density

/**
 * Lean angle: an arc over the top from 60° left to 60° right, upright in the
 * middle, with a dot at the deepest lean each side and the deeper of the
 * two in large numbers.
 */
class LeanArcView(ctx: Context) : View(ctx) {
    private val stroke = ctx.dpf(7f)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(3f) }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = ctx.dpf(10f) }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = ctx.dpf(12f); typeface = Typeface.DEFAULT_BOLD }
    private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = DashFonts.numbers }
    private val oval = RectF()

    private var left: Double? = null
    private var right: Double? = null

    // Fixed height whatever the parent asks for: a card's wrap-content would otherwise stretch it to the screen.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(context.dpf(300f).toInt(), widthMeasureSpec),
            resolveSize(context.dpf(190f).toInt(), heightMeasureSpec),
        )
    }

    /** Deepest lean each side in degrees; nulls show "--". */
    fun set(leftDeg: Double?, rightDeg: Double?) {
        left = leftDeg; right = rightDeg
        contentDescription = if (leftDeg == null || rightDeg == null) "No lean measured yet"
        else "Max lean ${leftDeg.toInt()} degrees left, ${rightDeg.toInt()} degrees right"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w * 0.36f, h * 0.62f)
        val cx = w / 2; val cy = r + context.dpf(26f)
        oval.set(cx - r, cy - r, cx + r, cy + r)
        // Track: the accent at upright, its end colour out to 60°.
        arc.shader = LinearGradient(cx - r, 0f, cx + r, 0f,
            intArrayOf(Palette.ACCENT_END, Palette.ACCENT, Palette.ACCENT_END), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        arc.alpha = 140
        canvas.drawArc(oval, 210f, 120f, false, arc)
        tick.color = Palette.MUTED
        for (deg in listOf(-45, -30, -15, 0, 15, 30, 45)) {
            val (x, y) = at(cx, cy, r - context.dpf(22f), deg.toDouble())
            canvas.drawText("${kotlin.math.abs(deg)}°", x, y + tick.textSize / 3, tick)
        }
        val l = left; val rt = right
        for ((deg, label) in listOf((l?.let { -it }) to (l?.let { "${it.toInt()}° L" }), rt to (rt?.let { "${it.toInt()}° R" }))) {
            if (deg == null || label == null) continue
            val a = deg.coerceIn(-60.0, 60.0)
            val (x, y) = at(cx, cy, r, a)
            dot.color = Palette.WARN
            canvas.drawCircle(x, y, context.dpf(7f), dot)
            ring.color = Palette.SURFACE
            canvas.drawCircle(x, y, context.dpf(7f), ring)
            val (lx, ly) = at(cx, cy, r + context.dpf(18f), a)
            mark.color = Palette.WARN
            canvas.drawText(label, lx, ly + mark.textSize / 3, mark)
        }
        val top = if (l == null || rt == null) null else maxOf(l, rt)
        val text = top?.let { "${it.toInt()}°" } ?: "--"
        digits.textSize = r * 0.62f
        val tw = digits.measureText(text)
        digits.shader = LinearGradient(cx - tw / 2, 0f, cx + tw / 2, 0f, Palette.ACCENT_MID, Palette.ACCENT_END, Shader.TileMode.CLAMP)
        canvas.drawText(text, cx, cy + digits.textSize * 0.25f, digits)
    }

    private fun at(cx: Float, cy: Float, r: Float, deg: Double): Pair<Float, Float> {
        val a = Math.toRadians(deg)
        return (cx + r * sin(a)).toFloat() to (cy - r * cos(a)).toFloat()
    }
}

/**
 * A g-force dial in the Ride tab's speedometer style: a 270° arc filling
 * through the accent colours with a soft glow, the value in large digits,
 * and a tick where "hard" starts.
 */
class GDialView(ctx: Context) : View(ctx) {
    private val stroke = ctx.dpf(8f)
    private fun strokePaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
    private val track = strokePaint()
    private val arc = strokePaint()
    private val glow = strokePaint().apply { maskFilter = BlurMaskFilter(ctx.dpf(6f), BlurMaskFilter.Blur.NORMAL) }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = ctx.dpf(2f); strokeCap = Paint.Cap.ROUND }
    private val digits = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = DashFonts.numbers }
    private val unit = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val oval = RectF()
    private var shown = 0f
    private var value: Double? = null
    private var animator: ValueAnimator? = null

    /** Top of the scale, g. */
    var max = 0.8f
    /** Where "hard" starts, g. */
    var hard = 0.4f

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    /** A square of about 130 dp, smaller if the space is narrower. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val want = context.dpf(130f).toInt()
        val size = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) want
        else min(want, MeasureSpec.getSize(widthMeasureSpec))
        setMeasuredDimension(size, size)
    }

    fun set(g: Double?, what: String) {
        value = g
        animator?.cancel()
        animator = ValueAnimator.ofFloat(shown, (g ?: 0.0).toFloat()).apply {
            duration = 450
            interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
        contentDescription = if (g == null) "$what not measured yet" else "$what ${String.format(Locale.US, "%.2f", g)} g"
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val size = min(w, h).toFloat()
        val pad = stroke + context.dpf(6f)
        val left = (w - size) / 2 + pad
        val top = (h - size) / 2 + pad
        oval.set(left, top, left + size - 2 * pad, top + size - 2 * pad)
        val shader = LinearGradient(oval.left, oval.bottom, oval.right, oval.top,
            intArrayOf(Palette.ACCENT, Palette.ACCENT_MID, Palette.ACCENT_END), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        arc.shader = shader
        glow.shader = shader
    }

    override fun onDraw(canvas: Canvas) {
        track.color = Palette.TRACK
        canvas.drawArc(oval, 135f, 270f, false, track)
        val sweep = 270f * (shown / max).coerceIn(0f, 1f)
        if (sweep > 0.5f) {
            glow.alpha = 150
            if (!Palette.isLight) canvas.drawArc(oval, 135f, sweep, false, glow)
            canvas.drawArc(oval, 135f, sweep, false, arc)
        }
        // Where "hard" starts.
        val a = Math.toRadians((135f + 270f * (hard / max)).toDouble())
        val r = oval.width() / 2
        val cx = oval.centerX(); val cy = oval.centerY()
        tickPaint.color = Palette.TEXT
        canvas.drawLine(
            (cx + (r - stroke) * cos(a)).toFloat(), (cy + (r - stroke) * sin(a)).toFloat(),
            (cx + (r + stroke) * cos(a)).toFloat(), (cy + (r + stroke) * sin(a)).toFloat(), tickPaint,
        )
        digits.color = Palette.TEXT
        digits.textSize = oval.height() * 0.30f
        val text = if (value == null) "--" else String.format(Locale.US, "%.2f", shown)
        canvas.drawText(text, cx, cy + digits.textSize * 0.33f, digits)
        unit.color = Palette.MUTED
        unit.textSize = oval.height() * 0.10f
        canvas.drawText("g", cx, cy + digits.textSize * 0.33f + unit.textSize * 1.8f, unit)
    }
}
