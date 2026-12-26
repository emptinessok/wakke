package io.github.emptinessok.smena.alarm

import android.content.Context
import android.os.PowerManager

/** Не даёт процессору уснуть между приходом будильника и запуском службы. */
internal object AlarmWakeLock {
    private var lock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquire(context: Context) {
        val current = lock ?: context.applicationContext
            .getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "smena:ring")
            .also {
                it.setReferenceCounted(false)
                lock = it
            }
        current.acquire(15 * 60 * 1000L)
    }

    @Synchronized
    fun release() {
        lock?.takeIf { it.isHeld }?.release()
    }
}
