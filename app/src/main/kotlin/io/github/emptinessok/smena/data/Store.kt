package io.github.emptinessok.smena.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import io.github.emptinessok.smena.alarm.AlarmSound
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.Loss
import io.github.emptinessok.smena.core.StateCodec
import io.github.emptinessok.smena.core.lastMonth
import io.github.emptinessok.smena.core.recorded
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Хранилище в области, защищённой устройством: оно читается сразу после перезагрузки,
 * ещё до того, как телефон разблокировали. Иначе будильник после ночной перезагрузки пропал бы.
 */
object Store {
    private const val FILE = "smena"
    private const val STATE = "state"
    private const val ARMED = "armed"
    private const val ARMED_ZONE = "armed_zone"
    private const val FIRED = "fired"
    private const val FIRED_ELAPSED = "fired_elapsed"
    private const val RUNG = "rung"
    private const val HISTORY = "history"
    private const val VOLUME = "restore_volume"
    private const val DUPLICATE_WINDOW_MS = 2 * 60 * 1000L

    private var cache: MutableStateFlow<AlarmState>? = null

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext
            .createDeviceProtectedStorageContext()
            .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    private fun flow(context: Context): MutableStateFlow<AlarmState> =
        cache ?: MutableStateFlow(
            StateCodec.decode(prefs(context).getString(STATE, null)) { AlarmSound.phoneVolume(context) },
        ).also { cache = it }

    fun observe(context: Context): StateFlow<AlarmState> = flow(context).asStateFlow()

    fun read(context: Context): AlarmState = flow(context).value

    @Synchronized
    fun write(context: Context, state: AlarmState) {
        // commit, а не apply: сразу после этого вызова процесс могут убить.
        prefs(context).edit().putString(STATE, StateCodec.encode(state)).commit()
        flow(context).value = state
    }

    /** Момент, на который сейчас поставлен будильник в системе. */
    fun armed(context: Context): Instant? = instant(context, ARMED)

    /** Часовой пояс, по которому его ставили; null: ставила версия до 1.4.2, она пояс не запоминала. */
    fun armedZone(context: Context): ZoneId? =
        prefs(context).getString(ARMED_ZONE, null)?.let { runCatching { ZoneId.of(it) }.getOrNull() }

    fun setArmed(context: Context, at: Instant?, zone: ZoneId) {
        prefs(context).edit().apply {
            if (at == null) remove(ARMED) else putLong(ARMED, at.toEpochMilli())
            putString(ARMED_ZONE, zone.id)
        }.commit()
    }

    fun lastFired(context: Context): Instant? = instant(context, FIRED)

    /** На какое время звонили за последние двое суток, см. mark в NextAlarm.kt. */
    fun rung(context: Context): Set<String> = prefs(context).getStringSet(RUNG, null).orEmpty()

    fun markFired(context: Context, at: Instant, mark: String?) {
        val recent = rung(context).filter { it > at.minus(Duration.ofDays(2)).toString() }
        prefs(context).edit()
            .putLong(FIRED, at.toEpochMilli())
            .putLong(FIRED_ELAPSED, SystemClock.elapsedRealtime())
            .putStringSet(RUNG, (recent + listOfNotNull(mark)).toSet())
            .commit()
    }

    /** Чем кончились звонки за последний месяц, см. History.kt. */
    fun history(context: Context): Set<String> =
        prefs(context).getStringSet(HISTORY, null).orEmpty().lastMonth(LocalDate.now())

    fun record(context: Context, ends: Map<String, Loss?>) {
        prefs(context).edit().putStringSet(HISTORY, history(context).recorded(ends)).commit()
    }

    /** Тот же самый звонок пришёл второй раз (обычный и догоняющий вместе). */
    fun isDuplicate(context: Context, at: Instant): Boolean {
        if (lastFired(context) != at) return false
        val passed = SystemClock.elapsedRealtime() - prefs(context).getLong(FIRED_ELAPSED, 0)
        return passed in 0..DUPLICATE_WINDOW_MS
    }

    /** Громкость будильника до того, как сигнал её поднял; null, если поднимать не пришлось. */
    fun volumeToRestore(context: Context): Int? {
        val prefs = prefs(context)
        return if (prefs.contains(VOLUME)) prefs.getInt(VOLUME, 0) else null
    }

    fun setVolumeToRestore(context: Context, level: Int?) {
        prefs(context).edit().apply { if (level == null) remove(VOLUME) else putInt(VOLUME, level) }.commit()
    }

    private fun instant(context: Context, key: String): Instant? {
        val prefs = prefs(context)
        return if (prefs.contains(key)) Instant.ofEpochMilli(prefs.getLong(key, 0)) else null
    }
}
