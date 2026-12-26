package io.github.emptinessok.smena.debug

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Log
import io.github.emptinessok.smena.alarm.Alarms
import io.github.emptinessok.smena.alarm.ImportResult
import io.github.emptinessok.smena.alarm.Notifications
import io.github.emptinessok.smena.alarm.RingService
import io.github.emptinessok.smena.alarm.Ringing
import io.github.emptinessok.smena.alarm.SoundLibrary
import io.github.emptinessok.smena.alarm.TAG
import io.github.emptinessok.smena.core.Alarm
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.Cycle
import io.github.emptinessok.smena.core.DEFAULT_VOLUME
import io.github.emptinessok.smena.core.Gentle
import io.github.emptinessok.smena.core.Patterns
import io.github.emptinessok.smena.core.Repeat
import io.github.emptinessok.smena.core.ShiftPlan
import io.github.emptinessok.smena.core.StateCodec
import io.github.emptinessok.smena.data.Store
import io.github.emptinessok.smena.ui.CapyWidget
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Команды для проверки на эмуляторе: `adb shell am broadcast -n …/.debug.DebugReceiver -a …`. */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action?.substringAfterLast('.')) {
            "ARM" -> arm(
                context,
                seconds = intent.getIntExtra("seconds", 60),
                snoozeMinutes = intent.getIntExtra("snooze", 10),
                weekly = intent.getBooleanExtra("weekly", false),
                gentle = intent.getIntExtra("gentle", 0),
            )
            "DEMO" -> demo(context)
            "CLEAR" -> {
                stop(context)
                Alarms.update(context) { AlarmState() }
            }
            "STOP" -> stop(context)
            // Временно: запасное уведомление, как будто службу запустить не дали.
            "FALLBACK" -> Notifications.showFallback(context, Ringing("Запасное", 0))
            "MELODY" -> intent.getStringExtra("uri")?.let { melody(context, it) }
            "OWN" -> own(context)
            "LOUD" -> loud(
                context,
                volume = intent.getIntExtra("volume", DEFAULT_VOLUME),
                rampSeconds = intent.getIntExtra("ramp", 30),
            )
            "VOLUME" -> volume(context, low = intent.getBooleanExtra("low", false))
            // Лаунчер спросит, добавить ли. Просить можно, только пока приложение открыто.
            "WIDGET" -> AppWidgetManager.getInstance(context)
                .requestPinAppWidget(ComponentName(context, CapyWidget::class.java), null, null)
            "STATE" -> Log.i(TAG, "state ${StateCodec.encode(Store.read(context)).replace('\n', ';')}")
        }
    }

    /**
     * Будильник через столько-то секунд, тем же путём, что и настоящий, с мелодией и громкостью смен.
     * weekly: по всем дням недели, то есть после звонка он должен встать на завтра.
     * gentle: за сколько минут до звонка начнётся тихая музыка, 0: без неё.
     */
    private fun arm(context: Context, seconds: Int, snoozeMinutes: Int, weekly: Boolean, gentle: Int) {
        val at = LocalDateTime.now().plusSeconds(seconds.toLong()).truncatedTo(ChronoUnit.SECONDS)
        Log.i(TAG, "debug arm ${at.atZone(ZoneId.systemDefault()).toEpochSecond()}")
        Alarms.update(context) {
            it.copy(settings = it.settings.copy(snoozeMinutes = snoozeMinutes)).withAlarm(
                Alarm(
                    id = it.nextAlarmId(),
                    name = "Проверка",
                    time = at.toLocalTime(),
                    repeat = if (weekly) Repeat.WEEKLY else Repeat.ONCE,
                    days = if (weekly) DayOfWeek.entries.toSet() else emptySet(),
                    dates = if (weekly) emptySet() else setOf(at.toLocalDate()),
                    sound = it.settings.shiftSound,
                    volume = it.settings.shiftVolume,
                    temporary = !weekly,
                    gentle = Gentle(gentle),
                ),
            )
        }
    }

    private fun demo(context: Context) {
        val today = LocalDate.now()
        val month = today.plusMonths(1).withDayOfMonth(1)
        Alarms.update(context) {
            AlarmState(
                plan = ShiftPlan(
                    cycle = Cycle.withTodayAt(Patterns.DAY_NIGHT, today, 0),
                    dayTime = LocalTime.of(6, 0),
                    nightTime = LocalTime.of(17, 30),
                ),
                alarms = listOf(
                    Alarm(
                        1, "Работа", LocalTime.of(7, 0), Repeat.WEEKLY,
                        days = setOf(
                            DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                            DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
                        ),
                    ),
                    Alarm(2, "Тренировка", LocalTime.of(9, 30), Repeat.WEEKLY, days = setOf(DayOfWeek.SATURDAY)),
                    Alarm(
                        3, "Подработка", LocalTime.of(7, 30), Repeat.DATES,
                        dates = listOf(4, 11, 12, 20, 27, 28).map { month.plusDays(it.toLong()) }.toSet(),
                    ),
                    Alarm(4, "Поезд", LocalTime.of(5, 40), Repeat.ONCE, dates = setOf(today), enabled = false),
                ),
                settings = it.settings,
            )
        }
    }

    /** Та же мелодия, что после выбора в настройках: копия у приложения и запись в настройках. */
    private fun melody(context: Context, uri: String) {
        val kept = SoundLibrary.keep(context, uri)
        Log.i(TAG, "debug melody kept=$kept")
        if (kept) Alarms.update(context) { it.copy(settings = it.settings.copy(shiftSound = uri)) }
    }

    /** Свой файл вместо мелодии смен: берём одну из встроенных и добавляем тем же путём, что и чужой файл. */
    private fun own(context: Context) {
        val result = SoundLibrary.add(context, Uri.parse("android.resource://${context.packageName}/raw/marimba"))
        Log.i(TAG, "debug own $result")
        if (result is ImportResult.Added) {
            Alarms.update(context) { it.copy(settings = it.settings.copy(shiftSound = result.sound)) }
        }
    }

    /** Громкость от 1 до 10 для смен и проверочного сигнала и за сколько секунд она нарастает. */
    private fun loud(context: Context, volume: Int, rampSeconds: Int) {
        Alarms.update(context) {
            it.copy(settings = it.settings.copy(shiftVolume = volume, rampSeconds = rampSeconds))
        }
    }

    /**
     * Все ползунки в самый низ или обратно на середину. Из adb на новых Android громкость молча
     * не меняется, поэтому это делает само приложение.
     */
    private fun volume(context: Context, low: Boolean) {
        val audio = context.getSystemService(AudioManager::class.java)
        val streams = listOf(
            AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_MUSIC, AudioManager.STREAM_ALARM,
        )
        for (stream in streams) {
            val lowest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) audio.getStreamMinVolume(stream) else 0
            val level = if (low) lowest else (audio.getStreamMaxVolume(stream) + 1) / 2
            runCatching { audio.setStreamVolume(stream, level, 0) }
                .onFailure { Log.w(TAG, "cannot set stream $stream", it) }
        }
    }

    private fun stop(context: Context) {
        if (RingService.ringing.value != null) {
            context.startService(RingService.actionIntent(context, RingService.ACTION_DISMISS))
        }
    }
}
