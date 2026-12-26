package io.github.emptinessok.smena.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonTest {
    @Test fun `время года меняется в первый день декабря, марта, июня и сентября`() {
        val year = (1..12).map { Season.of(date("2027-01-01").withMonth(it)) }
        val expected = with(Season) { listOf(Season.WINTER, Season.SPRING, Season.SUMMER, Season.AUTUMN) }
            .flatMap { season -> List(3) { season } }
        // Год начинается с середины зимы: декабрь переставляем в начало.
        assertEquals(expected, listOf(year.last()) + year.dropLast(1))
        assertEquals(Season.WINTER, Season.of(date("2027-02-28")))
        assertEquals(Season.AUTUMN, Season.of(date("2026-11-30")))
    }
}
