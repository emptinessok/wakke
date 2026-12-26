package io.github.emptinessok.smena.core

import java.time.LocalDate

/** Время года по календарю: зима с декабря по февраль, весна с марта по май и так далее. */
enum class Season {
    WINTER, SPRING, SUMMER, AUTUMN;

    companion object {
        fun of(date: LocalDate): Season = entries[date.monthValue % 12 / 3]
    }
}
