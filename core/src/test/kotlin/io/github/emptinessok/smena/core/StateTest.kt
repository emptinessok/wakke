package io.github.emptinessok.smena.core

import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Test

class StateTest {
    private val now = at("2026-12-22T07:00:05")
    private val work = Alarm(4, "Работа", time("07:00"), Repeat.WEEKLY, days = setOf(DayOfWeek.TUESDAY))
    private val other = Alarm(5, "Поезд", time("05:40"), Repeat.ONCE, dates = setOf(date("2026-12-27")))
    private val state = AlarmState(plan = twoTwo("2026-12-22"), alarms = listOf(work, other))

    @Test fun `первый будильник по будням на нынешнее время, с мелодией и громкостью смен`() {
        val empty = AlarmState(settings = Settings(shiftSound = "les", shiftVolume = 3))
        val fresh = empty.newAlarm(time("18:33"))
        assertEquals(1, fresh.id)
        assertEquals(time("18:33"), fresh.time)
        assertEquals("по будням", weekdaysText(fresh.days))
        assertEquals("les" to 3, fresh.sound to fresh.volume)
    }

    @Test fun `следующий будильник берёт мелодию и громкость последнего заведённого`() {
        val chosen = state.withAlarm(other.copy(sound = "own:Моя.mp3", volume = 10))
        val fresh = chosen.newAlarm(time("18:33"))
        assertEquals(6, fresh.id)
        assertEquals("own:Моя.mp3" to 10, fresh.sound to fresh.volume)
        // Проверочный сигнал не в счёт: его завело само приложение.
        val test = Alarm(6, "Проверка", time("10:00"), Repeat.ONCE, sound = "podyom", temporary = true)
        assertEquals("own:Моя.mp3", chosen.withAlarm(test).newAlarm(time("18:33")).sound)
    }

    @Test fun `у нового будильника музыка за пять минут, а потом так, как выбрали в последнем`() {
        assertEquals(NEW_GENTLE, AlarmState().newAlarm(time("18:33")).gentle)
        // Этот завели до 1.5, про музыку ещё не спрашивали.
        assertEquals(NEW_GENTLE, state.newAlarm(time("18:33")).gentle)
        for (chosen in listOf(Gentle(0), Gentle(10, "les"))) {
            assertEquals(chosen, state.withAlarm(other.copy(gentle = chosen)).newAlarm(time("18:33")).gentle)
        }
    }

    @Test fun `выключили или удалили будильник, отложенный сигнал пропадает вместе с ним`() {
        // Отложены оба, а ещё смена: пропадает только свой сигнал, чужие остаются.
        val snoozed = state.snoozed(now, "Работа", 0, alarmId = work.id)
            .snoozed(now, "Поезд", 0, alarmId = other.id)
            .snoozed(now, "Дневная смена", 0)
        assertEquals(work.id, snoozed.nextFiring(now, KYIV)!!.alarmId)
        fun AlarmState.waiting() = snoozes.map { it.alarmId }

        val off = snoozed.withAlarmOff(work.id)
        assertEquals(listOf(other.id, null), off.waiting())
        assertEquals(listOf(false, true), off.alarms.map { it.enabled })
        assertEquals(listOf(other.id, null), snoozed.withoutAlarm(work.id).waiting())
        assertEquals(listOf(work.id, null), snoozed.withoutSnooze(other.id).waiting())
        assertEquals(listOf(work.id, other.id), snoozed.withPlanEnabled(false).waiting())
    }

    @Test fun `выключили звонки по сменам, отложенная смена пропадает`() {
        val snoozed = state.snoozed(now, "Дневная смена", 0)
        assertEquals(emptyList<Snooze>(), snoozed.withPlanEnabled(false).snoozes)
        assertEquals(false, snoozed.withPlanEnabled(false).plan!!.enabled)
        assertEquals(snoozed.snoozes, snoozed.withPlanEnabled(true).snoozes)
        assertEquals(snoozed.snoozes, snoozed.withAlarmOff(work.id).snoozes)
    }

    @Test fun `проверочный сигнал не хранится выключенным`() {
        val test = Alarm(6, "Проверка", time("10:00"), Repeat.ONCE, dates = setOf(date("2026-12-22")), temporary = true)
        assertEquals(state.alarms, state.withAlarm(test).withAlarmOff(test.id).alarms)
    }

    @Test fun `номер отложенного сигнала не достаётся новому будильнику`() {
        val snoozed = AlarmState().snoozed(now, "Проверка", 0, alarmId = 3)
        assertEquals(4, snoozed.nextAlarmId())
    }
}
