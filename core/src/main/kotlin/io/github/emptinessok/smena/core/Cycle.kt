package io.github.emptinessok.smena.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Что за день: дневная смена, ночная смена или выходной. */
enum class Shift(val code: Char) {
    DAY('D'),
    NIGHT('N'),
    OFF('O');

    val isWork: Boolean get() = this != OFF

    companion object {
        fun fromCode(code: Char): Shift? = entries.firstOrNull { it.code == code }
    }
}

/**
 * Повторяющийся цикл смен. [anchor] это дата, на которую приходится первый день цикла.
 * Пользователь дату начала не вводит: он говорит, какой день цикла сегодня (см. [withTodayAt]).
 */
data class Cycle(val days: List<Shift>, val anchor: LocalDate) {
    init {
        require(days.isNotEmpty()) { "Пустой цикл" }
        require(days.size <= MAX_LENGTH) { "Слишком длинный цикл" }
    }

    val length: Int get() = days.size

    fun indexOn(date: LocalDate): Int =
        Math.floorMod(ChronoUnit.DAYS.between(anchor, date), length.toLong()).toInt()

    fun shiftOn(date: LocalDate): Shift = days[indexOn(date)]

    companion object {
        const val MAX_LENGTH = 62

        /** Цикл, в котором [today] это день номер [position] (считая с нуля). */
        fun withTodayAt(days: List<Shift>, today: LocalDate, position: Int): Cycle {
            require(position in days.indices) { "Нет такого дня в цикле: $position" }
            return Cycle(days, today.minusDays(position.toLong()))
        }
    }
}

/** Готовые графики. */
object Patterns {
    fun workOff(work: Int, off: Int): List<Shift> = List(work) { Shift.DAY } + List(off) { Shift.OFF }

    val TWO_TWO = workOff(2, 2)
    val THREE_THREE = workOff(3, 3)
    val FIVE_TWO = workOff(5, 2)

    /** День, день, ночь, ночь, четыре выходных. */
    val DAY_NIGHT = listOf(
        Shift.DAY, Shift.DAY, Shift.NIGHT, Shift.NIGHT,
        Shift.OFF, Shift.OFF, Shift.OFF, Shift.OFF,
    )
}

/** Подпись дня цикла: «2-й день», «1-я ночь», «отсыпной», «3-й выходной». */
fun positionLabel(days: List<Shift>, index: Int): String {
    val shift = days[index]
    val run = runLength(days, index)
    return when (shift) {
        Shift.DAY -> "$run-й день"
        Shift.NIGHT -> "$run-я ночь"
        Shift.OFF -> {
            val beforeRun = days[Math.floorMod(index - run, days.size)]
            when {
                beforeRun != Shift.NIGHT -> "$run-й выходной"
                run == 1 -> "отсыпной"
                else -> "${run - 1}-й выходной"
            }
        }
    }
}

/** Сколько одинаковых дней подряд заканчивается на [index] (цикл замкнут в кольцо). */
private fun runLength(days: List<Shift>, index: Int): Int {
    if (days.all { it == days[index] }) return index + 1
    var run = 1
    while (days[Math.floorMod(index - run, days.size)] == days[index]) run++
    return run
}
