package io.github.emptinessok.smena.alarm

import android.content.Context
import android.util.Log
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.backedUp
import io.github.emptinessok.smena.data.Store
import java.time.Instant

/** Единственная дверь для изменений: сохранить и сразу переставить системный будильник. */
object Alarms {
    fun update(context: Context, change: (AlarmState) -> AlarmState): AlarmState = synchronized(Store) {
        val next = change(Store.read(context))
        Store.write(context, next)
        Scheduler.sync(context)
        next
    }

    /** То же посреди звонка: из-за сбоя он оборваться не должен. */
    fun tryUpdate(context: Context, change: (AlarmState) -> AlarmState) {
        runCatching { update(context, change) }.onFailure { Log.e(TAG, "cannot update", it) }
    }

    /** Ставит за сигналом ещё один такой же или отодвигает его, см. [backedUp]. */
    fun backUp(context: Context, ringing: Ringing) = tryUpdate(context) {
        it.backedUp(
            Instant.now(), ringing.label, ringing.snoozeCount, ringing.sound, ringing.volume, ringing.alarmId,
        )
    }
}
