package com.th4rv4.zukinav.motion

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Build
import android.os.HandlerThread
import android.os.SystemClock
import com.th4rv4.zukinav.service.DashService
import com.th4rv4.zukinav.util.AppLog
import com.th4rv4.zukinav.util.Clock
import com.th4rv4.zukinav.util.Places
import com.th4rv4.zukinav.util.Prefs
import kotlin.math.abs

/**
 * Lean angle, cornering and hard braking / acceleration while riding, from
 * the phone's motion sensors and GPS, wherever the phone is carried.
 *
 * How it copes with real riding:
 *  - phone in a pocket, a bag or on a mount: turning is measured around the
 *    real-world vertical, so how the phone sits doesn't matter;
 *  - gyro drift: measured at every stop (engine shake evens out), and
 *    corrected on the move by comparing the gyro's turning with GPS heading;
 *  - which way is forward: learned from GPS speeding up and slowing down,
 *    learned again when the phone moves (standing on the pegs, a leg down,
 *    shifting in the pocket) or stops agreeing with GPS;
 *  - head checks and body movement: a second of lean only counts if the
 *    gyro's turning matches the turn GPS saw;
 *  - leg swings, potholes and bumps: braking and acceleration only count
 *    when GPS saw the speed really change;
 *  - hard stops that make GPS unsure of its own speed: GPS is still read, but
 *    the dash's speed has to show the same change before it counts;
 *  - weak GPS (hills, trees, tunnels): for up to six seconds the phone carries
 *    the speed on from its own forward push (accelerometer, with gravity held
 *    by the gyro so a long hard braking isn't mistaken for a tilt), and the
 *    stretch is only kept if GPS's heading agrees afterwards; longer than
 *    that nothing is worked out until it's good again. The time is noted;
 *  - the phone pausing its sensors: gaps are noted.
 *
 * Everything runs on its own thread while a ride is on. Nothing about
 * places goes in the log; positions only go into the ride's own file.
 */
object MotionRecorder {

    @Volatile var recordingId: Long? = null
        private set

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var appContext: Context? = null
    private var running = false

    /** Starts (or carries on) recording ride [id]. Main thread. */
    fun start(ctx: Context, id: Long) {
        if (recordingId == id && running) return
        if (recordingId != null && recordingId != id) stop()
        recordingId = id
        appContext = ctx.applicationContext
        val h = handler ?: run {
            val t = HandlerThread("motion").also { it.start() }
            thread = t
            Handler(t.looper).also { handler = it }
        }
        running = true
        h.post { session.begin(ctx.applicationContext, id) }
    }

    /** The bike went off: stop the sensors, the ride may still go on. Main thread. */
    fun pause() {
        if (!running) return
        running = false
        handler?.post { session.end("bike off") }
    }

    /** The ride is over. Main thread. */
    fun stop() {
        val h = handler
        if (running) h?.post { session.end("ride over") }
        running = false
        recordingId = null
    }

    /** The dash sent its speed (every few seconds). Main thread. */
    fun onDash(kmh: Int) {
        if (!running) return
        handler?.post { session.onDash(kmh) }
    }

    /** The Save Raw Readings For Testing switch changed: starts or stops saving at once, mid-ride too. Main thread. */
    fun rawChanged() {
        val c = appContext ?: return
        handler?.post { session.setRaw(Prefs(c).motionRaw) }
    }

    private val session = Session()

    /** Forward is learned again only when most of the last [VOTES] clear GPS checks disagree with it. */
    private const val VOTES = 8
    private const val VOTES_AGAINST = 6

    /** The kinds of row in a raw-readings file that are counted (see [RawRows]). */
    private const val RAW_KINDS = "GANRPCYFKD"

    /** Speed accuracy (m/s) GPS has to report for a fix to teach "forward" and back up a phone push. */
    private const val STRICT_SPEED_ACC = 2f
    /** Lean takes fixes a little shakier than that, so hills and trees don't leave it with old speeds. */
    private const val LEAN_SPEED_ACC = 2.5f
    /** Hard braking and launches take fixes shakier still (GPS speed gets less sure exactly while braking hard), if the dash backs them up. */
    private const val EVENT_SPEED_ACC = 4f
    /** How long (s) GPS can be out and the stretch still be measured, carried on by the phone and checked at the next good fix. */
    private const val BRIDGE_S = 6.0

    /** All state lives on the motion thread. */
    private class Session : SensorEventListener {
        private val gps = LocationListener { onLocationChanged(it) }
        private var ctx: Context? = null
        private var id = 0L
        private var active = false

        // Orientation: phone axes -> world axes.
        private val r = FloatArray(9)
        private var hasR = false

        // Gyro
        private var lastGyroNs = 0L
        private var gyroN = 0
        private var gaps = 0
        private var maxGapMs = 0L
        private var bias = 0.0
        private var biasStops = 0
        private var yawLp = 0.0
        private var gyroTurn = 0.0          // radians turned since the last fix
        private var stillSinceNs = 0L
        private var stillSum = 0.0
        private var stillSq = 0.0
        private var stillN = 0
        private var stopNotedNs = 0L
        private var stopSkipLogged = false
        private var stopMeasured = false

        // GPS
        private var lastFix: Location? = null
        private var lastFixMs = 0L
        /** When [speedMs] was last read from a fix good enough to trust; a rejected fix never refreshes it. */
        private var speedAtMs = 0L
        private var speedMs = 0.0
        private val speeds = ArrayDeque<Pair<Long, Double>>()   // elapsed ms -> m/s
        private var gpsPoorMs = 0L

        // Forward and pushes
        private val learner = ForwardLearner()
        private var fwd: DoubleArray? = null
        private val pushSum = DoubleArray(3)
        private var pushN = 0
        private var longLp = 0.0
        private var lastAccelNs = 0L
        private val events = HardEvents()
        private val pending = ArrayList<HardEvents.Candidate>()
        private val votes = ArrayDeque<Boolean>()   // recent GPS checks of forward: true = disagreed
        private var relearns = 0
        private var lockedAfterS = -1L
        private val runs = SpeedRuns()
        private val dash = DashTrack()
        private var lastFixStrict = false

        // The phone's own push (accelerometer minus gyro-held gravity), and the speed carried on from it while GPS is weak.
        private val gravity = GravityHold()
        private val bridge = SpeedBridge()
        private var accelSensor: Sensor? = null
        private val lin = DoubleArray(3)
        private var bridgedMs = 0L
        private var lastAnyMs = 0L

        /** A hard run seen through shaky GPS, waiting for the dash to say whether it was real. */
        private class WaitingRun(val run: SpeedRuns.Run, val lat: Double, val lng: Double)
        private val waiting = ArrayList<WaitingRun>()
        private var lastEventStartMs = 0L
        private var lastEventEndMs = 0L
        private var lastEventKind: HardEvents.Kind? = null
        private val upAvg = DoubleArray(3)
        private var upSet = false
        private var movedSinceNs = 0L

        // Results
        private val interval = ArrayList<Pair<Long, Double>>()   // lean samples since the last fix
        private val peak = SustainedPeak()
        private var brakeMax = 0.0
        private var accelMax = 0.0
        private var brakes = 0
        private var accels = 0
        private var ignoredPushes = 0
        private var bodySkippedS = 0.0
        private var startMs = 0L
        private val out = ArrayList<String>()

        // Raw readings, when the rider asked for them (Bike › Motion).
        private var raw: RawWriter? = null
        private var sm: SensorManager? = null
        private var rawT0 = 0L
        private var rawName = ""
        private val rawCount = LongArray(RAW_KINDS.length)

        @SuppressLint("MissingPermission")
        fun begin(c: Context, rideId: Long) {
            if (active) return
            ctx = c; id = rideId; active = true
            startMs = SystemClock.elapsedRealtime()
            resetCounters()
            val sm = c.getSystemService(SensorManager::class.java)
            this.sm = sm
            val rv = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            val gyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
            val linSensor = sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            val acc = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            accelSensor = acc
            val h = MotionRecorder.handler
            if (sm != null && rv != null && gyro != null) {
                sm.registerListener(this, rv, SensorManager.SENSOR_DELAY_GAME, h)
                sm.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME, h)
                acc?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, h) }
                // Android's own linear-acceleration sensor is only the fallback: it hides a long hard braking.
                linSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, h) }
                AppLog.d("Motion", "Started: gyro ${gyro.name}, ${if (acc != null) "accelerometer with gyro-held gravity" else if (linSensor != null) "Android's motion sensor" else "no motion sensor"}")
            } else {
                AppLog.d("Motion", "No gyro on this phone: lean off, braking from GPS only")
            }
            val lm = c.getSystemService(LocationManager::class.java)
            if (lm != null && Places.hasForeground(c) && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                try {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, gps, h!!.looper)
                } catch (e: Exception) {
                    AppLog.d("Motion", "Could not start GPS: $e")
                }
            } else {
                AppLog.d("Motion", "GPS off or not allowed: no lean or g-force this time")
            }
            if (Prefs(c).motionRaw) openRaw()
        }

        /** The switch was flipped while a ride is being measured. */
        fun setRaw(on: Boolean) {
            if (!active) return
            if (on && raw == null) openRaw() else if (!on) closeRaw("switched off")
        }

        private fun openRaw() {
            val c = ctx ?: return
            val manager = sm ?: return
            val wall = System.currentTimeMillis()
            val file = MotionRawStore.file(c, id, wall)
            val w = RawWriter(file)
            if (w.full) {
                AppLog.d("Motion", "Raw readings: could not open a file to save them in")
                return
            }
            rawT0 = SystemClock.elapsedRealtimeNanos()
            rawName = file.name
            rawCount.fill(0)
            raw = w
            val info = ArrayList<Pair<String, String>>()
            info += "format" to "1"
            info += "session" to file.nameWithoutExtension
            info += "ride" to id.toString()
            info += "t0ns" to rawT0.toString()
            info += "wallMs" to wall.toString()
            info += "phone" to "${Build.MANUFACTURER}_${Build.MODEL}"
            info += "android" to "${Build.VERSION.RELEASE}_sdk${Build.VERSION.SDK_INT}"
            info += "app" to (try { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "?" } catch (_: Exception) { "?" })
            info += "requestedRate" to "SENSOR_DELAY_GAME"
            info += "pushFrom" to if (accelSensor != null) "accelerometer-gyro-held-gravity" else "linear-sensor"
            // What the P rows' "good" means (strict), and the looser limits lean and hard events use.
            info += "speedAccStrict" to STRICT_SPEED_ACC.toString()
            info += "speedAccLean" to LEAN_SPEED_ACC.toString()
            info += "speedAccEvents" to EVENT_SPEED_ACC.toString()
            for ((tag, type) in listOf(
                "gyro" to Sensor.TYPE_GYROSCOPE, "rotation" to Sensor.TYPE_GAME_ROTATION_VECTOR,
                "linear" to Sensor.TYPE_LINEAR_ACCELERATION, "accel" to Sensor.TYPE_ACCELEROMETER,
            )) {
                val s = manager.getDefaultSensor(type)
                info += tag to if (s == null) "none" else
                    "${s.name}/${s.vendor}/minDelayUs${s.minDelay}/maxDelayUs${s.maxDelay}/res${s.resolution}/mA${s.power}/fifo${s.fifoMaxEventCount}"
            }
            w.line(RawRows.header(info))
            AppLog.d("Motion", "Raw readings: saving to $rawName")
        }

        private fun closeRaw(why: String) {
            val w = raw ?: return
            raw = null
            w.line(RawRows.end(RAW_KINDS.indices.map { RAW_KINDS[it].toString() to rawCount[it] }))
            w.close()
            AppLog.d("Motion", "Raw readings: stopped ($why), file $rawName")
        }

        private fun rawT(ns: Long) = ns - rawT0

        private fun rawLine(kind: Char, line: String) {
            val w = raw ?: return
            val i = RAW_KINDS.indexOf(kind)
            if (i >= 0) rawCount[i]++
            w.line(line)
            if (w.full) closeRaw("file full")
        }

        /** A calibration event, in words, for the raw file. */
        private fun rawNote(text: String) {
            if (raw != null) rawLine('K', RawRows.note(rawT(SystemClock.elapsedRealtimeNanos()), text))
        }

        fun end(why: String) {
            if (!active) return
            active = false
            val c = ctx ?: return
            closeRaw(why)
            c.getSystemService(SensorManager::class.java)?.unregisterListener(this)
            try { c.getSystemService(LocationManager::class.java)?.removeUpdates(gps) } catch (_: Exception) {}
            val mins = (SystemClock.elapsedRealtime() - startMs) / 60_000
            val hz = if (mins > 0) gyroN / (mins * 60.0) else 0.0
            // Sideways pull from the deepest lean that was held, not from a one-off spike.
            val cornerG = kotlin.math.tan(Math.toRadians(maxOf(peak.right, peak.left)))
            val summary = "minutes=$mins hz=%.0f gaps=$gaps maxGapMs=$maxGapMs gpsPoorS=${gpsPoorMs / 1000} bridgedS=${bridgedMs / 1000} bodySkippedS=%.0f bias=%.4f stops=$biasStops forwardAfterS=$lockedAfterS relearns=$relearns right=%.0f left=%.0f cornerG=%.2f brakeG=%.2f brakes=$brakes accelG=%.2f accels=$accels ignored=$ignoredPushes"
                .format(hz, bodySkippedS, bias, peak.right, peak.left, cornerG, brakeMax, accelMax)
            out += "S $summary"
            flush()
            AppLog.d(
                "Motion",
                "Stopped ($why) after $mins min: sensors %.0f Hz, $gaps gaps (longest $maxGapMs ms), weak GPS ${gpsPoorMs / 1000} s (lean carried on by the phone for ${bridgedMs / 1000} s of it), body moves skipped %.0f s, gyro drift %.4f rad/s from $biasStops stops, forward learned after ${if (lockedAfterS < 0) "-" else "$lockedAfterS s"}, $relearns re-learns"
                    .format(hz, bodySkippedS, bias),
            )
            AppLog.d(
                "Motion",
                "Max lean %.0f° R / %.0f° L, lateral g from lean %.2f, hard braking $brakes (max %.2f g), hard acceleration $accels (max %.2f g), $ignoredPushes pushes not matched by GPS"
                    .format(peak.right, peak.left, cornerG, brakeMax, accelMax),
            )
        }

        private fun resetCounters() {
            hasR = false; lastGyroNs = 0; gyroN = 0; gaps = 0; maxGapMs = 0
            yawLp = 0.0; gyroTurn = 0.0; stillSinceNs = 0; stillN = 0; stillSum = 0.0; stillSq = 0.0
            lastFix = null; lastFixMs = 0; speedMs = 0.0; speedAtMs = 0; speeds.clear(); gpsPoorMs = 0
            runs.reset(); dash.clear(); waiting.clear(); lastFixStrict = false; lastEventStartMs = 0; lastEventEndMs = 0; lastEventKind = null
            learner.reset(); fwd = null; pushSum.fill(0.0); pushN = 0; longLp = 0.0; lastAccelNs = 0
            gravity.reset(); bridge.clear(); bridgedMs = 0; lastAnyMs = 0
            events.reset(); pending.clear(); votes.clear(); relearns = 0; lockedAfterS = -1
            upSet = false; movedSinceNs = 0; interval.clear(); peak.reset()
            brakeMax = 0.0; accelMax = 0.0; brakes = 0; accels = 0; ignoredPushes = 0; bodySkippedS = 0.0
        }

        private fun gpsFresh(nowMs: Long) = speedAtMs > 0 && nowMs - speedAtMs < 2_500

        override fun onSensorChanged(e: SensorEvent) {
            if (!active) return
            if (raw != null) rawSensor(e)
            when (e.sensor.type) {
                Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                    SensorManager.getRotationMatrixFromVector(r, e.values)
                    hasR = true
                    watchPhoneMoving(e.timestamp)
                }
                Sensor.TYPE_GYROSCOPE -> onGyro(e)
                Sensor.TYPE_ACCELEROMETER ->
                    if (gravity.onAccel(e.timestamp, e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble(), lin)) onPush(lin, e.timestamp)
                Sensor.TYPE_LINEAR_ACCELERATION ->
                    if (accelSensor == null) onPush(doubleArrayOf(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble()), e.timestamp)
            }
        }

        /** One sensor reading into the raw file, with the sensor's own timestamp. */
        private fun rawSensor(e: SensorEvent) {
            val t = rawT(e.timestamp)
            val v = e.values
            when (e.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> rawLine('G', RawRows.gyro(t, v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), e.accuracy))
                Sensor.TYPE_ACCELEROMETER -> rawLine('A', RawRows.accel(t, v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), e.accuracy))
                Sensor.TYPE_LINEAR_ACCELERATION -> rawLine('N', RawRows.linear(t, v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), e.accuracy))
                Sensor.TYPE_GAME_ROTATION_VECTOR -> rawLine('R', RawRows.rotation(t, v, e.accuracy))
            }
        }

        private fun onGyro(e: SensorEvent) {
            val t = e.timestamp
            val dt = if (lastGyroNs == 0L) 0.0 else (t - lastGyroNs) / 1e9
            if (lastGyroNs != 0L && dt > 1.0) {
                gaps++
                val ms = (dt * 1000).toLong()
                if (ms > maxGapMs) maxGapMs = ms
                AppLog.d("Motion", "Sensors paused for $ms ms")
            }
            lastGyroNs = t
            gyroN++
            val gx = e.values[0].toDouble(); val gy = e.values[1].toDouble(); val gz = e.values[2].toDouble()
            gravity.onGyro(t, gx, gy, gz)
            if (!hasR || dt <= 0 || dt > 1.0) return
            // Turning around the world's vertical: the third row of the rotation matrix.
            val wz = r[6] * gx + r[7] * gy + r[8] * gz
            checkDrift(t, wz, MotionMath.norm(gx, gy, gz))
            val corrected = wz - bias
            yawLp += MotionMath.alpha(dt, 0.25) * (corrected - yawLp)
            gyroTurn += corrected * dt
            val nowMs = SystemClock.elapsedRealtime()
            // GPS speed while it is fresh; after that the phone carries it on for a few seconds.
            val fresh = gpsFresh(nowMs)
            val sp = if (fresh) speedMs else bridge.speed(nowMs)
            if (sp != null && sp * 3.6 >= MotionMath.MIN_LEAN_KMH) {
                val lean = MotionMath.leanDeg(sp, yawLp)
                if (raw != null) rawLine('C', RawRows.lean(rawT(t), wz, yawLp, bias, lean))
                if (abs(lean) <= MotionMath.MAX_LEAN_DEG) {
                    interval += nowMs to lean
                    if (!fresh) bridgedMs += (dt * 1000).toLong()
                }
            }
        }

        /**
         * Stopped: the bike isn't turning, so whatever the gyro reads around the
         * vertical, averaged over a couple of seconds, is its drift. Engine
         * shake and a leg moving in the pocket even out; only real handling of
         * the phone (picking it up, turning it over) spoils the check.
         */
        private fun checkDrift(t: Long, wz: Double, spin: Double) {
            val dashStopped = DashService.liveBike?.speedKmh == 0
            val stopped = dashStopped || (lastFix != null && speedMs < 0.6)
            if (!stopped) {
                stillSinceNs = 0; stopNotedNs = 0; stopSkipLogged = false; stopMeasured = false
                return
            }
            if (stopMeasured) return
            if (stopNotedNs == 0L) stopNotedNs = t
            if (spin > 1.0) {
                if (!stopSkipLogged && t - stopNotedNs > 3_000_000_000L) {
                    AppLog.d("Motion", "Stop: phone being handled, drift check skipped")
                    rawNote("stop drift skipped, phone handled")
                    stopSkipLogged = true
                }
                stillSinceNs = 0; stillSum = 0.0; stillSq = 0.0; stillN = 0
                return
            }
            if (stillSinceNs == 0L) { stillSinceNs = t; stillSum = 0.0; stillSq = 0.0; stillN = 0 }
            stillSum += wz; stillSq += wz * wz; stillN++
            if (t - stillSinceNs >= 3_000_000_000L && stillN > 30) {
                val mean = stillSum / stillN
                val sd = kotlin.math.sqrt(maxOf(0.0, stillSq / stillN - mean * mean))
                // Shake evens out; a big average means the rider turned the bike or the phone.
                val ok = sd < 0.25 && abs(mean) < 0.05
                if (ok) {
                    bias = if (biasStops == 0) mean else bias * 0.5 + mean * 0.5
                    biasStops++
                    AppLog.d("Motion", "Stop: gyro drift %.4f rad/s (shake %.2f)".format(mean, sd))
                    rawNote("stop drift measured %.5f rad/s shake %.3f".format(java.util.Locale.US, mean, sd))
                    stopMeasured = true   // once per stop
                } else if (!stopSkipLogged) {
                    AppLog.d("Motion", "Stop: too much movement to check drift (avg %.3f, shake %.2f rad/s)".format(mean, sd))
                    rawNote("stop drift skipped, avg %.4f shake %.3f".format(java.util.Locale.US, mean, sd))
                    stopSkipLogged = true
                }
                stillSinceNs = 0; stillSum = 0.0; stillSq = 0.0; stillN = 0
            }
        }

        /** One reading of the phone's push (gravity taken out, phone axes, m/s²). */
        private fun onPush(a: DoubleArray, tNs: Long) {
            for (i in 0..2) pushSum[i] += a[i]
            pushN++
            val f = fwd ?: return
            val dt = if (lastAccelNs == 0L) 0.02 else ((tNs - lastAccelNs) / 1e9).coerceIn(0.001, 0.5)
            lastAccelNs = tNs
            val along = a[0] * f[0] + a[1] * f[1] + a[2] * f[2]
            val nowMs = SystemClock.elapsedRealtime()
            bridge.add(nowMs, along, dt)
            val longG = along / MotionMath.G
            longLp += MotionMath.alpha(dt, 0.25) * (longG - longLp)
            events.add(nowMs, longLp)?.let { pending += it }
        }

        /**
         * The phone turned a lot relative to the world's "up" and stayed that
         * way while riding fairly straight: it moved in the pocket or bag, or
         * the rider stood up. Forward has to be learned again.
         */
        private fun watchPhoneMoving(t: Long) {
            val up = doubleArrayOf(r[6].toDouble(), r[7].toDouble(), r[8].toDouble())
            if (!upSet) { up.copyInto(upAvg); upSet = true; return }
            val straight = abs(MotionMath.leanDeg(speedMs, yawLp)) < 10
            val off = MotionMath.degBetween(up, upAvg)
            if (off > 50 && straight) {
                if (movedSinceNs == 0L) movedSinceNs = t
                if (t - movedSinceNs > 2_000_000_000L) {
                    relearn("phone moved (pocket, bag or standing up)")
                    up.copyInto(upAvg); movedSinceNs = 0
                }
            } else {
                movedSinceNs = 0
                for (i in 0..2) upAvg[i] += 0.002 * (up[i] - upAvg[i])
            }
        }

        private fun relearn(why: String) {
            if (learner.samples == 0 && fwd == null) return
            learner.reset(); fwd = null; events.reset(); pending.clear(); votes.clear(); longLp = 0.0; bridge.clear()
            relearns++
            AppLog.d("Motion", "Learning forward again: $why")
            rawNote("forward lost: $why")
        }

        fun onLocationChanged(loc: Location) {
            if (!active) return
            val nowMs = SystemClock.elapsedRealtime()
            val sane = loc.hasSpeed() && loc.hasAccuracy() && loc.accuracy <= 20f
            val speedAcc = if (loc.hasSpeedAccuracy()) loc.speedAccuracyMetersPerSecond else 0f
            val strict = sane && speedAcc <= STRICT_SPEED_ACC
            val good = sane && speedAcc <= LEAN_SPEED_ACC
            val prev = lastFix
            val prevStrict = lastFixStrict
            // Seconds since the last fix that was good enough to use (a weak one doesn't reset it).
            val dt = if (lastFixMs == 0L) 0.0 else (nowMs - lastFixMs) / 1000.0
            val sinceAny = if (lastAnyMs == 0L) 0.0 else (nowMs - lastAnyMs) / 1000.0
            lastAnyMs = nowMs
            if (raw != null) rawFix(loc, strict)
            if (sane && speedAcc <= EVENT_SPEED_ACC) {
                runs.add(nowMs, loc.speed.toDouble(), strict)?.let { onRun(it, loc, nowMs) }
            }
            checkWaiting(nowMs)
            lastFixStrict = strict
            if (!good) {
                if (sinceAny in 0.0..5.0) gpsPoorMs += (sinceAny * 1000).toLong()
                // The phone carries the speed on for a few seconds, so what was measured so far is kept
                // and checked against GPS at the next good fix. Past that, start again.
                if (lastFix != null && dt > BRIDGE_S) {
                    interval.clear(); gyroTurn = 0.0; pushSum.fill(0.0); pushN = 0
                    lastFix = null
                }
                return
            }
            val speed = loc.speed.toDouble()
            if (strict) {
                speeds.addLast(nowMs to speed)
                while (speeds.size > 30) speeds.removeFirst()
            }
            val stepOk = prev != null && dt in 0.5..3.0
            if (prev != null && dt in 0.5..BRIDGE_S) {
                // Forward is learned only from fixes sure of their speed at both ends, one step apart.
                if (stepOk && strict && prevStrict) learnForward((speed - prev.speed) / dt, nowMs)
                checkHeading(prev, loc, dt)
            } else {
                if (prev != null && dt > BRIDGE_S) interval.clear()
                commit(nowMs)
            }
            settle(nowMs, loc)
            if (raw != null) {
                rawLine('F', RawRows.forward(rawT(SystemClock.elapsedRealtimeNanos()), learner.samples, fwd != null, relearns))
                raw?.flush()
            }
            pushSum.fill(0.0); pushN = 0; gyroTurn = 0.0
            lastFix = loc; lastFixMs = nowMs; speedMs = speed; speedAtMs = nowMs
            if (fwd != null) bridge.anchor(nowMs, speed) else bridge.clear()
        }

        /** The dash's own speed: kept for checking hard stops, taught to the speedometer scale, and saved with the raw readings. */
        fun onDash(kmh: Int) {
            if (!active) return
            val nowMs = SystemClock.elapsedRealtime()
            dash.add(nowMs, kmh)
            val steady = speeds.size >= 2 && abs(speeds.last().second - speeds[speeds.size - 2].second) < 1.0
            if (steady && lastFixStrict && gpsFresh(nowMs)) dash.learn(kmh, speedMs)
            if (raw != null) rawLine('D', RawRows.dash(rawT(SystemClock.elapsedRealtimeNanos()), kmh))
            checkWaiting(nowMs)
        }

        /** GPS saw the speed change hard for a few seconds. Sure fixes: believed. Shaky ones: only if the dash saw it too. */
        private fun onRun(run: SpeedRuns.Run, loc: Location, nowMs: Long) {
            if (!run.relaxed) { recordRun(run, loc.latitude, loc.longitude, ""); return }
            when (dash.check(run, nowMs)) {
                DashTrack.Verdict.AGREES -> recordRun(run, loc.latitude, loc.longitude, ", dash agrees")
                DashTrack.Verdict.WAIT -> waiting += WaitingRun(run, loc.latitude, loc.longitude)
                DashTrack.Verdict.DISAGREES -> AppLog.d("Motion", "${runName(run)} seen by weak GPS, the dash didn't show it: ignored")
                DashTrack.Verdict.NO_DATA -> AppLog.d("Motion", "${runName(run)} seen by weak GPS, no dash reading to check it: ignored")
            }
        }

        /** Hard runs that were waiting for the dash's next reading. */
        private fun checkWaiting(nowMs: Long) {
            if (waiting.isEmpty()) return
            val it = waiting.iterator()
            while (it.hasNext()) {
                val w = it.next()
                when (dash.check(w.run, nowMs)) {
                    DashTrack.Verdict.WAIT -> {}
                    DashTrack.Verdict.AGREES -> { it.remove(); recordRun(w.run, w.lat, w.lng, ", dash agrees") }
                    DashTrack.Verdict.DISAGREES -> { it.remove(); AppLog.d("Motion", "${runName(w.run)} seen by weak GPS, the dash didn't show it: ignored") }
                    DashTrack.Verdict.NO_DATA -> { it.remove(); AppLog.d("Motion", "${runName(w.run)} seen by weak GPS, no dash reading to check it: ignored") }
                }
            }
        }

        private fun kmhOf(ms: Double) = Math.round(ms * 3.6 * dash.scale).toInt()

        private fun runName(run: SpeedRuns.Run) =
            (if (run.kind == HardEvents.Kind.BRAKING) "Hard braking " else "Hard acceleration ") +
                RideMotion.speedLine(kmhOf(run.fromMs), kmhOf(run.toMs), run.seconds)

        private fun recordRun(run: SpeedRuns.Run, lat: Double, lng: Double, how: String) {
            // A run seen through shaky fixes is reported at its average, not at a peak a bad fix could have made.
            record(run.kind, if (run.relaxed) run.g else maxOf(run.g, run.peakG), run.seconds, lat, lng, run.fromMs, run.toMs, run.startMs, run.endMs, how)
        }

        /** A GPS fix into the raw file, only when it arrives: speed, bearing and how far to trust them. Never the place. */
        private fun rawFix(loc: Location, good: Boolean) {
            rawLine('P', RawRows.fix(
                rawT(SystemClock.elapsedRealtimeNanos()), loc.elapsedRealtimeNanos - rawT0,
                if (loc.hasSpeed()) loc.speed.toDouble() else null,
                if (loc.hasSpeedAccuracy()) loc.speedAccuracyMetersPerSecond.toDouble() else null,
                if (loc.hasBearing()) loc.bearing.toDouble() else null,
                if (loc.hasBearingAccuracy()) loc.bearingAccuracyDegrees.toDouble() else null,
                if (loc.hasAccuracy()) loc.accuracy.toDouble() else null,
                good, loc.time,
            ))
        }

        private fun learnForward(aGps: Double, nowMs: Long) {
            if (pushN == 0 || !hasR) return
            // Level it: forward is along the road, so the up-and-down of bumps and
            // engine shake is taken out before it can tilt the answer.
            val push = level(DoubleArray(3) { pushSum[it] / pushN })
            val f = fwd
            if (f != null && abs(aGps) >= ForwardLearner.MIN_GPS_ACCEL) {
                // Does the phone still agree with GPS about speeding up or slowing down?
                // Only clear pushes vote, and it takes most of the recent ones to say no.
                val along = push[0] * f[0] + push[1] * f[1] + push[2] * f[2]
                if (abs(along) >= 0.3) {
                    votes.addLast(along * aGps < 0)
                    while (votes.size > VOTES) votes.removeFirst()
                    if (votes.size >= VOTES && votes.count { it } >= VOTES_AGAINST) {
                        relearn("no longer matching GPS (${votes.count { it }} of $VOTES checks)")
                        return
                    }
                }
            }
            learner.add(push, aGps)
            if (learner.locked) {
                // Keeps learning while riding, so the answer firms up instead of starting over.
                val first = fwd == null
                fwd = learner.forward()
                if (first) {
                    if (lockedAfterS < 0) lockedAfterS = (nowMs - startMs) / 1000
                    AppLog.d("Motion", "Forward learned after ${(nowMs - startMs) / 1000} s")
                    rawNote("forward learned after ${(nowMs - startMs) / 1000} s")
                }
            }
        }

        /** [v] with its part along the world's vertical removed (phone axes). */
        private fun level(v: DoubleArray): DoubleArray {
            val ux = r[6].toDouble(); val uy = r[7].toDouble(); val uz = r[8].toDouble()
            val d = v[0] * ux + v[1] * uy + v[2] * uz
            return doubleArrayOf(v[0] - d * ux, v[1] - d * uy, v[2] - d * uz)
        }

        /** A second of lean counts only if the gyro turned as much as GPS saw. */
        private fun checkHeading(prev: Location, loc: Location, dt: Double) {
            val nowMs = SystemClock.elapsedRealtime()
            val canCheck = prev.hasBearing() && loc.hasBearing() && loc.speed * 3.6 >= 20 && prev.speed * 3.6 >= 20
            if (!canCheck) {
                // Over a gap there's nothing to vouch for the turning, so it isn't counted.
                if (dt > 3.0) interval.clear() else commit(nowMs)
                return
            }
            val gpsYaw = MotionMath.gpsYawRate(prev.bearing.toDouble(), loc.bearing.toDouble(), dt)
            val gyroYaw = gyroTurn / dt
            val offDeg = Math.toDegrees(abs(gyroYaw - gpsYaw) * dt)
            if (raw != null) rawLine('Y', RawRows.heading(rawT(SystemClock.elapsedRealtimeNanos()), gpsYaw, gyroYaw, offDeg))
            if (offDeg > 12) {
                bodySkippedS += dt
                interval.clear()
                peak.clearWindow()
                return
            }
            // Small, slow correction of the drift from GPS while moving.
            if (offDeg < 6) bias += 0.05 * (gyroYaw - gpsYaw)
            commit(nowMs)
        }

        private fun commit(nowMs: Long) {
            if (interval.isEmpty()) return
            var strongest = 0.0
            for ((at, lean) in interval) {
                peak.add(at, lean)
                if (abs(lean) > abs(strongest)) strongest = lean
            }
            out += "L ${Clock.now()} ${(strongest * 10).toInt()}"
            interval.clear()
            if (out.size >= 30) flush()
        }

        /** Checks finished pushes against GPS. */
        private fun settle(nowMs: Long, loc: Location) {
            val it = pending.iterator()
            while (it.hasNext()) {
                val c = it.next()
                if (c.endAt > nowMs) continue
                it.remove()
                val before = speeds.lastOrNull { s -> s.first <= c.startAt } ?: speeds.firstOrNull()
                val after = speeds.firstOrNull { s -> s.first >= c.endAt } ?: speeds.lastOrNull()
                if (before == null || after == null || after.first <= before.first) continue
                val gpsG = (after.second - before.second) / ((after.first - before.first) / 1000.0) / MotionMath.G
                if (HardEvents.confirmed(c, gpsG)) {
                    record(
                        c.kind, c.peakG, (after.first - before.first) / 1000.0, loc.latitude, loc.longitude,
                        before.second, after.second, c.startAt, c.endAt, ", from the phone and GPS",
                    )
                } else {
                    ignoredPushes++
                    AppLog.d("Motion", "Push of %.2f g not matched by GPS (%.2f g): bump or body movement, ignored".format(c.peakG, gpsG))
                }
            }
        }

        /** Records a hard braking or launch, unless one was already recorded for the same stretch of road. */
        private fun record(
            kind: HardEvents.Kind, peakG: Double, seconds: Double, lat: Double, lng: Double,
            fromMs: Double, toMs: Double, startAt: Long, endAt: Long, how: String,
        ) {
            if (kind == lastEventKind && startAt - 2_000 <= lastEventEndMs && endAt + 2_000 >= lastEventStartMs) return
            lastEventStartMs = startAt; lastEventEndMs = endAt; lastEventKind = kind
            val tag = if (kind == HardEvents.Kind.BRAKING) "B" else "A"
            if (kind == HardEvents.Kind.BRAKING) { brakes++; brakeMax = maxOf(brakeMax, peakG) } else { accels++; accelMax = maxOf(accelMax, peakG) }
            val from = kmhOf(fromMs); val to = kmhOf(toMs)
            out += "E $tag ${Clock.now()} ${(peakG * 100).toInt()} ${(seconds * 10).toInt()} $lat $lng $from $to"
            val what = if (kind == HardEvents.Kind.BRAKING) "Hard braking" else "Hard acceleration"
            AppLog.d("Motion", "$what ${RideMotion.speedLine(from, to, seconds)} (%.2f g$how)".format(peakG))
        }

        private fun flush() {
            val c = ctx ?: return
            if (out.isEmpty()) return
            MotionStore.append(c, id, ArrayList(out))
            out.clear()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
}
