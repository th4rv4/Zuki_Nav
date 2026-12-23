package com.th4rv4.zukinav.thermal

import android.content.Context
import com.th4rv4.zukinav.util.AppLog
import java.io.File

/**
 * Each ride's engine temperatures as a small text file, temps/<trip id>.txt,
 * a line per reading: time;°C. They come from the bike, so they are kept with
 * or without GPS. Main thread for recording.
 */
object RideTemps {

    private var id: Long? = null
    private var last: ThermalSession.Sample? = null
    private val pending = ArrayList<ThermalSession.Sample>()

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "temps").apply { mkdirs() }
    private fun file(ctx: Context, id: Long) = File(dir(ctx), "$id.txt")

    /** A reading while ride [rideId] is open. */
    fun onReading(ctx: Context, rideId: Long, tempC: Int, now: Long) {
        if (id != rideId) {
            flush(ctx)
            id = rideId
            last = null
        }
        val s = ThermalSession.Sample(now, tempC)
        if (!worthKeeping(last, s)) return
        last = s
        pending += s
        if (pending.size >= FLUSH_EVERY) flush(ctx)
    }

    /** Writes what is waiting: when full, when the bike goes off and when the ride is saved. */
    fun flush(ctx: Context) {
        val ride = id ?: return
        if (pending.isEmpty()) return
        val text = pending.joinToString("") { encode(it) + "\n" }
        pending.clear()
        try {
            file(ctx, ride).appendText(text)
        } catch (e: Exception) {
            AppLog.d("Thermals", "Could not save the ride's temperatures: $e")
        }
    }

    /** The ride's readings between [start] and [end], oldest first; empty for rides from before they were kept. */
    fun read(ctx: Context, rideId: Long, start: Long, end: Long): List<ThermalSession.Sample> = try {
        file(ctx, rideId).takeIf { it.exists() }?.readLines().orEmpty()
            .mapNotNull { decode(it) }.filter { it.at in start..end + 10_000 }.sortedBy { it.at }
    } catch (e: Exception) {
        emptyList()
    }

    /** Adds ride [secondId]'s readings to ride [firstId]'s, for a merge. */
    fun join(ctx: Context, firstId: Long, secondId: Long) {
        val second = file(ctx, secondId)
        if (!second.exists()) return
        try {
            file(ctx, firstId).appendText(second.readText())
            second.delete()
        } catch (e: Exception) {
            AppLog.d("Thermals", "Could not join temperatures: $e")
        }
    }

    fun delete(ctx: Context, rideId: Long) {
        file(ctx, rideId).delete()
    }

    /** Removes files whose trip no longer exists. The ride being recorded stays. */
    fun prune(ctx: Context, keep: Set<Long>) {
        dir(ctx).listFiles()?.forEach { f ->
            val ride = f.nameWithoutExtension.toLongOrNull() ?: return@forEach
            if (ride !in keep && ride != id) f.delete()
        }
    }

    // ---- pure, for tests ------------------------------------------------------

    fun encode(s: ThermalSession.Sample) = "${s.at};${s.tempC}"

    fun decode(line: String): ThermalSession.Sample? {
        val f = line.trim().split(';')
        return ThermalSession.Sample(f[0].toLongOrNull() ?: return null, f.getOrNull(1)?.toIntOrNull() ?: return null)
    }

    /** Every change, and a steady engine now and then. */
    fun worthKeeping(last: ThermalSession.Sample?, next: ThermalSession.Sample): Boolean =
        last == null || next.tempC != last.tempC || next.at - last.at >= STEADY_MS

    private const val STEADY_MS = 15_000L
    private const val FLUSH_EVERY = 6
}
