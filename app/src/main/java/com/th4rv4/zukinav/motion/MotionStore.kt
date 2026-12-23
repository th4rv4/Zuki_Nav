package com.th4rv4.zukinav.motion

import android.content.Context
import com.th4rv4.zukinav.util.AppLog
import java.io.File

/**
 * Each ride's lean and g-force readings as a small text file,
 * motion/<trip id>.txt, with or without a route. One line each:
 *  - `L <time> <lean, tenths of a degree, right positive>` once a second
 *  - `E <B|A> <time> <peak g × 100> <seconds × 10> <lat> <lng>` a hard braking or acceleration; `- -` for the place when Record Route is off
 *  - `S <key=value ...>` a summary of one stretch of riding (the bike can be switched off and on in one ride)
 */
object MotionStore {

    private fun dir(ctx: Context) = File(ctx.applicationContext.filesDir, "motion").apply { mkdirs() }
    private fun file(ctx: Context, id: Long) = File(dir(ctx), "$id.txt")

    fun append(ctx: Context, id: Long, lines: List<String>) {
        if (lines.isEmpty()) return
        try {
            file(ctx, id).appendText(lines.joinToString("") { it + "\n" })
        } catch (e: Exception) {
            AppLog.d("Motion", "Could not save readings: $e")
        }
    }

    fun read(ctx: Context, id: Long): List<String> = try {
        file(ctx, id).takeIf { it.exists() }?.readLines().orEmpty()
    } catch (e: Exception) {
        emptyList()
    }

    fun join(ctx: Context, firstId: Long, secondId: Long) {
        val second = file(ctx, secondId)
        if (!second.exists()) return
        try {
            file(ctx, firstId).appendText(second.readText())
            second.delete()
        } catch (e: Exception) {
            AppLog.d("Motion", "Could not join readings: $e")
        }
    }

    fun delete(ctx: Context, id: Long) {
        file(ctx, id).delete()
    }

    /** Removes files whose trip no longer exists. */
    fun prune(ctx: Context, keep: Set<Long>, recording: Long?) {
        dir(ctx).listFiles()?.forEach { f ->
            val id = f.nameWithoutExtension.toLongOrNull() ?: return@forEach
            if (id !in keep && id != recording) f.delete()
        }
    }
}
