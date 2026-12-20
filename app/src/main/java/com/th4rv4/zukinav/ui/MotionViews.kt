package com.th4rv4.zukinav.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

private fun Context.dpf(v: Float) = v * resources.displayMetrics.density

/**
 * A small lean gauge for the Lean card: an arc over the top from 60° left to
 * 60° right, with a dot at the deepest lean each side.
 */
class MiniLeanArcView(ctx: Context) : View(ctx) {
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(4f); strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dpf(2f) }
    private val oval = RectF()

    private var left: Double? = null
    private var right: Double? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dpf(84f).toInt(), context.dpf(40f).toInt())
    }

    /** Deepest lean each side in degrees; nulls draw the arc alone. */
    fun set(leftDeg: Double?, rightDeg: Double?) {
        left = leftDeg; right = rightDeg
        contentDescription = if (leftDeg == null || rightDeg == null) "No lean measured yet"
        else "Max lean ${leftDeg.toInt()} degrees left, ${rightDeg.toInt()} degrees right"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val cx = w / 2; val r = context.dpf(34f); val cy = context.dpf(38f)
        oval.set(cx - r, cy - r, cx + r, cy + r)
        arc.shader = LinearGradient(cx - r, 0f, cx + r, 0f,
            intArrayOf(Palette.ACCENT_END, Palette.ACCENT, Palette.ACCENT_END), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        arc.alpha = 140
        canvas.drawArc(oval, 210f, 120f, false, arc)
        for (deg in listOfNotNull(left?.let { -it }, right)) {
            val a = Math.toRadians(deg.coerceIn(-60.0, 60.0))
            val x = (cx + r * sin(a)).toFloat(); val y = (cy - r * cos(a)).toFloat()
            dot.color = Palette.WARN
            canvas.drawCircle(x, y, context.dpf(3.5f), dot)
            ring.color = Palette.SURFACE
            canvas.drawCircle(x, y, context.dpf(3.5f), ring)
        }
    }
}
