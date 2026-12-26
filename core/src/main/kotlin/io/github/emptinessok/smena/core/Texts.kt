package io.github.emptinessok.smena.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Неразрывный пробел: «9 ч 20 мин» не должно рваться на две строки. */
private const val NB = "\u00A0"

private val MONTHS = listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
)
private val MONTHS_OF = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)
val WEEKDAYS_SHORT = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
val WEEKDAYS = listOf("Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье")
private val ON_WEEKDAY = listOf(
    "в${NB}понедельник", "во${NB}вторник", "в${NB}среду", "в${NB}четверг",
    "в${NB}пятницу", "в${NB}субботу", "в${NB}воскресенье",
)

fun plural(n: Long, one: String, few: String, many: String): String {
    val lastTwo = n % 100
    if (lastTwo in 11..14) return many
    return when (n % 10) {
        1L -> one
        2L, 3L, 4L -> few
        else -> many
    }
}

fun monthTitle(month: YearMonth): String = "${MONTHS[month.monthValue - 1]} ${month.year}"

/** «4 января». */
fun dayMonth(date: LocalDate): String = "${date.dayOfMonth}$NB${MONTHS_OF[date.monthValue - 1]}"

/** «Среда, 23 декабря». */
fun fullDay(date: LocalDate): String = "${WEEKDAYS[date.dayOfWeek.value - 1]}, ${dayMonth(date)}"

fun hhmm(time: LocalTime): String = "%02d:%02d".format(time.hour, time.minute)

/** Который час будет на часах телефона в этот миг. */
fun hhmm(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String = hhmm(at.atZone(zone).toLocalTime())

fun shiftName(shift: Shift): String = when (shift) {
    Shift.DAY -> "Дневная смена"
    Shift.NIGHT -> "Ночная смена"
    Shift.OFF -> "Выходной"
}

/** «Среда, 23 декабря, дневная смена». */
fun dayText(info: DayInfo): String =
    "${fullDay(info.date)}, ${if (info.sleepOff) "отсыпной" else shiftName(info.shift).lowercase()}"

/** Как звонок называется на экране сигнала и в уведомлениях. */
fun label(firing: Firing): String = when (firing.kind) {
    FiringKind.SHIFT -> shiftName(firing.shift ?: Shift.DAY)
    FiringKind.ALARM, FiringKind.SNOOZE -> firing.name.orEmpty().ifBlank { "Будильник" }
}

/** За сколько до звонка начнётся музыка: «за 5 минут». */
fun gentleText(minutes: Int): String =
    if (minutes == 0) "Нет" else "за$NB$minutes$NB${plural(minutes.toLong(), "минуту", "минуты", "минут")}"

/** «Работа, сегодня в 07:00»: строка о звонке, который не прозвенел. */
fun missedText(firing: Firing, today: LocalDate): String =
    "${label(firing)}, ${whenText(firing.date, today)} в$NB${hhmm(firing.time)}"

/** «27 из 28»: сколько звонков прозвенело, см. History.kt. */
fun rungText(history: Set<String>): String = "${history.count { ' ' !in it }} из ${history.size}"

/** Строка под этим счётом: «Ни один звонок не пропал» или «3 декабря в 07:00 телефон был выключен». */
fun lossText(history: Set<String>): String {
    val (mark, loss) = history.filter { ' ' in it }.maxOrNull()?.split(' ') ?: return "Ни один звонок не пропал"
    val at = LocalDateTime.parse(mark)
    return "${dayMonth(at.toLocalDate())} в$NB${hhmm(at.toLocalTime())} ${Loss.valueOf(loss).text}"
}

/** «сегодня», «в среду» или «4 января»: когда наступит [date], если смотреть из [today]. */
fun whenText(date: LocalDate, today: LocalDate): String {
    val days = ChronoUnit.DAYS.between(today, date)
    return when {
        days == 0L -> "сегодня"
        days in 1..6 -> ON_WEEKDAY[date.dayOfWeek.value - 1]
        else -> dayMonth(date)
    }
}

private fun whenHeadline(date: LocalDate, today: LocalDate): String =
    when (ChronoUnit.DAYS.between(today, date)) {
        0L -> "Сегодня"
        1L -> "Завтра"
        else -> whenText(date, today).replaceFirstChar { it.uppercase() }
    }

/** Сколько ждать: «9 ч 20 мин», «2 дня 5 ч». Неполная минута считается целой. */
fun waitText(now: Instant, at: Instant): String {
    val millis = at.toEpochMilli() - now.toEpochMilli()
    val minutes = maxOf(1L, (millis + 59_999) / 60_000)
    val days = minutes / 1440
    val hours = minutes % 1440 / 60
    val rest = minutes % 60
    val parts = ArrayList<String>()
    if (days > 0) {
        parts += "$days$NB${plural(days, "день", "дня", "дней")}"
        if (hours > 0) parts += "$hours${NB}ч"
    } else {
        if (hours > 0) parts += "$hours${NB}ч"
        if (rest > 0) parts += "$rest${NB}мин"
    }
    return parts.joinToString(NB)
}

/** «Зазвонит через 9 ч 20 мин, в среду». */
fun countdownText(now: Instant, at: Instant, zone: ZoneId): String {
    val date = at.atZone(zone).toLocalDate()
    val today = now.atZone(zone).toLocalDate()
    return "Зазвонит через ${waitText(now, at)}, ${whenText(date, today)}"
}

/** Строка о ближайшей смене: «Завтра в день», «Сегодня в ночь, подмена». */
fun headline(firing: Firing, today: LocalDate): String {
    val what = if (firing.shift == Shift.NIGHT) "в ночь" else "в день"
    return "${whenHeadline(firing.date, today)} $what" + if (firing.changed) ", подмена" else ""
}

/** Строка над крупным временем на главном экране: «Работа», «Смена: завтра в день», «Отложен: Работа». */
fun mainHeadline(firing: Firing, today: LocalDate): String = when (firing.kind) {
    FiringKind.SHIFT -> "Смена: " + headline(firing, today).replaceFirstChar { it.lowercase() }
    FiringKind.ALARM -> firing.name.orEmpty().ifBlank { "Будильник" }
    FiringKind.SNOOZE -> firing.name.orEmpty().let { if (it.isBlank() || it == "Будильник") "Отложен" else "Отложен: $it" }
}

/** «каждый день», «по будням», «по выходным», «пн, ср, пт». */
fun weekdaysText(days: Set<DayOfWeek>): String {
    val numbers = days.map { it.value }.sorted()
    return when (numbers) {
        (1..7).toList() -> "каждый день"
        (1..5).toList() -> "по будням"
        listOf(6, 7) -> "по выходным"
        else -> numbers.joinToString(", ") { WEEKDAYS_SHORT[it - 1] }
    }
}

/** Когда звонит будильник, строкой для списка: «по будням», «Один раз, завтра», «По датам: 5 января». */
fun describeRepeat(alarm: Alarm, now: Instant, zone: ZoneId): String {
    if (alarm.repeat == Repeat.WEEKLY) return weekdaysText(alarm.days).replaceFirstChar { it.uppercase() }
    // Выключенный разовый при включении встанет заново, поэтому старый день не называем.
    if (alarm.repeat == Repeat.ONCE && !alarm.enabled) return "Один раз"
    val today = now.atZone(zone).toLocalDate()
    val next = alarm.copy(enabled = true).nextFiring(now, zone)?.date
    val day = next?.let { whenHeadline(it, today).replaceFirstChar { first -> first.lowercase() } }
    return when {
        alarm.repeat == Repeat.ONCE -> if (day == null) "Один раз" else "Один раз, $day"
        day == null -> "По датам: все дни прошли"
        else -> "По датам: $day"
    }
}

/** Как называется график: «График 2/2» или «2 дня, 2 ночи, 4 дома». */
fun describeCycle(days: List<Shift>): String {
    val runs = ArrayList<Pair<Shift, Int>>()
    for (shift in days) {
        val last = runs.lastOrNull()
        if (last != null && last.first == shift) runs[runs.lastIndex] = shift to last.second + 1
        else runs += shift to 1
    }
    if (runs.size == 2 && runs[0].first == Shift.DAY && runs[1].first == Shift.OFF) {
        return "График ${runs[0].second}/${runs[1].second}"
    }
    if (runs.size > 4) return "График на$NB${days.size}$NB${plural(days.size.toLong(), "день", "дня", "дней")}"
    return runs.joinToString(", ") { (shift, count) ->
        val n = count.toLong()
        when (shift) {
            Shift.DAY -> "$count$NB${plural(n, "день", "дня", "дней")}"
            Shift.NIGHT -> "$count$NB${plural(n, "ночь", "ночи", "ночей")}"
            Shift.OFF -> "$count${NB}дома"
        }
    }
}

/** Клетки месяца, неделя начинается с понедельника; null это пустая клетка. */
fun monthGrid(month: YearMonth): List<LocalDate?> {
    val lead = month.atDay(1).dayOfWeek.value - 1
    val cells = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    return cells + List<LocalDate?>((7 - cells.size % 7) % 7) { null }
}
