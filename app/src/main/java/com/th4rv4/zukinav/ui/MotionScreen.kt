package com.th4rv4.zukinav.ui

import android.graphics.LinearGradient
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.th4rv4.zukinav.R
import com.th4rv4.zukinav.motion.MotionRecorder
import com.th4rv4.zukinav.motion.MotionStore
import com.th4rv4.zukinav.motion.RideMotion
import com.th4rv4.zukinav.trips.Trip
import com.th4rv4.zukinav.trips.TripFormat
import com.th4rv4.zukinav.trips.TripStore
import com.th4rv4.zukinav.util.Places
import java.util.Locale

/**
 * Motion: how far the bike leaned and how hard it braked and sped up, from
 * the phone's motion sensors and GPS, on the last ride and recent ones, with
 * how well the measuring went.
 */
class MotionScreen(host: MainActivity) : Screen(host) {

    private val leanArc = MiniLeanArcView(ui.ctx)
    private val leanCard = StatCard(R.drawable.ic_lean, Palette.ACCENT_MID, "Lean", accessory = leanArc, gradient = true)
    private val cornerCard = StatCard(R.drawable.ic_corner, Palette.WARN, "Cornering")
    private val brakeCard = StatCard(R.drawable.ic_brake, Palette.DANGER, "Braking")
    private val accelCard = StatCard(R.drawable.ic_launch, Palette.OK, "Acceleration")
    private val barsScroller = TripBarsScroller(ui.ctx, "Max lean", "°")
    private val bars = barsScroller.bars
    private var barTrips: List<Trip> = emptyList()
    private val health = ui.vstack(8)
    /** Lean and Cornering on top, Braking and Acceleration under them. */
    private val gCard: LinearLayout
    private val barsCard: LinearLayout
    private val healthCard: LinearLayout
    private val offNote = ui.text(
        "Turn on Lean & G-Force below to see how far you lean and how hard you brake on each ride. " +
            "The phone can be in your pocket, a bag or on a mount.",
        13f, Palette.MUTED,
    )
    private val emptyNote = ui.text("Ride with Lean & G-Force on and your lean and g-force show here after the ride.", 13f, Palette.MUTED)
    /** Lean & G-Force is on, but there is no trip to save it with. */
    private val noTripsNote = ui.text("Record Trips is off, so nothing is measured. Turn it on in Trips.", 13f, Palette.WARN)
    private val motionRow = ui.switchRow(
        "Lean & G-Force",
        "Works out lean angle, cornering and hard braking from the phone's motion sensors and GPS. Pocket, bag or mount all work. " +
            "With Record Route on too, they show on the trip's map. Keeps the phone awake while the bike is on. Needs location, allowed all the time.",
        prefs.motion && Places.hasPermission(host),
    ) { on -> setMotion(on) }
    private val motionSwitch = motionRow.getChildAt(motionRow.childCount - 1) as Switch
    private val rawRow = ui.switchRow(
        "Save Raw Readings For Testing",
        "Writes sensor and GPS readings to a separate diagnostic file for this ride. No location history is stored. Needs Lean & G-Force on.",
        prefs.motionRaw,
    ) { on ->
        prefs.motionRaw = on
        MotionRecorder.rawChanged()
        host.toast(when {
            !on -> "Raw readings are off"
            !prefs.motion -> "Turn on Lean & G-Force too, to save raw readings"
            else -> "Raw readings will be saved while a ride is measured"
        })
    }
    private var syncing = false
    private var lastTrip: Trip? = null
    private var brakeTrip: Trip? = null
    /** A bar the rider tapped: the page shows that ride until it's tapped again or the tab is left. */
    private var picked: Trip? = null
    private val healthWhich = ui.text("Last ride", 11f, Palette.MUTED)
    private val pickNote = ui.text("", 11f, Palette.MUTED)
    private val openRide = ui.text("Open Ride ›", 12f, Palette.ACCENT_SOFT, Ui.Weight.MEDIUM).apply {
        visibility = View.GONE
        setPadding(ui.dp(8), ui.dp(4), 0, ui.dp(4))
        setOnClickListener { picked?.let { host.showTrip(it.id) } }
    }
    /** Shown only while a bar is picked: which ride it is, and a way into it. */
    private val pickRow = LinearLayout(ui.ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        addView(pickNote, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(openRide)
    }
    private var accelTrip: Trip? = null

    private val changed: () -> Unit = { render() }

    override val view: View

    init {
        leanCard.card.setOnClickListener { lastTrip?.let { host.showTrip(it.id) } }
        cornerCard.card.setOnClickListener { lastTrip?.let { host.showTrip(it.id) } }
        brakeCard.card.setOnClickListener { brakeTrip?.let { host.showTrip(it.id) } }
        accelCard.card.setOnClickListener { accelTrip?.let { host.showTrip(it.id) } }
        gCard = ui.vstack(12, pair(leanCard.card, cornerCard.card), pair(brakeCard.card, accelCard.card))

        barsCard = ui.card(
            ui.text("Recent Rides", 15f, Palette.TEXT, Ui.Weight.MEDIUM),
            barsScroller,
            pickRow,
            gapDp = 10,
        )
        barsScroller.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(80))
        bars.onPick = { i ->
            barTrips.getOrNull(i)?.let { t -> picked = if (picked?.id == t.id) null else t }
            render()
        }

        healthCard = ui.card(
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("How It's Doing", 15f, Palette.TEXT, Ui.Weight.MEDIUM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(healthWhich)
            },
            health,
            gapDp = 10,
        )

        view = host.page(
            host.bikeHeader(MainActivity.BIKE_MOTION),
            betaRow(),
            offNote,
            noTripsNote,
            emptyNote,
            gCard,
            barsCard,
            ui.sectionHeader(R.drawable.ic_sec_gauge, "Motion Settings"),
            ui.listCard(motionRow, rawRow),
            healthCard,
            ui.infoNote("How Lean Is Worked Out") {
                host.showInfo(
                    "Lean & G-Force",
                    "Lean comes from how fast the bike turns and how fast it goes, the same physics that sets how far a bike has to lean in a corner. " +
                        "That's averaged with the sideways push the phone feels, so a twist in the seat doesn't count as lean. " +
                        "Turning is measured around the real-world vertical, so the phone can sit any way in a pocket, a bag or on a mount.\n\n" +
                        "Nothing is worked out below 15 km/h or while GPS is weak. Head checks and body movement are left out when they don't match the turn GPS saw, " +
                        "and braking or acceleration only counts when the phone felt the push and GPS or the dash saw the speed really change. Braking counts from 0.40 g, or 0.34 g if you hold it for a second and a half, and acceleration from 0.30 g.\n\n" +
                        "It's the lean the physics needs, not a measurement of the bike itself: tyre width and hanging off can make the real angle differ by a few degrees. " +
                        "It's the same from ride to ride, so your own rides compare fairly.\n\n" +
                        "Lateral g is worked out from the lean (the tangent of the angle), so it's the same estimate shown another way, not a second measurement.",
                )
            },
        )
    }

    /** BETA, with a word on what that means here. */
    private fun betaRow() = LinearLayout(ui.ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ui.dp(4), 0, ui.dp(4), 0)
        addView(ui.pill("BETA", Palette.ACCENT_SOFT, Palette.ACCENT_BG), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { marginEnd = ui.dp(10) })
        addView(
            ui.text("Still being fine-tuned, so take the numbers as a guide.", 13f, Palette.MUTED),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
    }

    override fun onShow() {
        // A picked ride stays when coming back from it, and clears otherwise.
        val back = host.cameBackFromTrip()
        if (!back) picked = null
        TripStore.addListener(changed)
        if (!host.askingLocation) showSwitch(prefs.motion && Places.hasPermission(host))
        render()
        if (!back) barsScroller.toNewest()
    }

    override fun onHide() {
        TripStore.removeListener(changed)
    }

    private fun render() {
        val on = prefs.motion
        val rides = recent()
        val last = rides.firstOrNull()
        lastTrip = last?.first
        offNote.visibility = if (on) View.GONE else View.VISIBLE
        noTripsNote.visibility = if (on && !prefs.recordTrips) View.VISIBLE else View.GONE
        emptyNote.visibility = if (on && prefs.recordTrips && last == null) View.VISIBLE else View.GONE
        listOf(gCard, healthCard).forEach { it.visibility = if (last == null) View.GONE else View.VISIBLE }
        barsCard.visibility = if (rides.size >= 2) View.VISIBLE else View.GONE
        if (last == null) return
        barTrips = rides.map { it.first }.reversed()
        bars.set(rides.map { it.second.maxLeanDeg.toInt() }.reversed()) { Palette.ACCENT_END }

        // A tapped bar: everything shows that ride; otherwise the last ride.
        val chosen = picked?.let { p -> rides.firstOrNull { it.first.id == p.id } }
        picked = chosen?.first
        bars.selected = chosen?.let { c -> barTrips.indexOfFirst { it.id == c.first.id } }
        openRide.visibility = if (chosen != null) View.VISIBLE else View.GONE
        val shown = chosen ?: last
        val (trip, m) = shown
        lastTrip = trip
        pickNote.text = chosen?.let { "Showing ${TripFormat.title(it.first)} · ${TripFormat.day(it.first.start)}" } ?: ""
        pickRow.visibility = if (chosen != null) View.VISIBLE else View.GONE
        healthWhich.text = if (chosen != null) "That ride" else "Last ride"
        // Lean and cornering are the shown ride's own; braking and acceleration are below.
        val rideWhen = (if (chosen != null) "That ride" else "Last ride") + " · " + TripFormat.day(trip.start)
        val leaned = m.maxLeanDeg.takeIf { it > 0 }
        leanArc.set(m.leftDeg.takeIf { leaned != null }, m.rightDeg.takeIf { leaned != null })
        leanCard.set(leaned?.let { "${it.toInt()}°" } ?: "--", leaned?.let { "${m.leftDeg.toInt()}° L · ${m.rightDeg.toInt()}° R" }, rideWhen)
        cornerCard.set(leaned?.let { String.format(Locale.US, "%.2f g", m.cornerG) } ?: "--", leaned?.let { "From ${it.toInt()}° of lean" }, rideWhen)
        if (chosen != null) {
            // That ride's own hardest, or nothing if it had none.
            brakeTrip = trip.takeIf { m.brakes > 0 }; accelTrip = trip.takeIf { m.accels > 0 }
            brakeCard.setG(m.brakeG.takeIf { m.brakes > 0 }, speedOf(brakeTrip, true), if (m.brakes > 0) hardWhen(trip, m.brakes) else "None on this ride")
            accelCard.setG(m.accelG.takeIf { m.accels > 0 }, speedOf(accelTrip, false), if (m.accels > 0) hardWhen(trip, m.accels) else "None on this ride")
        } else {
            // Each card shows the latest ride that had a hard one, so a calm ride doesn't blank them.
            val brake = rides.firstOrNull { it.second.brakes > 0 }
            val accel = rides.firstOrNull { it.second.accels > 0 }
            brakeTrip = brake?.first; accelTrip = accel?.first
            brakeCard.setG(brake?.second?.brakeG, speedOf(brake?.first, true), hardWhen(brake?.first, brake?.second?.brakes ?: 0))
            accelCard.setG(accel?.second?.accelG, speedOf(accel?.first, false), hardWhen(accel?.first, accel?.second?.accels ?: 0))
        }

        health.removeAllViews()
        fun line(k: String, v: String) = health.addView(
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(ui.text(k, 13f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.text(v, 13f, Palette.TEXT, Ui.Weight.MEDIUM))
            },
        )
        line("Sensors", "${m.hz.toInt()} readings a second, " + when (m.gaps) {
            0 -> "no pauses"
            1 -> "1 pause"
            else -> "${m.gaps} pauses"
        })
        line("Forward", when {
            m.forwardAfterS == null -> "Not learned yet"
            m.relearns == 0 -> "Learned in ${m.forwardAfterS} s"
            else -> "Learned in ${m.forwardAfterS} s, again ${m.relearns}×"
        })
        line("Gyro Drift", if (m.stops == 0) "Not checked at a stop yet" else "Checked at ${m.stops} stop" + if (m.stops == 1) "" else "s")
        line("Weak GPS", when {
            m.gpsPoorS == 0L -> "None"
            m.bridgedS == 0L -> "${TripFormat.shortDuration(m.gpsPoorS)}, nothing measured then"
            else -> "${TripFormat.shortDuration(m.gpsPoorS)}, ${TripFormat.shortDuration(m.bridgedS)} of it measured by the phone alone"
        })
    }

    /** Where the speed went in a ride's hardest braking or launch ("73 → 27 km/h in 4 s"), when it was kept. */
    private fun speedOf(trip: Trip?, braking: Boolean): String? {
        if (trip == null) return null
        return RideMotion.events(MotionStore.read(host, trip.id))
            .filter { it.braking == braking }.maxByOrNull { it.g }?.speedText
    }

    /** Two cards side by side, the same height. */
    private fun pair(a: View, b: View) = LinearLayout(ui.ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(a, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = ui.dp(12) })
    }

    /**
     * One of the four Motion cards: a name with its icon, a big figure (with [accessory]
     * beside it if given), a line under it, and which ride it is from.
     */
    private inner class StatCard(iconRes: Int, tint: Int, name: String, accessory: View? = null, private val gradient: Boolean = false) {
        private val value = TextView(ui.ctx).apply {
            typeface = DashFonts.numbers
            textSize = 30f
            setTextColor(Palette.TEXT)
        }
        private val sub = ui.text("", 12f, Palette.TEXT_SOFT)
        private val foot = ui.text("", 11f, Palette.MUTED)
        val card: LinearLayout = ui.card(
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.icon(iconRes, 18, tint), LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)).apply { marginEnd = ui.dp(8) })
                addView(ui.caption(name))
            },
            if (accessory == null) value else LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.BOTTOM
                addView(value, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(accessory, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(4) })
            },
            sub, foot,
            gapDp = 4, padDp = 16,
        )

        fun set(valueText: String, subText: String?, footText: String) {
            value.text = valueText
            if (gradient) {
                value.paint.shader = LinearGradient(0f, 0f, maxOf(1f, value.paint.measureText(valueText)), 0f, Palette.ACCENT_MID, Palette.ACCENT_END, Shader.TileMode.CLAMP)
            }
            sub.text = subText ?: ""
            sub.visibility = if (subText == null) View.GONE else View.VISIBLE
            foot.text = footText
        }

        /** A hard braking or acceleration: its g, how the speed changed, and which ride. */
        fun setG(g: Double?, speedText: String?, footText: String) =
            set(if (g == null) "--" else String.format(Locale.US, "%.2f g", g), speedText, footText)
    }

    /** "Today's hardest", "Yesterday's hardest of 3", "Hardest on 11 Dec", or "None yet". */
    private fun hardWhen(trip: Trip?, count: Int): String {
        if (trip == null) return "None yet"
        val of = if (count > 1) " of $count" else ""
        return when (val day = TripFormat.day(trip.start)) {
            "Today", "Yesterday" -> "$day's hardest$of"
            else -> "Hardest$of on $day"
        }
    }

    /** What was read from a ride's motion file; read again if the ride's end changes (merged, or carried on). */
    private class Reading(val end: Long, val motion: RideMotion?)
    private val readings = HashMap<Long, Reading>()
    private var readingOlder = false

    private fun read(t: Trip) = Reading(t.end, RideMotion.parse(MotionStore.read(host, t.id)))

    /**
     * The trips that have lean and g-force, newest first. Enough to fill the
     * chart is read right away; older ones are read in the background, once,
     * and the page is drawn again when they're in.
     */
    private fun recent(): List<Pair<Trip, RideMotion>> {
        val trips = TripStore.all(host)
        fun known(t: Trip) = readings[t.id]?.end == t.end
        var found = 0
        for ((i, t) in trips.withIndex()) {
            if (found > TripHeatBarsView.FIT || i >= 40) break
            // The newest ride's file may still be getting its last lines.
            if (i == 0 || !known(t)) readings[t.id] = read(t)
            if (readings[t.id]?.motion != null) found++
        }
        val older = trips.filterNot { known(it) }
        if (older.isNotEmpty() && !readingOlder) {
            readingOlder = true
            Thread {
                val got = older.map { it.id to read(it) }
                host.runOnUiThread {
                    readingOlder = false
                    readings.putAll(got)
                    render()
                }
            }.start()
        }
        return trips.mapNotNull { t -> readings[t.id]?.takeIf { known(t) }?.motion?.let { t to it } }
    }

    private fun setMotion(on: Boolean) {
        if (syncing) return
        if (!on) { prefs.motion = false; render(); return }
        host.requestTripLocation { granted ->
            if (granted) {
                prefs.motion = true
                host.toast(if (prefs.recordTrips) "Your next ride's lean and g-force will be measured" else "Turn on Record Trips too, to measure your rides")
                host.checkLocation(again = true)
            } else {
                host.toast("Lean & G-Force needs location allowed all the time")
            }
            showSwitch(granted)
            render()
        }
    }

    private fun showSwitch(on: Boolean) {
        if (motionSwitch.isChecked == on) return
        syncing = true
        motionSwitch.isChecked = on
        syncing = false
    }
}
