package io.github.emptinessok.smena.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextsTest {
    @Test fun `русские окончания`() {
        val forms = listOf(1L, 2L, 5L, 11L, 14L, 21L, 22L, 25L, 101L, 111L)
            .map { plural(it, "день", "дня", "дней") }
        assertEquals(listOf("день", "дня", "дней", "дней", "дней", "день", "дня", "дней", "день", "дней"), forms)
    }

    private val now = at("2026-12-22T20:40")
    private fun wait(minutes: Long, seconds: Long = 0) =
        waitText(now, now.plus(Duration.ofMinutes(minutes).plusSeconds(seconds))).plain()

    @Test fun `сколько ждать`() {
        assertEquals("1 мин", wait(0, 5))
        assertEquals("1 мин", wait(1))
        assertEquals("2 мин", wait(1, 1))
        assertEquals("1 ч", wait(60))
        assertEquals("9 ч 20 мин", wait(560))
        assertEquals("1 день", wait(1440))
        assertEquals("2 дня 5 ч", wait(2 * 1440 + 5 * 60 + 59))
        assertEquals("12 дней", wait(12 * 1440))
    }

    @Test fun `часы и минуты не разрываются на две строки`() {
        assertEquals("9\u00A0ч\u00A020\u00A0мин", waitText(now, now.plus(Duration.ofMinutes(560))))
    }

    @Test fun `когда это будет`() {
        val today = date("2026-12-22")
        assertEquals("сегодня", whenText(today, today))
        assertEquals("во вторник", whenText(date("2026-12-28").plusDays(1), date("2026-12-23")).plain())
        assertEquals("в понедельник", whenText(date("2026-12-28"), today).plain())
        assertEquals("29 декабря", whenText(date("2026-12-29"), today).plain())
        assertEquals("Среда, 23 декабря", fullDay(date("2026-12-23")).plain())
    }

    @Test fun `день и смена вслух`() {
        val days = listOf("2026-12-23", "2026-12-25", "2026-12-26", "2026-12-27").map { dayText(dayNightPlan().day(date(it))).plain() }
        assertEquals(
            listOf("Среда, 23 декабря, дневная смена", "Пятница, 25 декабря, ночная смена", "Суббота, 26 декабря, отсыпной", "Воскресенье, 27 декабря, выходной"),
            days,
        )
    }

    @Test fun `за сколько до звонка начнётся музыка`() {
        assertEquals(listOf("Нет", "за 1 минуту", "за 5 минут", "за 10 минут"), listOf(0, 1, 5, 10).map { gentleText(it).plain() })
    }

    @Test fun `сколько прозвенело за месяц и что пропало последним`() {
        val rang = (1..28).map { date("2026-11-25").plusDays(it.toLong()).atTime(7, 0).toString() }.toSet()
        assertEquals("28 из 28" to "Ни один звонок не пропал", rungText(rang) to lossText(rang))
        val lost = rang.recorded(mapOf("2026-11-30T07:00" to Loss.STOPPED, "2026-12-03T07:00" to Loss.OFF))
        assertEquals("26 из 28" to "3 декабря в 07:00 телефон был выключен", rungText(lost) to lossText(lost).plain())
    }

    @Test fun `строка о звонке, который не прозвенел`() {
        val state = AlarmState(
            plan = dayNightPlan(),
            alarms = listOf(Alarm(1, "", time("07:00"), Repeat.WEEKLY, days = DayOfWeek.entries.toSet())),
        )
        val lines = state.missed(at("2026-12-21T07:00"), null, at("2026-12-22T06:00"), KYIV)
            .map { missedText(it, date("2026-12-22")).plain() }
        assertEquals(listOf("Будильник, 21 декабря в 07:00", "Дневная смена, сегодня в 06:00"), lines)
    }

    @Test fun `как называется график`() {
        assertEquals("График 2/2", describeCycle(Patterns.TWO_TWO))
        assertEquals("График 5/2", describeCycle(Patterns.FIVE_TWO))
        assertEquals("2 дня, 2 ночи, 4 дома", describeCycle(Patterns.DAY_NIGHT).plain())
        assertEquals("График 4/3", describeCycle(Patterns.workOff(4, 3)))
        val long = listOf(Shift.DAY, Shift.OFF, Shift.NIGHT, Shift.OFF, Shift.DAY, Shift.OFF)
        assertEquals("График на 6 дней", describeCycle(long).plain())
    }

    @Test fun `клетки месяца начинаются с понедельника`() {
        val january = monthGrid(YearMonth.of(2027, 1)) // 1 января пятница
        assertEquals(35, january.size)
        assertNull(january[3])
        assertEquals(date("2027-01-01"), january[4])
        assertEquals(date("2027-01-31"), january[34])

        val february = monthGrid(YearMonth.of(2027, 2)) // 1 февраля понедельник
        assertEquals(28, february.size)
        assertEquals(date("2027-02-01"), february[0])

        assertEquals("Январь 2027", monthTitle(YearMonth.of(2027, 1)))
    }

    @Test fun `дни недели словами`() {
        assertEquals("каждый день", weekdaysText(DayOfWeek.values().toSet()))
        assertEquals("по будням", weekdaysText((1..5).map { DayOfWeek.of(it) }.toSet()))
        assertEquals("по выходным", weekdaysText(setOf(DayOfWeek.SUNDAY, DayOfWeek.SATURDAY)))
        assertEquals("пн, ср, вс", weekdaysText(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)))
    }

    @Test fun `подпись будильника в списке`() {
        // 22 декабря 2026, вторник, 20:40
        fun line(alarm: Alarm) = describeRepeat(alarm, now, KYIV).plain()
        val once = Alarm(1, "", time("07:00"), Repeat.ONCE, dates = setOf(date("2026-12-23")))
        assertEquals("Один раз, завтра", line(once))
        assertEquals("Один раз", line(once.copy(enabled = false)))
        assertEquals("Один раз, сегодня", line(once.copy(time = time("23:00"), dates = setOf(date("2026-12-22")))))
        assertEquals("По будням", line(Alarm(2, "", time("07:00"), Repeat.WEEKLY, days = (1..5).map { DayOfWeek.of(it) }.toSet())))
        val dates = Alarm(3, "", time("07:00"), Repeat.DATES, dates = setOf(date("2027-01-05")))
        assertEquals("По датам: 5 января", line(dates))
        assertEquals("По датам: 5 января", line(dates.copy(enabled = false)))
        assertEquals("По датам: все дни прошли", line(dates.copy(dates = setOf(date("2026-12-01")))))
    }

    @Test fun `заголовок главного экрана`() {
        val today = date("2026-12-22")
        val shift = dayNightPlan().nextFiring(now, KYIV)!!
        assertEquals("Смена: завтра в день", mainHeadline(shift, today))
        val alarm = Alarm(1, "Работа", time("07:00"), Repeat.ONCE, dates = setOf(date("2026-12-23")))
        assertEquals("Работа", mainHeadline(alarm.nextFiring(now, KYIV)!!, today))
        assertEquals("Будильник", mainHeadline(alarm.copy(name = "").nextFiring(now, KYIV)!!, today))
        fun snoozed(label: String) = mainHeadline(AlarmState().snoozed(now, label, 0).nextFiring(now, KYIV)!!, today)
        assertEquals("Отложен: Работа", snoozed("Работа"))
        assertEquals("Отложен", snoozed("Будильник"))
    }
}
