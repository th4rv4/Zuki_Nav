package com.th4rv4.zukinav.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Switch
import com.th4rv4.zukinav.R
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

    private val lean = LeanArcView(ui.ctx)
    private val leanWhich = ui.text("", 12f, Palette.MUTED).apply { gravity = Gravity.CENTER }
    private val brakeDial = GDialView(ui.ctx).apply { hard = 0.4f }
    private val accelDial = GDialView(ui.ctx).apply { hard = 0.3f }
    private val brakeCount = ui.text("", 12f, Palette.TEXT_SOFT, Ui.Weight.MEDIUM).apply { gravity = Gravity.CENTER }
    private val accelCount = ui.text("", 12f, Palette.TEXT_SOFT, Ui.Weight.MEDIUM).apply { gravity = Gravity.CENTER }
    private val gFooter = ui.text("", 11f, Palette.MUTED).apply { gravity = Gravity.CENTER }
    private val bars = TripHeatBarsView(ui.ctx).apply { suffix = "°" }
    private var barTrips: List<Trip> = emptyList()
    private val health = ui.vstack(8)
    private val heroCard: LinearLayout
    private val gCard: LinearLayout
    private val barsCard: LinearLayout
    private val healthCard: LinearLayout
    private val offNote = ui.text(
        "Turn on Lean & G-Force below to see how far you lean and how hard you brake on each ride. " +
            "The phone can be in your pocket, a bag or on a mount.",
        13f, Palette.MUTED,
    )
    private val emptyNote = ui.text("Ride with Lean & G-Force on and your lean and g-force show here after the ride.", 13f, Palette.MUTED)
    private val motionRow = ui.switchRow(
        "Lean & G-Force",
        "Works out lean angle, cornering and hard braking from the phone's motion sensors while the route is recorded. " +
            "Pocket, bag or mount all work. Needs location, allowed all the time.",
        prefs.motion && prefs.recordRoute && Places.hasPermission(host),
    ) { on -> setMotion(on) }
    private val motionSwitch = motionRow.getChildAt(motionRow.childCount - 1) as Switch
    private var syncing = false
    private var lastTrip: Trip? = null
    private var brakeTrip: Trip? = null
    private var accelTrip: Trip? = null

    private val changed: () -> Unit = { render() }

    override val view: View

    init {
        heroCard = ui.card(lean, ui.caption("Max Lean, Last Ride").apply { gravity = Gravity.CENTER }, leanWhich, gapDp = 4, padDp = 14)
        heroCard.setOnClickListener { lastTrip?.let { host.showTrip(it.id) } }

        fun dial(view: GDialView, name: String, count: View, trip: () -> Trip?): LinearLayout {
            return ui.vstack(2, view, ui.text(name, 14f, Palette.TEXT, Ui.Weight.MEDIUM).apply { gravity = Gravity.CENTER }, count)
                .apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    setOnClickListener { trip()?.let { host.showTrip(it.id) } }
                }
        }
        gCard = ui.card(
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("G-Force", 15f, Palette.TEXT, Ui.Weight.MEDIUM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            },
            ui.hstack(0, dial(brakeDial, "Braking", brakeCount) { brakeTrip }, dial(accelDial, "Acceleration", accelCount) { accelTrip }, weighted = true),
            gFooter,
            gapDp = 10,
        )
        gCard.setOnClickListener { lastTrip?.let { host.showTrip(it.id) } }

        barsCard = ui.card(
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("Recent Rides", 15f, Palette.TEXT, Ui.Weight.MEDIUM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.text("Max lean", 11f, Palette.MUTED))
            },
            bars,
            ui.text("Tap a bar to open that trip", 11f, Palette.MUTED),
            gapDp = 10,
        )
        bars.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(80))
        bars.onPick = { i -> barTrips.getOrNull(i)?.let { host.showTrip(it.id) } }

        healthCard = ui.card(
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("How It's Doing", 15f, Palette.TEXT, Ui.Weight.MEDIUM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.text("Last ride", 11f, Palette.MUTED))
            },
            health,
            gapDp = 10,
        )

        view = host.page(
            host.bikeHeader(MainActivity.BIKE_MOTION),
            offNote,
            emptyNote,
            heroCard,
            gCard,
            barsCard,
            healthCard,
            ui.sectionHeader(R.drawable.ic_sec_gauge, "Motion Settings"),
            ui.listCard(motionRow),
            ui.infoNote("How Lean Is Worked Out") {
                host.showInfo(
                    "Lean & G-Force",
                    "Lean comes from how fast the bike turns and how fast it goes, the same physics that sets how far a bike has to lean in a corner. " +
                        "Turning is measured around the real-world vertical, so the phone can sit any way in a pocket, a bag or on a mount.\n\n" +
                        "Nothing is worked out below 15 km/h or while GPS is weak. Head checks and body movement are left out when they don't match the turn GPS saw, " +
                        "and braking or acceleration only counts when GPS saw the speed really change.\n\n" +
                        "It's the lean the physics needs, not a measurement of the bike itself: tyre width and hanging off can make the real angle differ by a few degrees. " +
                        "It's the same from ride to ride, so your own rides compare fairly.",
                )
            },
        )
    }

    override fun onShow() {
        TripStore.addListener(changed)
        if (!host.askingLocation) showSwitch(prefs.motion && prefs.recordRoute && Places.hasPermission(host))
        render()
    }

    override fun onHide() {
        TripStore.removeListener(changed)
    }

    private fun render() {
        val on = prefs.motion && prefs.recordRoute
        val rides = recent()
        val last = rides.firstOrNull()
        lastTrip = last?.first
        offNote.visibility = if (on) View.GONE else View.VISIBLE
        emptyNote.visibility = if (on && last == null) View.VISIBLE else View.GONE
        listOf(heroCard, gCard, healthCard).forEach { it.visibility = if (last == null) View.GONE else View.VISIBLE }
        barsCard.visibility = if (rides.size >= 2) View.VISIBLE else View.GONE
        if (last == null) return
        val (trip, m) = last
        val name = TripFormat.title(trip)
        lean.set(m.leftDeg, m.rightDeg)
        leanWhich.text = "$name · ${TripFormat.day(trip.start)}"
        // Each dial shows the latest ride that had a hard one, so a calm ride doesn't blank them.
        val brake = rides.firstOrNull { it.second.brakes > 0 }
        val accel = rides.firstOrNull { it.second.accels > 0 }
        brakeTrip = brake?.first; accelTrip = accel?.first
        brakeDial.set(brake?.second?.brakeG, "Hardest braking")
        accelDial.set(accel?.second?.accelG, "Hardest acceleration")
        brakeCount.text = hardWhen(brake?.first, brake?.second?.brakes ?: 0)
        accelCount.text = hardWhen(accel?.first, accel?.second?.accels ?: 0)
        gFooter.text = "Last ride's peak cornering ${String.format(Locale.US, "%.2f", m.cornerG)} g · Tap a dial to see its ride"

        barTrips = rides.take(8).map { it.first }.reversed()
        bars.set(rides.take(8).map { it.second.maxLeanDeg.toInt() }.reversed()) { Palette.ACCENT_END }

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
        line("Weak GPS", if (m.gpsPoorS == 0L) "None" else "${TripFormat.shortDuration(m.gpsPoorS)}, nothing measured then")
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

    /** Recent trips that have lean and g-force, newest first. */
    private fun recent(): List<Pair<Trip, RideMotion>> =
        TripStore.all(host).asSequence().take(40)
            .mapNotNull { t -> RideMotion.parse(MotionStore.read(host, t.id))?.let { t to it } }
            .take(8).toList()

    private fun setMotion(on: Boolean) {
        if (syncing) return
        if (!on) { prefs.motion = false; render(); return }
        host.requestTripLocation { granted ->
            if (granted) {
                prefs.recordRoute = true
                prefs.motion = true
                host.toast("Your next ride's lean and g-force will be measured")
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
