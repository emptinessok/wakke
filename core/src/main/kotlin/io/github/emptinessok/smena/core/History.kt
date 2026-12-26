package io.github.emptinessok.smena.core

import java.time.LocalDate

/** Почему звонка не было. */
enum class Loss(val text: String) {
    OFF("телефон был выключен"),
    STOPPED("приложение было остановлено"),
    ZONE("сменился часовой пояс"),
    REFUSED("Android не дал включить сигнал"),
}

/*
 * Чем кончились звонки, по строке на каждый: «2026-12-03T07:00», а у пропавшего ещё и почему: «2026-12-03T07:00 OFF».
 * Начинается строка с mark звонка (см. NextAlarm.kt), поэтому дважды один и тот же не считается.
 */

/** Дописывает, чем кончились звонки; null: прозвенел. Прежняя запись о том же звонке уходит. */
fun Set<String>.recorded(ends: Map<String, Loss?>): Set<String> =
    filter { it.substringBefore(' ') !in ends }.toSet() +
        ends.map { (mark, loss) -> if (loss == null) mark else "$mark ${loss.name}" }

/** Записи за 30 дней вместе с сегодняшним. Если часы уводили далеко вперёд, то, что было там, не в счёт. */
fun Set<String>.lastMonth(today: LocalDate): Set<String> =
    filter { it > "${today.minusDays(29)}" && it < "${today.plusDays(2)}" }.toSet()
