package com.th4rv4.zukinav.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.th4rv4.zukinav.R
import com.th4rv4.zukinav.protocol.EngineState
import com.th4rv4.zukinav.service.DashService
import com.th4rv4.zukinav.thermal.RideTemps
import com.th4rv4.zukinav.thermal.ThermalSession
import com.th4rv4.zukinav.thermal.Thermals
import com.th4rv4.zukinav.trips.RouteStore
import com.th4rv4.zukinav.trips.Trip
import com.th4rv4.zukinav.trips.TripFormat
import com.th4rv4.zukinav.trips.TripStore
import java.util.Locale

/**
 * Thermals: the live engine temperature, how it has moved over the last 30
 * minutes, the hottest point of recent trips, and the rider's engine limits
 * and dash alerts.
 */
class ThermalsScreen(host: MainActivity) : Screen(host) {

    private val gauge = ThermalGaugeView(ui.ctx)
    private val stateChip = ui.text("", 12f, Palette.MUTED, Ui.Weight.MEDIUM)
    private val warmUpNote = ui.text("", 12f, Palette.MUTED).apply { gravity = Gravity.CENTER }
    private val graph = TempGraphView(ui.ctx)
    private val monitorWhen = ui.text("Last 30 min", 11f, Palette.MUTED)
    private val lastNote = ui.text("", 12f, Palette.MUTED).apply { gravity = Gravity.CENTER }
    private val maxText = number()
    private val avgText = number()
    private val hotText = number()
    private val barsScroller = TripBarsScroller(ui.ctx, "Highest engine temperature")
    private val tripBars = barsScroller.bars
    private val tripsCard: LinearLayout
    private var barTrips: List<Trip> = emptyList()
    /** A bar the rider tapped: the page shows that trip until it's tapped again or the tab is left. */
    private var picked: Trip? = null
    private val pickNote = ui.text("Tap a bar to see that trip here", 11f, Palette.MUTED)
    private val openRide = ui.text("Open Ride ›", 12f, Palette.ACCENT_SOFT, Ui.Weight.MEDIUM).apply {
        visibility = View.GONE
        setPadding(ui.dp(8), ui.dp(4), 0, ui.dp(4))
        setOnClickListener { picked?.let { host.showTrip(it.id) } }
    }
    private val noReading = ui.text(
        "Your bike's dash doesn't send an engine temperature, or none has come in yet. Turn the ignition on with the app connected.",
        13f, Palette.MUTED,
    )

    private val changed: () -> Unit = { render() }

    override val view: View

    init {
        val chipRow = LinearLayout(ui.ctx).apply {
            gravity = Gravity.CENTER
            addView(stateChip)
        }
        val gaugeCard = ui.card(gauge, chipRow, warmUpNote, gapDp = 6, padDp = 14)
        gauge.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(200))

        val monitor = ui.card(
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("Temp Monitor", 15f, Palette.TEXT, Ui.Weight.MEDIUM),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(monitorWhen)
            },
            graph,
            lastNote,
            ui.hstack(0, stat(maxText, "Max °C"), stat(avgText, "Avg °C"), stat(hotText, "Above Hot"), weighted = true),
            gapDp = 10,
        )
        graph.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(140))

        tripsCard = ui.card(
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.text("Recent Trips", 15f, Palette.TEXT, Ui.Weight.MEDIUM),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(ui.text("Max engine temp", 11f, Palette.MUTED))
            },
            barsScroller,
            LinearLayout(ui.ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(pickNote, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(openRide)
            },
            gapDp = 10,
        )
        barsScroller.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(80))
        tripBars.onPick = { i ->
            barTrips.getOrNull(i)?.let { t -> picked = if (picked?.id == t.id) null else t }
            render()
        }

        view = host.page(
            host.bikeHeader(MainActivity.BIKE_THERMALS),
            noReading,
            gaugeCard,
            monitor,
            tripsCard,
            ui.sectionHeader(R.drawable.ic_engine_temp, "Thermal Settings"),
            settingsCard(),
            ui.infoNote("How Dash Alerts Work") {
                host.showInfo(
                    "Dash Alerts",
                    "Dash alerts appear on the dash's call screen for the time you pick, then close by themselves. " +
                        "Warmed Up is skipped during a route. Engine Overheat still shows, for 5 s at most, so the arrows aren't hidden for long.",
                )
            },
        )
    }

    override fun onShow() {
        // A picked trip stays when coming back from it, and clears otherwise.
        val back = host.cameBackFromTrip()
        if (!back) picked = null
        Thermals.addListener(changed)
        render()
        if (!back) barsScroller.toNewest()
    }

    override fun onHide() {
        Thermals.removeListener(changed)
    }

    private fun render() {
        val s = Thermals.session
        val live = DashService.liveBike?.engineTempC
        val known = live ?: prefs.lastBike?.engineTempC
        noReading.visibility = if (known == null && s.lastTempC == null) View.VISIBLE else View.GONE

        barTrips = TripStore.all(host).filter { it.maxEngineC != null }.reversed()
        tripsCard.visibility = if (barTrips.isEmpty()) View.GONE else View.VISIBLE
        tripBars.set(barTrips.map { it.maxEngineC!! }) { colorFor(EngineState.of(it, prefs.engineWarmC, prefs.engineHotC)) }

        // A tapped bar: that trip, whatever the bike is doing.
        val chosen = picked?.let { p -> barTrips.firstOrNull { it.id == p.id } }
        picked = chosen
        tripBars.selected = chosen?.let { barTrips.indexOf(it) }
        openRide.visibility = if (chosen != null) View.VISIBLE else View.GONE
        val is24 = android.text.format.DateFormat.is24HourFormat(host)
        pickNote.text = chosen?.let { "Showing ${dayTime(it, is24)}" } ?: "Tap a bar to see that trip here"
        if (chosen != null) {
            showRide(chosen, "That ride's max", dayTime(chosen, is24), live != null)
            return
        }

        // Bike off: show the last ride rather than empty dashes, unless this
        // session's readings are newer than the last saved trip.
        val lastTrip = barTrips.lastOrNull()
        if (live == null && lastTrip != null && !(s.samples.size >= 2 && s.lastAt > lastTrip.end)) {
            showRide(lastTrip, "Last ride's max", "Last ride · " + dayTime(lastTrip, is24, todayBare = true), false)
            return
        }
        monitorWhen.text = "Last 30 min"
        lastNote.visibility = View.GONE

        val state = live?.let { EngineState.of(it, prefs.engineWarmC, prefs.engineHotC) }
        val color = colorFor(state)
        if (live == null && s.maxC != null) gauge.setLast(s.maxC!!, "This ride's max") else gauge.set(live, color)
        when {
            live == null -> chip("Bike Not Connected", Palette.MUTED)
            state != null -> chip(state.label, color)
            else -> stateChip.visibility = View.GONE
        }
        warmUpNote.text = s.warmUpMs?.let { "Warmed up in ${TripFormat.shortDuration(it / 1000)}" }.orEmpty()
        warmUpNote.visibility = if (live != null && s.warmUpMs != null) View.VISIBLE else View.GONE

        graph.set(s.samples, prefs.engineWarmC, prefs.engineHotC)
        maxText.text = s.maxC?.toString() ?: "--"
        avgText.text = s.averageC?.toString() ?: "--"
        hotText.text = if (prefs.engineHotC > 0) TripFormat.shortDuration(s.aboveHotMs / 1000) else "--"
    }

    /** "11 Dec, 8:42 PM"; "8:42 PM" alone for today when [todayBare]. */
    private fun dayTime(t: Trip, is24: Boolean, todayBare: Boolean = false): String {
        val day = TripFormat.day(t.start)
        return (if (todayBare && day == "Today") "" else "$day, ") + TripFormat.time(t.start, is24)
    }

    /** One saved trip's engine temperatures: the last ride while the bike is off, or a tapped bar. */
    private fun showRide(t: Trip, caption: String, header: String, connected: Boolean) {
        val maxC = t.maxEngineC ?: return
        gauge.setLast(maxC, caption)
        if (connected) stateChip.visibility = View.GONE else chip("Bike Not Connected", Palette.MUTED)
        warmUpNote.visibility = View.GONE
        monitorWhen.text = header

        // Older rides only have the temperatures saved along their route.
        val temps = RideTemps.read(host, t.id, t.start, t.end).ifEmpty {
            RouteStore.points(host, t).mapNotNull { p -> p.engineC?.let { ThermalSession.Sample(p.at, it) } }
        }
        graph.set(temps, prefs.engineWarmC, prefs.engineHotC)
        maxText.text = maxC.toString()
        avgText.text = t.avgEngineC?.toString() ?: "--"
        val hot = prefs.engineHotC
        val aboveHotS = if (hot <= 0) null else temps.zipWithNext()
            .filter { (a, _) -> a.tempC >= hot }
            .sumOf { (a, b) -> ((b.at - a.at) / 1000).coerceIn(0, 60) }
        hotText.text = aboveHotS?.let { TripFormat.shortDuration(it) } ?: "--"

        val rideS = ((t.end - t.rideStart) / 1000).coerceAtLeast(0)
        lastNote.text = listOfNotNull(
            t.warmUpSeconds.takeIf { it > 0 }?.let { "Warmed up in ${TripFormat.shortDuration(it)}" },
            "${TripFormat.shortDuration(rideS)} ride",
        ).joinToString(" · ")
        lastNote.visibility = View.VISIBLE
    }

    private fun chip(text: String, color: Int) {
        stateChip.visibility = View.VISIBLE
        stateChip.text = text
        stateChip.setTextColor(color)
        stateChip.background = ui.rounded(Accents.withAlpha(color, 0x26), 9)
        stateChip.setPadding(ui.dp(10), ui.dp(3), ui.dp(10), ui.dp(3))
    }

    private fun colorFor(state: EngineState?): Int = when (state) {
        EngineState.HOT -> Palette.DANGER
        EngineState.NORMAL -> Palette.OK
        EngineState.WARMING_UP -> EngineHeatView.COLD
        null -> Palette.TEXT
    }

    private fun settingsCard(): LinearLayout {
        fun limitInput(value: Int, save: (Int) -> Unit) =
            ui.input(value.takeIf { it > 0 }?.toString() ?: "", "Off", numeric = true) {
                save(it.toIntOrNull()?.coerceIn(0, 254) ?: 0)
                render()
            }
        return ui.listCard(
            ui.row("Engine Warm-Up Temp", "°C. Below this: Warming Up. Empty to turn off",
                limitInput(prefs.engineWarmC) { prefs.engineWarmC = it }),
            ui.row("Engine Heat Warning", "°C. At or above this: Hot, with a warning on the Ride tab. Empty to turn off",
                limitInput(prefs.engineHotC) { prefs.engineHotC = it }),
            ui.switchRow("Warmed Up Alert On Dash", "Shows WARMED UP on the dash's message screen once per ride when the engine reaches your warm-up temp. During a route it sits below the arrow",
                prefs.warmedUpDashAlert) { prefs.warmedUpDashAlert = it },
            ui.switchRow("Overheat Alert On Dash", "Shows ENGINE HOT on the dash's message screen when the engine reaches your heat warning, then every 5 min while hot. During a route it sits below the arrow",
                prefs.overheatDashAlert) { prefs.overheatDashAlert = it },
        )
    }

    private fun number() = TextView(ui.ctx).apply {
        typeface = DashFonts.numbers
        textSize = 19f
        setTextColor(Palette.TEXT)
        gravity = Gravity.CENTER
    }

    private fun stat(value: TextView, label: String): LinearLayout =
        ui.vstack(
            0, value,
            ui.caption(label).apply { gravity = Gravity.CENTER },
        ).apply { gravity = Gravity.CENTER_HORIZONTAL }
}
