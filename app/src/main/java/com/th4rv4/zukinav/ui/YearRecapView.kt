package com.th4rv4.zukinav.ui

import android.app.Dialog
import android.graphics.Color
import android.graphics.Outline
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.LinearLayout
import com.th4rv4.zukinav.R
import com.th4rv4.zukinav.fuel.FuelStore
import com.th4rv4.zukinav.motion.MotionStore
import com.th4rv4.zukinav.motion.RideMotion
import com.th4rv4.zukinav.trips.RouteStore
import com.th4rv4.zukinav.trips.TripStore
import com.th4rv4.zukinav.trips.YearRecap
import kotlin.math.abs

/**
 * The Year Recap, full screen: tap or swipe through the slides, and share or
 * save any of them, or all at once.
 */
class YearRecapView private constructor(
    private val host: MainActivity,
    private val recap: YearRecap,
    private val image: YearImage,
    private val slides: List<YearRecap.Slide>,
) {
    private val ui = host.ui
    private val prefs = host.prefs
    private var at = 0
    private val dialog = Dialog(ui.ctx, if (Palette.isLight) R.style.Theme_ZukiNav_Light else R.style.Theme_ZukiNav)
    private val marks = slides.map { View(ui.ctx) }
    private val preview = ImageView(ui.ctx)
    private val topSpeed = ui.button("", Ui.Btn.SECONDARY, 44) {
        prefs.setShareShows(TOP_SPEED, !prefs.shareShows(TOP_SPEED, false))
        refresh()
    }

    private fun render(slide: YearRecap.Slide, scale: Float = 1f) =
        image.render(slide, prefs.yearBackground, prefs.shareShows(TOP_SPEED, false), scale)

    private fun refresh() {
        val slide = slides[at]
        marks.forEachIndexed { i, v -> v.background = ui.rounded(if (i <= at) Palette.ACCENT_SOFT else Palette.TRACK, 2) }
        preview.setImageBitmap(render(slide, 0.75f))
        // Something to see the transparent one against.
        preview.setBackgroundColor(if (prefs.yearBackground == ShareImage.BG_TRANSPARENT) Color.rgb(58, 62, 74) else 0)
        preview.contentDescription = "Slide ${at + 1} of ${slides.size}, ${recap.year} recap"
        topSpeed.text = if (prefs.shareShows(TOP_SPEED, false)) "Hide Top Speed" else "Add Top Speed"
        topSpeed.visibility = if (slide == YearRecap.Slide.RIDING) View.VISIBLE else View.GONE
    }

    private fun go(step: Int) {
        val next = (at + step).coerceIn(0, slides.size - 1)
        if (next == at) return
        at = next
        refresh()
    }

    private fun open() {
        val header = LinearLayout(ui.ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            marks.forEach { addView(it, LinearLayout.LayoutParams(0, ui.dp(3), 1f).apply { marginEnd = ui.dp(5) }) }
            addView(ui.text("✕", 18f, Palette.TEXT).apply {
                setPadding(ui.dp(12), ui.dp(8), ui.dp(6), ui.dp(8))
                contentDescription = "Close"
                isClickable = true
                setOnClickListener { dialog.dismiss() }
            })
        }
        setUpPreview()
        val background = ui.segmented(listOf("Transparent", "Dark", "Light"), prefs.yearBackground, fill = true) {
            prefs.yearBackground = it
            refresh()
        }
        val save = ui.button("Save", Ui.Btn.SECONDARY, 48) {
            val ok = ShareImage.save(host, render(slides[at]), "zuki-nav-${recap.year}-${at + 1}")
            host.toast(if (ok) "Saved to Pictures/Zuki Nav" else "Couldn't save the image")
        }
        val all = ui.button("Share All", Ui.Btn.SECONDARY, 48) { shareAll() }
        val share = ui.button("Share", Ui.Btn.PRIMARY, 48) {
            if (!ShareImage.share(host, render(slides[at]))) host.toast("Couldn't make the image")
        }
        val page = LinearLayout(ui.ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
            val wide = ViewGroup.LayoutParams.MATCH_PARENT
            val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
            addView(header, LinearLayout.LayoutParams(wide, wrap))
            addView(preview, LinearLayout.LayoutParams(wide, 0, 1f).apply { topMargin = ui.dp(6); bottomMargin = ui.dp(12) })
            addView(topSpeed, LinearLayout.LayoutParams(wide, ui.dp(44)).apply { bottomMargin = ui.dp(10) })
            addView(background, LinearLayout.LayoutParams(wide, wrap).apply { bottomMargin = ui.dp(10) })
            addView(ui.hstack(10, save, all, share, weighted = true), LinearLayout.LayoutParams(wide, wrap))
        }
        // Clear of the status and navigation bars.
        page.setOnApplyWindowInsetsListener { v, insets ->
            val (top, bottom) = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { it.top to it.bottom }
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop to insets.systemWindowInsetBottom
            }
            v.setPadding(ui.dp(16), top + ui.dp(8), ui.dp(16), bottom + ui.dp(12))
            insets
        }
        page.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(12))
        dialog.setContentView(page)
        refresh()
        dialog.show()
        // The status bar in the page's colour, as on the other screens.
        dialog.window?.let { host.styleSystemBars(Palette.isLight, it) }
    }

    private fun setUpPreview() {
        preview.scaleType = ImageView.ScaleType.FIT_CENTER
        preview.clipToOutline = true
        // Rounds the slide itself, which sits centred in the space it's given.
        preview.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                val w = minOf(v.width, v.height * YearImage.WIDTH / YearImage.HEIGHT)
                val h = w * YearImage.HEIGHT / YearImage.WIDTH
                val x = (v.width - w) / 2
                val y = (v.height - h) / 2
                o.setRoundRect(x, y, x + w, y + h, ui.dp(20).toFloat())
            }
        }
        var downX = 0f
        preview.isClickable = true
        // What a screen reader's double tap does.
        preview.setOnClickListener { go(1) }
        preview.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downX = e.x
                MotionEvent.ACTION_UP -> {
                    val moved = e.x - downX
                    go(
                        when {
                            abs(moved) > ui.dp(40) -> if (moved < 0) 1 else -1
                            e.x < v.width / 3f -> -1
                            else -> 1
                        },
                    )
                }
            }
            true
        }
    }

    /** Several full-size images take a moment, so they're made off the main thread. */
    private fun shareAll() {
        host.toast("Getting your slides ready")
        Thread {
            val uris = slides.mapIndexedNotNull { i, s -> ShareImage.forSharing(host, render(s), "zuki-nav-${recap.year}-${i + 1}.png") }
            host.runOnUiThread {
                if (host.isFinishing || host.isDestroyed) return@runOnUiThread
                if (uris.size < slides.size) host.toast("Couldn't make the images") else ShareImage.shareAll(host, uris)
            }
        }.start()
    }

    companion object {
        /** Shared with Month Recap's switch; off until the rider turns it on. */
        private const val TOP_SPEED = "recap_top"

        private var loading = false

        /** Reads the year's rides, routes and motion readings off the main thread, then opens the slides. */
        fun show(host: MainActivity, year: Int) {
            if (loading) return
            loading = true
            Thread {
                val made = try {
                    make(host, year)
                } catch (e: Exception) {
                    com.th4rv4.zukinav.util.AppLog.d("Trips", "Could not make the year recap: $e")
                    null
                }
                host.runOnUiThread {
                    loading = false
                    if (host.isFinishing || host.isDestroyed) return@runOnUiThread
                    if (made == null) host.toast("Couldn't make the recap") else made().open()
                }
            }.start()
        }

        /** Everything the slides need; the views themselves are made on the main thread. */
        private fun make(host: MainActivity, year: Int): (() -> YearRecapView)? {
            val all = TripStore.all(host)
            val motion = YearRecap.tripsOf(all, year).mapNotNull { t ->
                val lines = MotionStore.read(host, t.id)
                // One ride's file that can't be read shouldn't cost the whole recap.
                try {
                    if (lines.isEmpty()) null else t.id to YearRecap.Motion(RideMotion.parse(lines), RideMotion.events(lines))
                } catch (e: Exception) {
                    null
                }
            }.toMap()
            val recap = YearRecap.of(all, year, motion, FuelStore.refills(host)) ?: return null
            // The Trips list's short versions are plenty for the small doodles.
            val routed = recap.trips.asSequence().filter { RouteStore.has(host, it.id) && RouteStore.thumb(host, it).size >= 2 }
                .take(YearImage.MAX_ROADS).toList()
            val hero = routed.firstOrNull()?.let { RouteStore.points(host, it) }.orEmpty()
            val biggest = if (routed.firstOrNull()?.id == recap.biggest.id) hero else emptyList()
            val accent = host.prefs.accent
            val image = YearImage(recap, routed.map { RouteStore.thumb(host, it) }, hero, biggest) { light -> Accents.resolve(host, accent, light) }
            return { YearRecapView(host, recap, image, recap.slides(routed.size)) }
        }
    }
}
