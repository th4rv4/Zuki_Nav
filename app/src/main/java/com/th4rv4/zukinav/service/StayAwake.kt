package com.th4rv4.zukinav.service

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import com.th4rv4.zukinav.util.AppLog

/**
 * Keeps the phone's processor awake while a ride's route or lean is recorded; the screen can
 * still go off. Without it, a phone in a pocket that isn't using GPS dozes
 * for seconds at a time mid-ride, and reconnecting to the dash waits for the
 * phone to wake up.
 *
 * It lets go when the bike is judged off, and by itself [HOLD_MS] after the
 * dash was last heard, so nothing can leave the phone awake while parked.
 */
class StayAwake(private val ctx: Context) {

    private var lock: PowerManager.WakeLock? = null
    private var renewedAt = 0L

    /** The dash was just heard, or is being looked for mid-ride. */
    @Synchronized
    fun hold() {
        val now = SystemClock.elapsedRealtime()
        val l = lock
        val held = l?.isHeld == true
        if (held && now - renewedAt < RENEW_MS) return
        try {
            val w = l ?: (ctx.getSystemService(PowerManager::class.java) ?: return)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZukiNav:ride")
                .apply { setReferenceCounted(false) }
                .also { lock = it }
            w.acquire(HOLD_MS)
            renewedAt = now
            if (!held) AppLog.d("Dash", "Keeping the phone awake to record the ride")
        } catch (e: Exception) {
            AppLog.d("Dash", "Could not keep the phone awake: $e")
        }
    }

    /** The bike is off. */
    @Synchronized
    fun release() {
        val l = lock ?: return
        if (!l.isHeld) return
        try {
            l.release()
            AppLog.d("Dash", "Letting the phone sleep")
        } catch (_: Exception) {
        }
    }

    companion object {
        /** How long it holds after the dash was last heard: longer than it takes to judge the bike off. */
        const val HOLD_MS = 3 * 60_000L
        /** The dash speaks every few seconds; renewing this often is plenty. */
        const val RENEW_MS = 60_000L
    }
}
