package io.github.emptinessok.smena.core

import java.io.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Ручное изменение одного дня (подмена, отпуск). Цикл от этого не сдвигается.
 * [time] задаёт своё время подъёма именно для этого дня.
 */
data class DayChange(val shift: Shift, val time: LocalTime? = null)

/** Что происходит в конкретный день с учётом ручных изменений. */
data class DayInfo(
    val date: LocalDate,
    val shift: Shift,
    /** Время подъёма; null в выходной. */
    val time: LocalTime?,
    /** День изменён вручную. */
    val changed: Boolean,
    /** Выходной сразу после ночной смены. */
    val sleepOff: Boolean,
)

/** Будильник по графику смен. */
data class ShiftPlan(
    val cycle: Cycle,
    val dayTime: LocalTime = LocalTime.of(6, 0),
    val nightTime: LocalTime = LocalTime.of(17, 30),
    val changes: Map<LocalDate, DayChange> = emptyMap(),
    val enabled: Boolean = true,
    /** Этот звонок отменили заранее, см. [cancelled]. */
    val skipped: LocalDateTime? = null,
) {
    fun shiftOn(date: LocalDate): Shift = changes[date]?.shift ?: cycle.shiftOn(date)

    fun usualTime(shift: Shift): LocalTime? = when (shift) {
        Shift.DAY -> dayTime
        Shift.NIGHT -> nightTime
        Shift.OFF -> null
    }

    fun day(date: LocalDate): DayInfo {
        val change = changes[date]
        val shift = change?.shift ?: cycle.shiftOn(date)
        val time = if (shift.isWork) change?.time ?: usualTime(shift) else null
        val sleepOff = shift == Shift.OFF && shiftOn(date.minusDays(1)) == Shift.NIGHT
        return DayInfo(date, shift, time, changed = change != null, sleepOff = sleepOff)
    }

    /** Ставит или снимает ручное изменение. Изменение, совпадающее с графиком, не хранится. */
    fun withChange(date: LocalDate, change: DayChange?): ShiftPlan {
        val keep = change
            ?.let { if (it.shift.isWork) it else DayChange(Shift.OFF) }
            ?.takeUnless { it.time == null && it.shift == cycle.shiftOn(date) }
        return copy(changes = if (keep == null) changes - date else changes + (date to keep))
    }

    /** Новый цикл: отпуска и подмены остаются на своих датах, лишние записи отбрасываются. */
    fun withCycle(newCycle: Cycle): ShiftPlan = copy(
        cycle = newCycle,
        changes = changes.filterNot { (date, change) -> change.time == null && change.shift == newCycle.shiftOn(date) },
    )
}

/** Тихая музыка перед звонком: за сколько минут до него начать (0: не нужна) и что играть. */
data class Gentle(val minutes: Int = 0, val sound: String = Sounds.QUIET) : Serializable

/** Так заводятся новые будильники и новый график. */
val NEW_GENTLE = Gentle(minutes = 5)

/** Как повторяется обычный будильник. */
enum class Repeat { ONCE, WEEKLY, DATES }

/** Обычный будильник, не связанный с графиком смен. */
data class Alarm(
    val id: Int,
    val name: String,
    val time: LocalTime,
    val repeat: Repeat,
    /** Дни недели для [Repeat.WEEKLY]. */
    val days: Set<DayOfWeek> = emptySet(),
    /** Отмеченные дни для [Repeat.DATES]; для [Repeat.ONCE] единственный день звонка. */
    val dates: Set<LocalDate> = emptySet(),
    val enabled: Boolean = true,
    /** Мелодия, см. [Sounds]. */
    val sound: String = Sounds.DEFAULT,
    /** Громкость, см. [VOLUMES]. */
    val volume: Int = DEFAULT_VOLUME,
    /** Проверочный сигнал: после звонка удаляется, а не остаётся в списке выключенным. */
    val temporary: Boolean = false,
    /** Мягкий подъём; null: будильник завели до 1.5 и ещё не выбирали, музыки нет. */
    val gentle: Gentle? = null,
    /** Этот звонок отменили заранее, см. [cancelled]. */
    val skipped: LocalDateTime? = null,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val snoozeMinutes: Int = 10,
    /** За сколько секунд сигнал набирает свою громкость; 0: звонит на ней сразу. */
    val rampSeconds: Int = 30,
    val vibrate: Boolean = true,
    /** Мелодия и громкость будильника по сменам. */
    val shiftSound: String = Sounds.DEFAULT,
    val shiftVolume: Int = DEFAULT_VOLUME,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val shiftGentle: Gentle = NEW_GENTLE,
    /** Сколько минут звонить, если никто не отзывается. */
    val ringMinutes: Int = 10,
)

/** Отложенный сигнал. [count] показывает, сколько раз его уже откладывали. */
data class Snooze(
    val at: Instant,
    val label: String,
    val count: Int,
    val sound: String = Sounds.DEFAULT,
    val volume: Int = DEFAULT_VOLUME,
    /** Какой будильник отложили; null: звонил график смен. */
    val alarmId: Int? = null,
    /** Никто не отозвался, и он отложился сам, замолчав в этот миг; null: отложил человек или это запасной. */
    val unanswered: Instant? = null,
)

private val WORKDAYS = DayOfWeek.entries.take(5).toSet()

/** Всё, что приложение хранит на устройстве. */
data class AlarmState(
    val plan: ShiftPlan? = null,
    val alarms: List<Alarm> = emptyList(),
    val settings: Settings = Settings(),
    /** Отложенные сигналы: у каждого будильника свой, последний отложенный в конце. */
    val snoozes: List<Snooze> = emptyList(),
) {
    /** Номер отложенного сигнала тоже занят, даже если сам будильник уже удалён. */
    fun nextAlarmId(): Int = ((alarms.map { it.id } + snoozes.mapNotNull { it.alarmId }).maxOrNull() ?: 0) + 1

    /**
     * Заготовка нового будильника: по будням в [time]. Мелодия, громкость и мягкий подъём как у последнего заведённого,
     * чтобы не выбирать их каждый раз заново, а у самого первого мелодия и громкость как у смен.
     */
    fun newAlarm(time: LocalTime): Alarm {
        val last = alarms.filterNot { it.temporary }.maxByOrNull { it.id }
        return Alarm(
            id = nextAlarmId(),
            name = "",
            time = time,
            repeat = Repeat.WEEKLY,
            days = WORKDAYS,
            sound = last?.sound ?: settings.shiftSound,
            volume = last?.volume ?: settings.shiftVolume,
            gentle = last?.gentle ?: NEW_GENTLE,
        )
    }

    /** Добавляет будильник или заменяет будильник с тем же номером. */
    fun withAlarm(alarm: Alarm): AlarmState =
        if (alarms.any { it.id == alarm.id }) copy(alarms = alarms.map { if (it.id == alarm.id) alarm else it })
        else copy(alarms = alarms + alarm)

    /** Удаляет будильник, а с ним и его отложенный сигнал. */
    fun withoutAlarm(id: Int): AlarmState = copy(alarms = alarms.filterNot { it.id == id }).withoutSnooze(id)

    /** Выключает будильник вместе с его отложенным сигналом. Проверочный незачем хранить выключенным. */
    fun withAlarmOff(id: Int): AlarmState = copy(
        alarms = alarms.mapNotNull { if (it.id != id) it else if (it.temporary) null else it.copy(enabled = false) },
    ).withoutSnooze(id)

    /** Включает или выключает звонки по сменам. Выключили: отложенный сигнал смены тоже не нужен. */
    fun withPlanEnabled(on: Boolean): AlarmState =
        copy(plan = plan?.copy(enabled = on, skipped = null)).let { if (on) it else it.withoutSnooze(null) }

    /** Снимает отложенный сигнал одного будильника; null: сигнал графика смен. Чужие остаются. */
    fun withoutSnooze(alarmId: Int?): AlarmState = copy(snoozes = snoozes.filterNot { it.alarmId == alarmId })

    /** Человек отозвался на звонок, значит проснулся: кто отложился сам, больше не нужен. Отложенные им остаются. */
    fun answered(): AlarmState = copy(snoozes = snoozes.filter { it.unanswered == null })

    /** Все мелодии, которые ещё могут зазвучать. */
    fun usedSounds(): Set<String> =
        (alarms.flatMap { listOfNotNull(it.sound, it.gentle?.sound) } + settings.shiftSound + settings.shiftGentle.sound +
            snoozes.map { it.sound }).toSet()

    /** Мелодию удалили: всё, что на ней звонило, переходит на встроенную по умолчанию. */
    fun withoutSound(sound: String): AlarmState {
        fun keep(other: String) = if (other == sound) Sounds.DEFAULT else other
        fun keep(gentle: Gentle) = gentle.copy(sound = keep(gentle.sound))
        return copy(
            alarms = alarms.map { alarm -> alarm.copy(sound = keep(alarm.sound), gentle = alarm.gentle?.let { keep(it) }) },
            settings = settings.copy(shiftSound = keep(settings.shiftSound), shiftGentle = keep(settings.shiftGentle)),
            snoozes = snoozes.map { it.copy(sound = keep(it.sound)) },
        )
    }
}
