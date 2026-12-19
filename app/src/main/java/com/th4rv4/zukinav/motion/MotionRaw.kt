package com.th4rv4.zukinav.motion

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.IOException
import java.util.Locale

/**
 * The rows of a raw-readings file (Bike › Motion › Save Raw Readings For
 * Testing). One text line each, the first letter says what it is:
 *
 *  - `# key=value ...`  what the session was (phone, app, sensors, time zero)
 *  - `G t x y z acc`    gyroscope, rad/s
 *  - `A t x y z acc`    accelerometer, m/s², gravity included
 *  - `N t x y z acc`    linear acceleration, m/s², gravity removed by the phone
 *  - `R t x y z w acc`  game rotation vector (no compass)
 *  - `P t fix speed speedAcc bearing bearingAcc acc good wall`  one GPS fix, only when it arrives
 *  - `C t turn smoothed drift lean`  turning around the vertical, as the app worked it out
 *  - `Y t gpsTurn gyroTurn offDeg`   the GPS-against-gyro heading check
 *  - `F t samples locked relearns`   how far learning "forward" has got
 *  - `D t kmh`          the dash's own speed, every few seconds
 *  - `K t text`         a calibration event, in words
 *  - `Z key=value ...`  how many rows of each kind, at the end
 *
 * `t` is nanoseconds since the `t0` in the header, on the clock sensors and
 * GPS fixes both use, so a row is never moved to another moment. A missing
 * number is `-`. Places are never written.
 */
object RawRows {
    private fun f(v: Double, decimals: Int) = String.format(Locale.US, "%.${decimals}f", v)
    private fun opt(v: Double?, decimals: Int) = if (v == null || v.isNaN()) "-" else f(v, decimals)

    fun header(pairs: List<Pair<String, String>>): String =
        "# " + pairs.joinToString(" ") { (k, v) -> "$k=${v.replace(' ', '_').replace('\n', '_')}" }

    fun gyro(t: Long, x: Double, y: Double, z: Double, acc: Int) = "G $t ${f(x, 4)} ${f(y, 4)} ${f(z, 4)} $acc"
    fun accel(t: Long, x: Double, y: Double, z: Double, acc: Int) = "A $t ${f(x, 3)} ${f(y, 3)} ${f(z, 3)} $acc"
    fun linear(t: Long, x: Double, y: Double, z: Double, acc: Int) = "N $t ${f(x, 3)} ${f(y, 3)} ${f(z, 3)} $acc"

    /** The rotation vector is x, y, z and (on nearly every phone) w; w is worked out when the phone leaves it out. */
    fun rotation(t: Long, v: FloatArray, acc: Int): String {
        val x = v[0].toDouble(); val y = v[1].toDouble(); val z = v[2].toDouble()
        val w = if (v.size > 3) v[3].toDouble() else kotlin.math.sqrt(maxOf(0.0, 1.0 - x * x - y * y - z * z))
        return "R $t ${f(x, 5)} ${f(y, 5)} ${f(z, 5)} ${f(w, 5)} $acc"
    }

    fun fix(
        t: Long, fixNs: Long, speed: Double?, speedAcc: Double?, bearing: Double?, bearingAcc: Double?,
        accuracy: Double?, good: Boolean, wallMs: Long,
    ) = "P $t $fixNs ${opt(speed, 3)} ${opt(speedAcc, 2)} ${opt(bearing, 1)} ${opt(bearingAcc, 1)} ${opt(accuracy, 1)} ${if (good) 1 else 0} $wallMs"

    fun lean(t: Long, turn: Double, smoothed: Double, drift: Double, leanDeg: Double) =
        "C $t ${f(turn, 4)} ${f(smoothed, 4)} ${f(drift, 5)} ${f(leanDeg, 2)}"

    fun heading(t: Long, gpsTurn: Double, gyroTurn: Double, offDeg: Double) =
        "Y $t ${f(gpsTurn, 4)} ${f(gyroTurn, 4)} ${f(offDeg, 1)}"

    fun forward(t: Long, samples: Int, locked: Boolean, relearns: Int) = "F $t $samples ${if (locked) 1 else 0} $relearns"

    fun dash(t: Long, kmh: Int) = "D $t $kmh"

    fun note(t: Long, text: String) = "K $t ${text.replace('\n', ' ')}"

    fun end(counts: List<Pair<String, Long>>) = "Z " + counts.joinToString(" ") { (k, v) -> "$k=$v" }
}

/** Appends lines to one raw-readings file and stops, with a note, when it reaches [capBytes]. */
class RawWriter(file: File, private val capBytes: Long = CAP) {
    private var out: BufferedWriter? = try {
        BufferedWriter(FileWriter(file, true), 64 * 1024)
    } catch (e: IOException) {
        null
    }
    private var bytes = file.length()

    /** True once the file is at its limit, or couldn't be opened. */
    var full = out == null || bytes >= capBytes
        private set

    init {
        if (full) close()
    }

    fun line(s: String) {
        val w = out ?: return
        if (full) return
        try {
            w.write(s); w.write("\n")
            bytes += s.length + 1
            if (bytes >= capBytes) {
                w.write("# limit reached, no more readings saved\n")
                full = true
                close()
            }
        } catch (e: IOException) {
            full = true
            close()
        }
    }

    fun flush() {
        try { out?.flush() } catch (_: IOException) { close() }
    }

    fun close() {
        try { out?.flush(); out?.close() } catch (_: IOException) {}
        out = null
    }

    companion object {
        /** About two hours of riding; a test ride is far shorter. */
        const val CAP = 80L * 1024 * 1024
    }
}

/**
 * Raw-readings files live apart from the ride's own files, in the app's
 * folder on shared storage, as `<trip id>_<start time>.txt`: easy to pull
 * off the phone, and left out of backups.
 */
object MotionRawStore {
    private const val FOLDER = "motion-raw"

    fun dir(ctx: Context): File {
        val app = ctx.applicationContext
        return (app.getExternalFilesDir(FOLDER) ?: File(app.filesDir, FOLDER)).apply { mkdirs() }
    }

    fun file(ctx: Context, tripId: Long, startedMs: Long) = File(dir(ctx), "${tripId}_$startedMs.txt")

    fun idOf(f: File): Long? = f.name.substringBefore('_').toLongOrNull()

    /** Removes files whose trip no longer exists. */
    fun prune(dir: File, keep: Set<Long>, recording: Long?) {
        dir.listFiles()?.forEach { f ->
            val id = idOf(f) ?: return@forEach
            if (id !in keep && id != recording) f.delete()
        }
    }

    fun delete(dir: File, id: Long) {
        dir.listFiles()?.forEach { f -> if (idOf(f) == id) f.delete() }
    }

    /** Two rides joined into one: the second's files carry on under the first's id. */
    fun join(dir: File, firstId: Long, secondId: Long) {
        dir.listFiles()?.forEach { f ->
            if (idOf(f) == secondId) f.renameTo(File(dir, "${firstId}_${f.name.substringAfter('_')}"))
        }
    }

    fun prune(ctx: Context, keep: Set<Long>, recording: Long?) = prune(dir(ctx), keep, recording)
    fun delete(ctx: Context, id: Long) = delete(dir(ctx), id)
    fun join(ctx: Context, firstId: Long, secondId: Long) = join(dir(ctx), firstId, secondId)
}
