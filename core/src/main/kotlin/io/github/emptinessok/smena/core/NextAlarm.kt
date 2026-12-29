package io.github.emptinessok.smena.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class FiringKind { SHIFT, ALARM, SNOOZE }

/** Ближайшее срабатывание: когда звонить и что написать на экране. */
data class Firing(
    val at: Instant,
    val kind: FiringKind,
    /** Местная дата срабатывания. */
    val date: LocalDate,
    /** Время, которое показываем крупно. */
    val time: LocalTime,
    val shift: Shift? = null,
    val changed: Boolean = false,
    /** Номер обычного будильника, в том числе отложенного; null: звонит график смен. */
    val alarmId: Int? = null,
    val name: String? = null,
    /** Чем и как громко звонить. */
    val sound: String = Sounds.DEFAULT,
    val volume: Int = DEFAULT_VOLUME,
    /** Сколько раз этот сигнал уже откладывали. */
    val snoozeCount: Int = 0,
    val gentle: Gentle = Gentle(),
) {
    /** Когда начинать тихую музыку; null: её не просили. */
    val musicAt: Instant? get() = if (gentle.minutes > 0) at.minus(Duration.ofMinutes(gentle.minutes.toLong())) else null
}

/** Насколько далеко вперёд ищем: хватает на любой отпуск. */
private const val HORIZON_DAYS = 800

/**
 * Местные дата и время в момент на оси времени.
 * Если такого времени в этот день нет (часы перевели вперёд), звоним в момент перевода.
 * Если оно повторяется дважды (часы перевели назад), звоним только в первый раз.
 */
fun resolve(date: LocalDate, time: LocalTime, zone: ZoneId): Instant {
    val local = LocalDateTime.of(date, time)
    val rules = zone.rules
    val offsets = rules.getValidOffsets(local)
    return if (offsets.isEmpty()) rules.getTransition(local).instant else local.toInstant(offsets[0])
}

/** Первое срабатывание графика строго после [after]. */
fun ShiftPlan.nextFiring(after: Instant, zone: ZoneId): Firing? {
    if (!enabled) return null
    var date = after.atZone(zone).toLocalDate().minusDays(1)
    repeat(HORIZON_DAYS) {
        val info = day(date)
        val time = info.time
        if (time != null && date.atTime(time) != skipped) {
            val at = resolve(date, time, zone)
            if (at.isAfter(after)) {
                return Firing(at, FiringKind.SHIFT, date, time, shift = info.shift, changed = info.changed)
            }
        }
        date = date.plusDays(1)
    }
    return null
}

fun Alarm.nextFiring(after: Instant, zone: ZoneId): Firing? {
    if (!enabled) return null
    // Со вчера: после перевода часов или смены пояса вчерашнее местное время может быть ещё впереди.
    val floor = after.atZone(zone).toLocalDate().minusDays(1)
    val candidates = when (repeat) {
        Repeat.WEEKLY -> generateSequence(floor) { it.plusDays(1) }.take(10).filter { it.dayOfWeek in days }
        Repeat.ONCE, Repeat.DATES -> dates.asSequence().filter { !it.isBefore(floor) }.sorted()
    }
    return candidates
        .filter { it.atTime(time) != skipped }
        .map { date -> date to resolve(date, time, zone) }
        .firstOrNull { (_, at) -> at.isAfter(after) }
        ?.let { (date, at) ->
            Firing(
                at, FiringKind.ALARM, date, time, alarmId = id, name = name,
                sound = sound, volume = volume, gentle = gentle ?: Gentle(),
            )
        }
}

/** Ближайший звонок по графику смен, с мелодией, громкостью и мягким подъёмом для смен. */
fun AlarmState.shiftFiring(after: Instant, zone: ZoneId): Firing? = plan?.nextFiring(after, zone)
    ?.copy(sound = settings.shiftSound, volume = settings.shiftVolume, gentle = settings.shiftGentle)

/** Самое раннее из всего: отложенные сигналы, обычные будильники, график смен. */
fun AlarmState.nextFiring(after: Instant, zone: ZoneId): Firing? {
    val candidates = ArrayList<Firing>()
    snoozes.filter { it.at.isAfter(after) }.forEach {
        val local = it.at.atZone(zone)
        candidates += Firing(
            it.at, FiringKind.SNOOZE, local.toLocalDate(),
            local.toLocalTime().truncatedTo(ChronoUnit.MINUTES), alarmId = it.alarmId, name = it.label,
            sound = it.sound, volume = it.volume, snoozeCount = it.count,
        )
    }
    alarms.forEach { alarm -> alarm.nextFiring(after, zone)?.let { candidates += it } }
    shiftFiring(after, zone)?.let { candidates += it }
    // minByOrNull берёт первый из равных: отложенный, потом обычные, потом смена.
    val first = candidates.minByOrNull { it.at } ?: return null
    // Совпали по минуте: звоним так громко, как просит самый громкий из них, и с музыкой, если её просит хоть один.
    val same = candidates.filter { it.at == first.at }
    return first.copy(volume = same.maxOf { it.volume }, gentle = same.maxBy { it.gentle.minutes }.gentle)
}

/** О звонках, пропущенных давнее этого, уже не сообщаем. */
private val REPORT_WINDOW = Duration.ofDays(30)

/** Больше чем на столько часовые пояса не различаются. */
private val WIDEST_SHIFT = Duration.ofHours(26)

/** Телефон был выключен в минуту звонка и включился не позже этого: звоним сразу. */
val MISSED_WINDOW: Duration = Duration.ofMinutes(15)

/** То же, если часы перескочили через звонок из-за смены пояса. */
private val ZONE_WINDOW = Duration.ofHours(1)

/** Время на часах, на которое пришёлся звонок. Пояс скачет туда и обратно, и одно и то же время бывает дважды. */
val Firing.mark: String get() = date.atTime(time).toString()

/** На это время уже звонили. С отложенным так не бывает: он привязан к моменту, а не к часам. */
fun Firing.heard(rung: Set<String>): Boolean = kind != FiringKind.SNOOZE && mark in rung

/**
 * Звонки, время которых к [now] прошло, а сигнала не было: телефон был выключен, приложение остановили
 * или сменился часовой пояс и часы перескочили через звонок.
 * [armed]: что стояло в системе, [armedZone]: по какому поясу его ставили, [fired]: что прозвенело последним.
 * [armed] и [fired] сравниваем только на равенство: если часы перевели назад, последний звонок оказывается в будущем.
 * [rung]: на какое время уже звонили, см. [mark].
 */
fun AlarmState.missed(
    armed: Instant?,
    fired: Instant?,
    now: Instant,
    zone: ZoneId,
    armedZone: ZoneId = zone,
    rung: Set<String> = emptySet(),
): List<Firing> {
    if (armed == null) return emptyList()
    val since = maxOf(if (armed == fired) armed else armed.minusMillis(1), now.minus(REPORT_WINDOW))
    // Что ещё не звонило, видно по прежнему поясу, а прошло ли его время, по новому. Отложенный от пояса не зависит.
    return generateSequence(nextFiring(since, armedZone)) { nextFiring(it.at, armedZone) }
        .takeWhile { !it.at.isAfter(now.plus(WIDEST_SHIFT)) }
        .map { if (it.kind == FiringKind.SNOOZE) it else it.copy(at = resolve(it.date, it.time, zone)) }
        .filter { !it.at.isAfter(now) && !it.heard(rung) }
        .toList()
}

/** Какой из пропущенных ещё не поздно дать сейчас; null: хватит уведомления. Из нескольких звонит самый громкий. */
fun List<Firing>.catchUp(now: Instant, armedZone: ZoneId): Firing? = filter {
    val planned = resolve(it.date, it.time, armedZone)
    // По прежнему поясу ещё впереди: виновата смена пояса, а не выключенный телефон.
    if (planned.isAfter(now)) Duration.between(it.at, now) <= ZONE_WINDOW
    else Duration.between(maxOf(it.at, planned), now) <= MISSED_WINDOW
}.maxByOrNull { it.volume }

/**
 * Включённый будильник, которому после [moment] ждать больше нечего: проверочный удаляется,
 * остальные выключаются и остаются в списке.
 */
private fun Alarm.retired(moment: Instant, zone: ZoneId): Alarm? = when {
    !enabled || nextFiring(moment, zone) != null -> this
    temporary -> null
    else -> copy(enabled = false)
}

/**
 * Состояние после звонка в [firedAt]: отложенный снят, отработавший будильник выключен.
 * Остальных не трогаем: кто-то из них мог опоздать и как раз сейчас ждёт своей очереди.
 */
fun AlarmState.afterFiring(firedAt: Instant, zone: ZoneId): AlarmState = copy(
    snoozes = snoozes.filter { it.at != firedAt },
    alarms = alarms.mapNotNull {
        if (it.nextFiring(firedAt.minusMillis(1), zone)?.at == firedAt) it.retired(firedAt, zone) else it
    },
)

/**
 * Звонок в [at] отменили заранее, под тихую музыку: разовый выключен, как после звонка, а остальные
 * запоминают, какой раз пропустить. Поставят на это же время новый или включат этот заново: он прозвенит.
 */
fun AlarmState.cancelled(at: Instant, zone: ZoneId): AlarmState {
    fun skip(next: Firing?) = next?.takeIf { it.at == at }?.let { it.date.atTime(it.time) }
    val before = at.minusMillis(1)
    val rest = afterFiring(at, zone)
    return rest.copy(
        plan = rest.plan?.let { it.copy(skipped = skip(it.nextFiring(before, zone)) ?: it.skipped) },
        alarms = rest.alarms.map { it.copy(skipped = skip(it.nextFiring(before, zone)) ?: it.skipped) },
    )
}

/**
 * Состояние без звонков, которые к [now] прошли мимо: иначе будильник числился бы включённым,
 * но не зазвонил бы никогда.
 */
fun AlarmState.withoutPassed(now: Instant, zone: ZoneId): AlarmState = copy(
    snoozes = snoozes.filter { it.at.isAfter(now) },
    alarms = alarms.mapNotNull { it.retired(now, zone) },
)

/**
 * Откладывает сигнал на время из настроек или на [delay], мелодия и громкость остаются те же.
 * [unanswered]: никто не отозвался, и он откладывается сам.
 */
fun AlarmState.snoozed(
    now: Instant,
    label: String,
    previousCount: Int,
    sound: String = Sounds.DEFAULT,
    volume: Int = DEFAULT_VOLUME,
    alarmId: Int? = null,
    delay: Duration = Duration.ofMinutes(settings.snoozeMinutes.toLong()),
    unanswered: Boolean = false,
): AlarmState = copy(
    snoozes = withoutSnooze(alarmId).snoozes + Snooze(
        at = now.truncatedTo(ChronoUnit.SECONDS).plus(delay),
        label = label,
        count = previousCount + 1,
        sound = sound,
        volume = volume,
        alarmId = alarmId,
        unanswered = now.truncatedTo(ChronoUnit.SECONDS).takeIf { unanswered },
    ),
)

/** Столько раз подряд сигнал возвращается сам, если на него никто не отзывается. */
const val MAX_SNOOZES = 3

/** А если он обрывается, то до стольких: здесь виноват телефон, а не тот, кто спит. */
private const val MAX_BACKUPS = 5

/** Через столько вернётся сигнал, который оборвался. Не ровно через две минуты: туда часто приходится следующий будильник. */
private val BACKUP_DELAY = Duration.ofSeconds(110)

/**
 * Пока сигнал звонит, за ним стоит ещё один такой же: служба его отодвигает, а как выключат, снимает.
 * Телефон перезагрузится или приложение упадёт, и он прозвенит сам.
 */
fun AlarmState.backedUp(
    now: Instant,
    label: String,
    previousCount: Int,
    sound: String,
    volume: Int,
    alarmId: Int?,
): AlarmState =
    if (previousCount >= MAX_BACKUPS) this
    else snoozed(now, label, previousCount, sound, volume, alarmId, BACKUP_DELAY)

/** Ближайший день, когда это время ещё впереди: сегодня или завтра. */
fun nextDate(time: LocalTime, now: Instant, zone: ZoneId): LocalDate {
    val today = now.atZone(zone).toLocalDate()
    return if (resolve(today, time, zone).isAfter(now)) today else today.plusDays(1)
}

/** Тот же будильник, включённый заново: разовый встаёт на ближайшее такое время. */
fun Alarm.switchedOn(now: Instant, zone: ZoneId): Alarm =
    copy(enabled = true, skipped = null, dates = if (repeat == Repeat.ONCE) setOf(nextDate(time, now, zone)) else dates)
