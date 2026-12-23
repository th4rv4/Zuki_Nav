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
 *  - which way is forward: worked out from GPS speeding up, slowing down and
 *    turning, in the sensors' own level frame, so a phone that shifts in the
 *    pocket changes nothing (see [PushFrame]);
 *  - head checks and body movement: a second of lean only counts if the
 *    gyro's turning matches the turn GPS saw, and the sideways push the phone
 *    felt has its say in how deep it was;
 *  - leg swings, potholes and bumps: braking and acceleration only count when
 *    the bike's speed really changed;
 *  - GPS speed jumping as it catches up after a corner or trees: the phone has
 *    to have felt the push, whatever GPS says;
 *  - hard stops that make GPS unsure of its own speed: the dash's speed can
 *    vouch for them instead;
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
    /** The ride that has been told in the log that location is off, so it is said once. */
    private var saidOffFor: Long? = null

    /**
     * Starts (or carries on) recording ride [id]. Called with every reading from the dash, so
     * it also notices location going off or on mid-ride: nothing here can be worked out
     * without GPS, so the sensors are left off until it's back. Main thread.
     */
    fun start(ctx: Context, id: Long) {
        val gpsOn = gpsOn(ctx)
        if (recordingId == id && running && gpsOn) return
        if (recordingId != null && recordingId != id) stop()
        recordingId = id
        if (!gpsOn) {
            if (running) {
                running = false
                handler?.post { session.end("location off") }
            }
            if (saidOffFor != id) {
                saidOffFor = id
                AppLog.d("Motion", "Location is off or not allowed: not measuring until it's on")
            }
            return
        }
        saidOffFor = null
        appContext = ctx.applicationContext
        val h = handler ?: run {
            val t = HandlerThread("motion").also { it.start() }
            thread = t
            Handler(t.looper).also { handler = it }
        }
        running = true
        h.post { session.begin(ctx.applicationContext, id) }
    }

    private fun gpsOn(ctx: Context): Boolean = try {
        Places.hasForeground(ctx) &&
            ctx.getSystemService(LocationManager::class.java)?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
    } catch (_: Exception) {
        false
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

    /** The kinds of row in a raw-readings file that are counted (see [RawRows]). */
    private const val RAW_KINDS = "GANRPCYFKD"

    /** Speed accuracy (m/s) GPS has to report for a fix to settle a hard push by itself. */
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
        private val frame = PushFrame()
        private var lastAccelNs = 0L
        private val events = HardEvents()
        private val pending = ArrayList<HardEvents.Candidate>()
        private var scannedTo = 0L          // pushes up to here have been looked through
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
            val summary = "minutes=$mins hz=%.0f gaps=$gaps maxGapMs=$maxGapMs gpsPoorS=${gpsPoorMs / 1000} bridgedS=${bridgedMs / 1000} bodySkippedS=%.0f bias=%.4f stops=$biasStops forwardAfterS=$lockedAfterS relearns=0 right=%.0f left=%.0f cornerG=%.2f brakeG=%.2f brakes=$brakes accelG=%.2f accels=$accels ignored=$ignoredPushes"
                .format(hz, bodySkippedS, bias, peak.right, peak.left, cornerG, brakeMax, accelMax)
            out += "S $summary"
            flush()
            AppLog.d(
                "Motion",
                "Stopped ($why) after $mins min: sensors %.0f Hz, $gaps gaps (longest $maxGapMs ms), weak GPS ${gpsPoorMs / 1000} s (lean carried on by the phone for ${bridgedMs / 1000} s of it), body moves skipped %.0f s, gyro drift %.4f rad/s from $biasStops stops, forward learned after ${if (lockedAfterS < 0) "-" else "$lockedAfterS s"}"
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
            frame.reset(); lastAccelNs = 0; scannedTo = 0
            gravity.reset(); bridge.clear(); bridgedMs = 0; lastAnyMs = 0
            events.reset(); pending.clear(); lockedAfterS = -1
            interval.clear(); peak.reset()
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
                frame.forget(); events.reset()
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
            frame.turned(corrected * dt)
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
            if (!hasR) return
            val dt = if (lastAccelNs == 0L) 0.02 else ((tNs - lastAccelNs) / 1e9).coerceIn(0.001, 0.5)
            lastAccelNs = tNs
            val nowMs = SystemClock.elapsedRealtime()
            // The level part, in the sensors' own frame: the first two rows of the rotation matrix.
            frame.push(
                nowMs,
                r[0] * a[0] + r[1] * a[1] + r[2] * a[2],
                r[3] * a[0] + r[4] * a[1] + r[5] * a[2],
            )
            frame.alongNow()?.let { bridge.add(nowMs, it, dt) }
        }

        fun onLocationChanged(loc: Location) {
            if (!active) return
            val nowMs = SystemClock.elapsedRealtime()
            val sane = loc.hasSpeed() && loc.hasAccuracy() && loc.accuracy <= 20f
            val speedAcc = if (loc.hasSpeedAccuracy()) loc.speedAccuracyMetersPerSecond else 0f
            val strict = sane && speedAcc <= STRICT_SPEED_ACC
            val good = sane && speedAcc <= LEAN_SPEED_ACC
            val prev = lastFix
            // Seconds since the last fix that was good enough to use (a weak one doesn't reset it).
            val dt = if (lastFixMs == 0L) 0.0 else (nowMs - lastFixMs) / 1000.0
            val sinceAny = if (lastAnyMs == 0L) 0.0 else (nowMs - lastAnyMs) / 1000.0
            lastAnyMs = nowMs
            if (raw != null) rawFix(loc, strict)
            if (sane && speedAcc <= EVENT_SPEED_ACC) {
                runs.add(nowMs, loc.speed.toDouble(), strict)?.let { onRun(it, loc, nowMs) }
            }
            checkWaiting(nowMs)
            if (sane && speedAcc <= EVENT_SPEED_ACC) {
                frame.fix(nowMs, loc.speed.toDouble(), speedAcc.toDouble(), if (loc.hasBearing()) loc.bearing.toDouble() else null)
                if (frame.ready && lockedAfterS < 0) {
                    lockedAfterS = (nowMs - startMs) / 1000
                    AppLog.d("Motion", "Forward learned after $lockedAfterS s")
                    rawNote("forward learned after $lockedAfterS s")
                }
            }
            findPushes()
            settle(nowMs, loc)
            lastFixStrict = strict
            if (!good) {
                if (sinceAny in 0.0..5.0) gpsPoorMs += (sinceAny * 1000).toLong()
                // The phone carries the speed on for a few seconds, so what was measured so far is kept
                // and checked against GPS at the next good fix. Past that, start again.
                if (lastFix != null && dt > BRIDGE_S) {
                    interval.clear(); gyroTurn = 0.0
                    lastFix = null
                }
                return
            }
            val speed = loc.speed.toDouble()
            if (strict) {
                speeds.addLast(nowMs to speed)
                while (speeds.size > 30) speeds.removeFirst()
            }
            if (prev != null && dt in 0.5..BRIDGE_S) {
                checkHeading(prev, loc, dt)
            } else {
                if (prev != null && dt > BRIDGE_S) interval.clear()
                commit(nowMs)
            }
            if (raw != null) {
                rawLine('F', RawRows.forward(rawT(SystemClock.elapsedRealtimeNanos()), frame.learned, frame.ready, 0))
                raw?.flush()
            }
            gyroTurn = 0.0
            lastFix = loc; lastFixMs = nowMs; speedMs = speed; speedAtMs = nowMs
            if (frame.ready) bridge.anchor(nowMs, speed) else bridge.clear()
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

        /**
         * GPS saw the speed change hard for a few seconds. Once the push along the road is known
         * it decides by itself; until then GPS counts only if the phone was pushed hard enough too.
         */
        private fun onRun(run: SpeedRuns.Run, loc: Location, nowMs: Long) {
            if (hasR && lastAccelNs != 0L) {   // a phone without a motion sensor has only GPS and the dash to go on
                if (frame.ready) return
                val mark = if (run.kind == HardEvents.Kind.BRAKING) HardEvents.BRAKE_G else HardEvents.ACCEL_G
                val felt = frame.heldPush(run.startMs - 1_000, run.endMs)
                if (felt < mark) {
                    AppLog.d("Motion", "${runName(run)} seen by GPS, but the phone only felt %.2f g: ignored".format(felt))
                    return
                }
                record(run.kind, minOf(felt, maxOf(run.g, run.peakG)), run.seconds, loc.latitude, loc.longitude, run.fromMs, run.toMs, run.startMs, run.endMs, ", before forward was known")
                return
            }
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
            for ((at, turning) in interval) {
                val lean = frame.checkedLean(at, turning)
                peak.add(at, lean)
                if (abs(lean) > abs(strongest)) strongest = lean
            }
            out += "L ${Clock.now()} ${(strongest * 10).toInt()}"
            interval.clear()
            if (out.size >= 30) flush()
        }

        /** Looks through the pushes GPS now has headings for. */
        private fun findPushes() {
            val to = frame.knownUntil
            if (!frame.ready || to <= scannedTo) return
            for ((at, g) in frame.alongBetween(scannedTo, to)) events.add(at, g)?.let { pending += it }
            scannedTo = to
        }

        /** Checks finished pushes: did the bike's speed really change? GPS answers, or the dash when GPS can't. */
        private fun settle(nowMs: Long, loc: Location) {
            val it = pending.iterator()
            while (it.hasNext()) {
                val c = it.next()
                // GPS shows the end of a sharp change about a second late.
                if (frame.knownUntil < c.endAt + 1_300 && nowMs < c.endAt + 8_000) continue
                val braking = c.kind == HardEvents.Kind.BRAKING
                val gps = frame.speedsAround(braking, c.startAt, c.endAt)
                val by = if (gps != null && HardEvents.speedAgrees(c, gps.fromMs, gps.toMs)) "the phone and GPS" else null
                val sure = gps != null && gps.speedAcc <= STRICT_SPEED_ACC
                if (by == null && !sure && nowMs < c.endAt + 8_000 && dash.any) continue   // the dash may still say
                it.remove()
                val seen = if (by != null || sure) null else dash.around(braking, c.startAt, c.endAt)
                val dashSays = seen != null && HardEvents.speedAgrees(c, seen.first, seen.second)
                val from = if (dashSays) seen!!.first else gps?.fromMs
                val to = if (dashSays) seen!!.second else gps?.toMs
                if ((by != null || dashSays) && from != null && to != null) {
                    record(
                        c.kind, c.peakG, (c.endAt - c.startAt) / 1000.0, loc.latitude, loc.longitude,
                        from, to, c.startAt, c.endAt, ", from ${by ?: "the phone and the dash"}",
                    )
                } else {
                    ignoredPushes++
                    val what = if (braking) "Braking" else "Forward"
                    val saw = if (gps == null) "GPS was out" else "GPS went ${kmhOf(gps.fromMs)} → ${kmhOf(gps.toMs)} km/h"
                    AppLog.d("Motion", "$what push of %.2f g ignored: the phone felt %.0f km/h of change, $saw".format(c.peakG, c.changeMs * 3.6))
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
            val secs = HardEvents.secondsFor(seconds, from, to, peakG)
            // With Record Route off, where the rider was is not kept here either.
            val place = if (ctx?.let { Prefs(it).recordRoute } == true) "$lat $lng" else "- -"
            out += "E $tag ${Clock.now()} ${(peakG * 100).toInt()} ${(secs * 10).toInt()} $place $from $to"
            val what = if (kind == HardEvents.Kind.BRAKING) "Hard braking" else "Hard acceleration"
            AppLog.d("Motion", "$what ${RideMotion.speedLine(from, to, secs)} (%.2f g$how)".format(peakG))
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
