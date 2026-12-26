package io.github.emptinessok.smena.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CycleTest {
    private fun codes(plan: ShiftPlan, from: String, count: Int) =
        List(count) { plan.day(date(from).plusDays(it.toLong())) }.joinToString("") { it.shift.code.toString() }

    @Test fun `два через два идёт через конец месяца`() {
        val plan = twoTwo("2026-11-28")
        // 28, 29 ноября работа; 30 ноября и 1 декабря дом; 2 и 3 декабря работа
        assertEquals("DDOODDOO", codes(plan, "2026-11-28", 8))
    }

    @Test fun `цикл не сбивается на переходе через год`() {
        val plan = twoTwo("2026-12-30")
        assertEquals("DDOODD", codes(plan, "2026-12-30", 6))
        assertEquals(Shift.OFF, plan.day(date("2027-01-01")).shift)
        assertEquals(Shift.DAY, plan.day(date("2027-01-03")).shift)
    }

    @Test fun `високосный февраль считается как обычные дни`() {
        val plan = twoTwo("2028-02-27")
        // 27, 28 работа; 29 февраля и 1 марта дом
        assertEquals("DDOODD", codes(plan, "2028-02-27", 6))
        assertEquals(Shift.OFF, plan.day(date("2028-02-29")).shift)
    }

    @Test fun `даты раньше начала цикла тоже считаются`() {
        val plan = twoTwo("2027-01-01")
        assertEquals("OODDOODD", codes(plan, "2026-12-30", 8).let { it })
    }

    @Test fun `пользователь называет день цикла, а не дату начала`() {
        val today = date("2026-12-22")
        for (position in Patterns.DAY_NIGHT.indices) {
            val cycle = Cycle.withTodayAt(Patterns.DAY_NIGHT, today, position)
            assertEquals(position, cycle.indexOn(today))
            assertEquals((position + 1) % 8, cycle.indexOn(today.plusDays(1)))
        }
    }

    @Test fun `пятидневка совпадает с днями недели`() {
        val today = date("2026-12-23") // среда
        val cycle = Cycle.withTodayAt(Patterns.FIVE_TWO, today, today.dayOfWeek.value - 1)
        assertEquals(Shift.DAY, cycle.shiftOn(date("2026-12-25"))) // пятница
        assertEquals(Shift.OFF, cycle.shiftOn(date("2026-12-26"))) // суббота
        assertEquals(Shift.OFF, cycle.shiftOn(date("2026-12-27")))
        assertEquals(Shift.DAY, cycle.shiftOn(date("2026-12-28")))
    }

    @Test fun `подписи дней цикла с ночными`() {
        val labels = Patterns.DAY_NIGHT.indices.map { positionLabel(Patterns.DAY_NIGHT, it) }
        assertEquals(
            listOf("1-й день", "2-й день", "1-я ночь", "2-я ночь", "отсыпной", "1-й выходной", "2-й выходной", "3-й выходной"),
            labels,
        )
    }

    @Test fun `подписи, когда цикл начат с середины блока`() {
        val days = listOf(Shift.OFF, Shift.DAY, Shift.DAY, Shift.OFF)
        assertEquals("2-й выходной", positionLabel(days, 0))
        assertEquals("1-й выходной", positionLabel(days, 3))
        assertEquals("2-й день", positionLabel(days, 2))
    }

    @Test fun `ручное изменение не сдвигает цикл`() {
        val plan = twoTwo("2026-12-22")
        val before = codes(plan, "2026-12-22", 12)
        val changed = plan.withChange(date("2026-12-24"), DayChange(Shift.DAY)) // подмена в выходной
        val after = codes(changed, "2026-12-22", 12)
        assertEquals("DDDODDOODDOO", after)
        assertEquals(before.substring(3), after.substring(3))
        assertTrue(changed.day(date("2026-12-24")).changed)
        assertFalse(changed.day(date("2026-12-28")).changed)
    }

    @Test fun `отпуск делает дни выходными, отмена возвращает график`() {
        var plan = twoTwo("2026-12-22")
        val vacation = (0L until 14).map { date("2026-12-22").plusDays(it) }
        vacation.forEach { plan = plan.withChange(it, DayChange(Shift.OFF)) }
        assertEquals("O".repeat(14), codes(plan, "2026-12-22", 14))
        // дни, которые и так были выходными, в памяти не лежат
        assertEquals(8, plan.changes.size)
        vacation.forEach { plan = plan.withChange(it, null) }
        assertTrue(plan.changes.isEmpty())
        assertEquals("DDOODDOODDOODD", codes(plan, "2026-12-22", 14))
    }

    @Test fun `своё время на один день`() {
        val plan = twoTwo("2026-12-22").withChange(date("2026-12-23"), DayChange(Shift.DAY, time("05:15")))
        assertEquals(time("05:15"), plan.day(date("2026-12-23")).time)
        assertEquals(time("06:00"), plan.day(date("2026-12-22")).time)
        assertTrue(plan.day(date("2026-12-23")).changed)
    }

    @Test fun `в выходной нет времени подъёма`() {
        assertNull(twoTwo("2026-12-22").day(date("2026-12-24")).time)
    }

    @Test fun `отсыпной бывает только после ночной`() {
        val plan = dayNightPlan()
        assertTrue(plan.day(date("2026-12-26")).sleepOff)
        assertFalse(plan.day(date("2026-12-27")).sleepOff)
        assertFalse(twoTwo("2026-12-22").day(date("2026-12-24")).sleepOff)
    }

    @Test fun `новый график сохраняет отпуск и чистит лишнее`() {
        val plan = twoTwo("2026-12-22")
            .withChange(date("2026-12-22"), DayChange(Shift.OFF))
            .withChange(date("2026-12-24"), DayChange(Shift.DAY))
        val next = plan.withCycle(Cycle(Patterns.THREE_THREE, date("2026-12-22")))
        assertEquals(Shift.OFF, next.shiftOn(date("2026-12-22")))
        // 24 декабря по новому графику и так рабочий день
        assertEquals(setOf(date("2026-12-22")), next.changes.keys)
    }
}
