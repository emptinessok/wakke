package io.github.emptinessok.smena.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import io.github.emptinessok.smena.core.Firing
import io.github.emptinessok.smena.core.Loss
import io.github.emptinessok.smena.core.catchUp
import io.github.emptinessok.smena.core.mark
import io.github.emptinessok.smena.core.missed
import io.github.emptinessok.smena.core.nextFiring
import io.github.emptinessok.smena.core.withoutPassed
import io.github.emptinessok.smena.data.Store
import io.github.emptinessok.smena.ui.CapyWidget
import io.github.emptinessok.smena.ui.MainActivity
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

const val TAG = "Smena"

/**
 * Держит в системе ровно один будильник: ближайший. Ставится через setAlarmClock,
 * который будит телефон и в режиме энергосбережения, и во сне.
 */
object Scheduler {
    const val EXTRA_AT = "at"
    const val EXTRA_ZONE = "zone"
    const val EXTRA_CATCH_UP = "catch_up"

    private const val REQUEST_ALARM = 1
    private const val REQUEST_CATCH_UP = 2
    private const val REQUEST_OPEN = 3
    private const val REQUEST_MUSIC = 4

    fun canScheduleExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Переставляет будильник по текущему состоянию. Вызывать можно сколько угодно раз. */
    fun sync(context: Context): Unit = synchronized(Store) {
        val app = context.applicationContext
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val saved = Store.read(app)

        val fired = Store.lastFired(app)
        val armed = Store.armed(app)
        val armedZone = Store.armedZone(app) ?: zone
        val missed = saved.missed(armed, fired, now, zone, armedZone, Store.rung(app))
        val late = missed.catchUp(now, armedZone)
        if (late != null) {
            Log.i(TAG, "missed ${late.at}, ringing now")
            set(app, now.plusSeconds(2), operation(app, REQUEST_CATCH_UP, late.at, zone, catchUp = true))
        }

        // Если сигнал пришёл на долю секунды раньше срока, не ставим его же второй раз.
        val after = fired?.takeIf { it.isAfter(now) && Duration.between(now, it) < Duration.ofMinutes(1) } ?: now

        // Прошедшие уже не зазвонят: показываем их выключенными. Пока догоняем, ничего не трогаем: сигнал в пути.
        val state = if (late == null) saved.withoutPassed(now, zone) else saved
        if (state != saved) Store.write(app, state)

        val next = state.nextFiring(after, zone)
        if (next == null) {
            disarm(app)
            Log.i(TAG, "nothing to arm")
        } else {
            set(app, next.at, operation(app, REQUEST_ALARM, next.at, zone, catchUp = false))
            Log.i(TAG, "armed ${next.at}")
        }
        // Пока догоняющий не прозвенел, прежнюю отметку не трогаем: следующий вызов решит так же и не потеряет его.
        if (late == null) Store.setArmed(app, next?.at, zone)
        syncMusic(app, next, now, fired)

        Notifications.keepSnoozed(app, state.snoozes)
        val notRung = missed.filter { it != late }
        if (notRung.isNotEmpty()) {
            Log.i(TAG, "missed ${notRung.joinToString { "${it.at}" }}")
            // Срок, на который стоял системный будильник, ещё не подошёл: звонок пропал из-за смены пояса.
            val zoneChanged = armed != null && armed.isAfter(now)
            val booted = now.minusMillis(SystemClock.elapsedRealtime())
            Store.record(app, notRung.associate {
                it.mark to if (zoneChanged) Loss.ZONE else if (it.at.isBefore(booted)) Loss.OFF else Loss.STOPPED
            })
            Notifications.showNotRung(app, notRung, zoneChanged)
        }
        CapyWidget.refresh(app)
    }

    /** Тихая музыка перед ближайшим звонком: ставит её, а ту, что играет зря, выключает. */
    private fun syncMusic(context: Context, next: Firing?, now: Instant, fired: Instant?) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val musicAt = next?.musicAt
        val operation = operation(context, REQUEST_MUSIC, next?.at ?: Instant.EPOCH, ZoneId.systemDefault(), catchUp = false)
        // Не через setAlarmClock: он показывает своё время на блокировке, а там место времени звонка.
        if (musicAt != null && musicAt.isAfter(now) && canScheduleExact(context)) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, musicAt.toEpochMilli(), operation)
            Log.i(TAG, "music at $musicAt")
        } else {
            manager.cancel(operation)
        }
        // Звонок, которого она ждёт, отменили или передвинули. А если он как раз пришёл, служба сменит её сама.
        val playing = RingService.ringing.value?.until ?: return
        val due = next?.at == playing && musicAt != null && !musicAt.isAfter(now)
        if (!due && playing != fired) {
            runCatching { context.startService(RingService.actionIntent(context, RingService.ACTION_HUSH)) }
        }
    }

    /** Тот же звонок, что придёт от системы: им служба подстраховывается, пока играет музыка. Пояс тоже тот, по которому ставили. */
    fun ringIntent(context: Context, at: Instant): Intent =
        intent(context, AlarmReceiver.ACTION_FIRE, at, Store.armedZone(context) ?: ZoneId.systemDefault())

    /**
     * Снимает будильник вместе с заявкой. После обновления приложения это нужно перед [sync]:
     * у заявки прежней версии система поменяла бы только данные, а флаги остались бы прежними.
     */
    fun disarm(context: Context) {
        val old = operation(context, REQUEST_ALARM, Instant.EPOCH, ZoneId.systemDefault(), catchUp = false)
        // Android 8 вместе с заявкой сам будильник не снимает.
        context.getSystemService(AlarmManager::class.java).cancel(old)
        old.cancel()
    }

    private fun set(context: Context, at: Instant, operation: PendingIntent) {
        val manager = context.getSystemService(AlarmManager::class.java)
        if (canScheduleExact(context)) {
            val open = PendingIntent.getActivity(
                context, REQUEST_OPEN, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at.toEpochMilli(), open), operation)
        } else {
            // Разрешение отозвали (возможно на Android 12). Неточный лучше, чем никакого.
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), operation)
        }
    }

    private fun operation(context: Context, request: Int, at: Instant, zone: ZoneId, catchUp: Boolean): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            request,
            intent(context, if (request == REQUEST_MUSIC) AlarmReceiver.ACTION_MUSIC else AlarmReceiver.ACTION_FIRE, at, zone)
                .putExtra(EXTRA_CATCH_UP, catchUp),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun intent(context: Context, action: String, at: Instant, zone: ZoneId): Intent =
        Intent(context, AlarmReceiver::class.java)
            .setAction(action)
            // Срочный. На Android 13 и раньше обычный ждёт в общей очереди за чужими: опаздывал на 35 с.
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            .putExtra(EXTRA_AT, at.toEpochMilli())
            .putExtra(EXTRA_ZONE, zone.id)
}
