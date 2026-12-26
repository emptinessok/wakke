package io.github.emptinessok.smena.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.emptinessok.smena.core.DEFAULT_VOLUME
import io.github.emptinessok.smena.core.Loss
import io.github.emptinessok.smena.core.MISSED_WINDOW
import io.github.emptinessok.smena.core.Sounds
import io.github.emptinessok.smena.core.afterFiring
import io.github.emptinessok.smena.core.heard
import io.github.emptinessok.smena.core.label
import io.github.emptinessok.smena.core.mark
import io.github.emptinessok.smena.core.nextFiring
import io.github.emptinessok.smena.data.Store
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_FIRE -> fire(context, intent)
            ACTION_MUSIC -> music(context, intent)
            ACTION_CANCEL_SNOOZE -> {
                val alarmId = intent.getIntExtra(EXTRA_ALARM, 0).takeIf { it > 0 }
                Alarms.update(context) { it.withoutSnooze(alarmId) }
            }
        }
    }

    private fun fire(context: Context, intent: Intent) {
        val at = Instant.ofEpochMilli(intent.getLongExtra(Scheduler.EXTRA_AT, 0))
        val catchUp = intent.getBooleanExtra(Scheduler.EXTRA_CATCH_UP, false)
        // Пояс, по которому ставили: он мог смениться, когда сигнал был уже в пути.
        val zone = intent.getStringExtra(Scheduler.EXTRA_ZONE)?.let { runCatching { ZoneId.of(it) }.getOrNull() }
            ?: ZoneId.systemDefault()
        val state = Store.read(context)
        val firing = state.nextFiring(at.minusMillis(1), zone)?.takeIf { it.at == at }
        if (catchUp) {
            // Нужен, только если пояс прежний, а будильник всё ещё включён и сам прозвенеть не успел.
            if (zone != ZoneId.systemDefault() || firing == null || firing.heard(Store.rung(context))) return
        } else {
            // Был уже в пути: второй раз тот же самый, отменённый под музыку или запасной того, что и так звонит.
            val gone = at == RingService.cancelled || RingService.ringing.value?.let { it.until == null } == true
            if (Store.isDuplicate(context, at) || firing == null && gone) return
            // Часы перевели далеко вперёд: звонок уже записали в пропущенные, а система его всё-таки прислала.
            if (Duration.between(at, Instant.now()) > MISSED_WINDOW) Notifications.cancelNotRung(context)
        }

        Store.markFired(context, at, firing?.mark)
        // Об остальных пропущенных уже сказано в уведомлении: второй раз их не разбираем.
        if (catchUp) Store.setArmed(context, null, zone)
        val ringing = Ringing(
            label = firing?.let { label(it) } ?: "Будильник",
            snoozeCount = firing?.snoozeCount ?: 0,
            sound = firing?.sound ?: Sounds.DEFAULT,
            volume = firing?.volume ?: DEFAULT_VOLUME,
            alarmId = firing?.alarmId,
            gentle = firing?.musicAt != null,
        )
        Log.i(TAG, "fired $at")

        // Сначала ставим следующий: даже если с сигналом что-то случится, он не пропадёт.
        Alarms.tryUpdate(context) { it.afterFiring(at, zone) }

        val started = start(context, ringing)
        // Не дожидаясь службы: до звука она может и не дойти.
        Alarms.backUp(context, ringing)
        if (!started) Notifications.showFallback(context, ringing)
        if (firing != null) Store.record(context, mapOf(firing.mark to if (started) null else Loss.REFUSED))
    }

    /** Пора включать тихую музыку. Без неё можно и обойтись: сам звонок в системе стоит отдельно. */
    private fun music(context: Context, intent: Intent) {
        val at = Instant.ofEpochMilli(intent.getLongExtra(Scheduler.EXTRA_AT, 0))
        val next = Store.read(context).nextFiring(Instant.now(), ZoneId.systemDefault())
        // Опоздала, или звонок уже не тот.
        if (next == null || next.at != at || next.musicAt == null) return
        val music = Ringing(label(next), snoozeCount = 0, sound = next.gentle.sound, volume = next.volume, until = at)
        if (!start(context, music)) AlarmWakeLock.release()
    }

    /** Запускает службу. false: Android не дал, на Android 13 он при этом может и промолчать, вернув null. */
    private fun start(context: Context, ringing: Ringing): Boolean {
        AlarmWakeLock.acquire(context)
        return runCatching {
            context.startForegroundService(RingService.ringIntent(context, ringing)) != null || RingService.bind(context, ringing)
        }
            .onFailure { Log.e(TAG, "cannot start ring service", it) }
            .getOrDefault(false)
    }

    companion object {
        const val ACTION_FIRE = "io.github.emptinessok.smena.FIRE"
        const val ACTION_MUSIC = "io.github.emptinessok.smena.MUSIC"
        const val ACTION_CANCEL_SNOOZE = "io.github.emptinessok.smena.CANCEL_SNOOZE"

        /** Номер отложенного будильника; 0: отложен сигнал графика смен. */
        const val EXTRA_ALARM = "alarm"
    }
}
