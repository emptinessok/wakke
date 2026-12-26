package io.github.emptinessok.smena.core

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    @Test fun `один и тот же звонок считается один раз`() {
        val lost = emptySet<String>().recorded(mapOf("2026-12-25T07:00" to Loss.ZONE, "2026-12-25T08:00" to null))
        assertEquals(setOf("2026-12-25T07:00 ZONE", "2026-12-25T08:00"), lost)
        // Записали в пропущенные, а он всё-таки прозвенел.
        assertEquals(setOf("2026-12-25T07:00", "2026-12-25T08:00"), lost.recorded(mapOf("2026-12-25T07:00" to null)))
    }

    @Test fun `помним только последний месяц`() {
        val history = setOf("2026-11-25T23:59", "2026-11-26T00:00 OFF", "2026-12-25T07:00", "2027-12-25T07:00 STOPPED")
        // Последняя запись осталась от часов, которые уводили на год вперёд.
        assertEquals(setOf("2026-11-26T00:00 OFF", "2026-12-25T07:00"), history.lastMonth(date("2026-12-25")))
    }
}
