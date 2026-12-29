package io.github.emptinessok.smena.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NextAlarmTest {
    @Test fun `пример из задания`() {
        val state = AlarmState(plan = dayNightPlan())
        val now = at("2026-12-22T20:40") // вторник
        val next = state.nextFiring(now, KYIV)!!
        assertEquals(at("2026-12-23T06:00"), next.at)
        assertEquals("Зазвонит через 9 ч 20 мин, в среду", countdownText(now, next.at, KYIV).plain())
        assertEquals("Завтра в день", headline(next, date("2026-12-22")))
    }

    @Test fun `ровно в минуту звонка берётся следующий раз`() {
        val plan = twoTwo("2026-12-22")
        val next = plan.nextFiring(at("2026-12-23T06:00"), KYIV)!!
        assertEquals(at("2026-12-26T06:00"), next.at)
    }

    @Test fun `ночная смена звонит днём`() {
        val next = dayNightPlan().nextFiring(at("2026-12-23T07:00"), KYIV)!!
        assertEquals(at("2026-12-24T17:30"), next.at)
        assertEquals(Shift.NIGHT, next.shift)
    }

    @Test fun `переход через месяц и год`() {
        val plan = twoTwo("2026-12-30")
        val next = plan.nextFiring(at("2026-12-31T07:00"), KYIV)!!
        assertEquals(date("2027-01-03"), next.date)

        val spring = twoTwo("2027-02-27")
        assertEquals(date("2027-03-03"), spring.nextFiring(at("2027-02-28T07:00"), KYIV)!!.date)
    }

    @Test fun `длинный отпуск пропускается целиком`() {
        var plan = twoTwo("2026-12-22")
        for (i in 0L until 60) plan = plan.withChange(date("2026-12-22").plusDays(i), DayChange(Shift.OFF))
        val next = plan.nextFiring(at("2026-12-22T00:00"), KYIV)!!
        assertEquals(date("2027-02-20"), next.date)
    }

    @Test fun `без рабочих дней и выключенный график не звонят`() {
        val allOff = ShiftPlan(Cycle(listOf(Shift.OFF), date("2026-12-22")))
        assertNull(allOff.nextFiring(at("2026-12-22T00:00"), KYIV))
        assertNull(twoTwo("2026-12-22").copy(enabled = false).nextFiring(at("2026-12-22T00:00"), KYIV))
    }

    @Test fun `подмена звонит и помечается`() {
        val plan = twoTwo("2026-12-22").withChange(date("2026-12-24"), DayChange(Shift.DAY))
        val next = plan.nextFiring(at("2026-12-23T07:00"), KYIV)!!
        assertEquals(date("2026-12-24"), next.date)
        assertEquals("Завтра в день, подмена", headline(next, date("2026-12-23")))
    }

    private val side = Alarm(
        id = 1, name = "Подработка", time = time("07:30"), repeat = Repeat.DATES,
        dates = setOf(date("2027-01-05"), date("2027-01-12"), date("2026-12-01")),
    )

    private fun weekly(time: String, vararg days: DayOfWeek) =
        Alarm(2, "Работа", time(time), Repeat.WEEKLY, days = days.toSet())

    @Test fun `по датам берётся ближайшая будущая`() {
        val next = side.nextFiring(at("2026-12-22T10:00"), KYIV)!!
        assertEquals(at("2027-01-05T07:30"), next.at)
        assertEquals(at("2027-01-12T07:30"), side.nextFiring(next.at, KYIV)!!.at)
    }

    @Test fun `по датам кончились или выключен`() {
        assertNull(side.nextFiring(at("2027-02-01T00:00"), KYIV))
        assertNull(side.copy(enabled = false).nextFiring(at("2026-12-22T10:00"), KYIV))
    }

    @Test fun `разовый встаёт на сегодня или на завтра`() {
        val now = at("2026-12-22T10:00")
        assertEquals(setOf(date("2026-12-22")), oneShot(1, "Разовый", time("10:01"), now, KYIV).dates)
        assertEquals(setOf(date("2026-12-23")), oneShot(1, "Разовый", time("10:00"), now, KYIV).dates)
        val newYear = at("2026-12-31T23:00")
        assertEquals(setOf(date("2027-01-01")), oneShot(1, "Разовый", time("08:00"), newYear, KYIV).dates)
    }

    @Test fun `из всех будильников звонит самый ранний`() {
        val state = AlarmState(
            plan = twoTwo("2026-12-22"),
            alarms = listOf(side, Alarm(2, "Рейс", time("04:00"), Repeat.DATES, dates = setOf(date("2026-12-23")))),
        )
        val next = state.nextFiring(at("2026-12-22T12:00"), KYIV)!!
        assertEquals("Рейс", next.name)
        assertEquals(at("2026-12-23T04:00"), next.at)
        assertEquals(at("2026-12-23T06:00"), state.nextFiring(next.at, KYIV)!!.at)
    }

    @Test fun `разовый после звонка выключается и остаётся в списке`() {
        val now = at("2026-12-22T10:00")
        val once = oneShot(2, "Разовый", time("11:00"), now, KYIV)
        val state = AlarmState(alarms = listOf(side, once))
        val fired = state.nextFiring(now, KYIV)!!
        val after = state.afterFiring(fired.at, KYIV)
        assertEquals(listOf(side, once.copy(enabled = false)), after.alarms)
    }

    @Test fun `проверочный после звонка удаляется`() {
        val now = at("2026-12-22T10:00")
        val test = oneShot(2, "Проверка", time("10:01"), now, KYIV).copy(temporary = true)
        val after = AlarmState(alarms = listOf(side, test)).afterFiring(at("2026-12-22T10:01"), KYIV)
        assertEquals(listOf(side), after.alarms)
    }

    @Test fun `разовый на ту же минуту, что и смена, тоже выключается`() {
        val once = Alarm(2, "Разовый", time("06:00"), Repeat.ONCE, dates = setOf(date("2026-12-23")))
        val state = AlarmState(plan = twoTwo("2026-12-22"), alarms = listOf(once))
        val after = state.afterFiring(at("2026-12-23T06:00"), KYIV)
        assertEquals(listOf(once.copy(enabled = false)), after.alarms)
    }

    @Test fun `выключенный разовый встаёт заново от сегодняшнего дня`() {
        val old = Alarm(1, "", time("07:00"), Repeat.ONCE, dates = setOf(date("2026-12-01")), enabled = false)
        val again = old.switchedOn(at("2026-12-22T06:00"), KYIV)
        assertEquals(setOf(date("2026-12-22")), again.dates)
        assertEquals(setOf(date("2026-12-23")), old.switchedOn(at("2026-12-22T08:00"), KYIV).dates)
        // Остальные виды при включении дат не меняют.
        assertEquals(side.dates, side.copy(enabled = false).switchedOn(at("2026-12-22T08:00"), KYIV).dates)
    }

    @Test fun `по дням недели звонит только в отмеченные и по кругу`() {
        // 22 декабря 2026 это вторник
        val alarm = weekly("07:00", DayOfWeek.MONDAY, DayOfWeek.FRIDAY)
        val first = alarm.nextFiring(at("2026-12-22T12:00"), KYIV)!!
        assertEquals(at("2026-12-25T07:00"), first.at)
        val second = alarm.nextFiring(first.at, KYIV)!!
        assertEquals(at("2026-12-28T07:00"), second.at)
        assertEquals(at("2027-01-01T07:00"), alarm.nextFiring(second.at, KYIV)!!.at)
    }

    @Test fun `по дням недели ровно через неделю, если сегодня уже прозвучал`() {
        val alarm = weekly("07:00", DayOfWeek.TUESDAY)
        assertEquals(at("2026-12-22T07:00"), alarm.nextFiring(at("2026-12-22T06:59"), KYIV)!!.at)
        assertEquals(at("2026-12-29T07:00"), alarm.nextFiring(at("2026-12-22T07:00"), KYIV)!!.at)
    }

    @Test fun `по дням недели без дней и выключенный не звонят`() {
        assertNull(weekly("07:00").nextFiring(at("2026-12-22T12:00"), KYIV))
        assertNull(weekly("07:00", DayOfWeek.MONDAY).copy(enabled = false).nextFiring(at("2026-12-22T12:00"), KYIV))
    }

    @Test fun `по дням недели после звонка остаётся включённым`() {
        val alarm = weekly("07:00", DayOfWeek.TUESDAY)
        val after = AlarmState(alarms = listOf(alarm)).afterFiring(at("2026-12-22T07:00"), KYIV)
        assertEquals(listOf(alarm), after.alarms)
    }

    @Test fun `по дням недели в день перевода часов`() {
        val alarm = weekly("02:30", DayOfWeek.SUNDAY)
        // 28 марта 2027 в Берлине 02:30 нет: звоним в момент перевода
        val spring = alarm.nextFiring(at("2027-03-27T12:00", BERLIN), BERLIN)!!
        assertEquals(Instant.parse("2027-03-28T01:00:00Z"), spring.at)
        // 31 октября 02:30 дважды: звоним один раз
        val autumn = alarm.nextFiring(at("2027-10-30T12:00", BERLIN), BERLIN)!!
        assertEquals(Instant.parse("2027-10-31T00:30:00Z"), autumn.at)
        assertEquals(at("2027-11-07T02:30", BERLIN), alarm.nextFiring(autumn.at, BERLIN)!!.at)
    }

    @Test fun `пропущенный, пока телефон был выключен, выключается`() {
        val once = Alarm(1, "", time("07:00"), Repeat.ONCE, dates = setOf(date("2026-12-22")))
        val dates = side.copy(id = 2, dates = setOf(date("2026-12-21")))
        val test = once.copy(id = 3, temporary = true)
        val state = AlarmState(alarms = listOf(once, dates, test, weekly("07:00", DayOfWeek.TUESDAY).copy(id = 4)))
        val before = state.withoutPassed(at("2026-12-22T06:59"), KYIV)
        assertEquals(listOf(true, false, true, true), before.alarms.map { it.enabled })
        val late = state.withoutPassed(at("2026-12-22T07:30"), KYIV)
        assertEquals(listOf(1, 2, 4), late.alarms.map { it.id })
        assertEquals(listOf(false, false, true), late.alarms.map { it.enabled })
        // А звонок другого будильника чужих не выключает: они могли опоздать и ещё зазвонят.
        assertEquals(state, state.afterFiring(at("2026-12-22T07:30"), KYIV))
    }

    @Test fun `смена берёт свою мелодию и громкость, обычный свою`() {
        val state = AlarmState(
            plan = twoTwo("2026-12-22"),
            alarms = listOf(weekly("09:00", DayOfWeek.WEDNESDAY).copy(sound = "les", volume = 10)),
            settings = Settings(shiftSound = "kapel", shiftVolume = 3),
        )
        val shift = state.nextFiring(at("2026-12-22T12:00"), KYIV)!!
        assertEquals("kapel" to 3, shift.sound to shift.volume)
        val own = state.nextFiring(shift.at, KYIV)!!
        assertEquals("les" to 10, own.sound to own.volume)
    }

    @Test fun `совпали по минуте, главнее обычный, а громкость самая большая`() {
        val alarm = weekly("06:00", DayOfWeek.WEDNESDAY).copy(sound = "marimba", volume = 2)
        val state = AlarmState(
            plan = twoTwo("2026-12-22"), alarms = listOf(alarm),
            settings = Settings(shiftSound = "kapel", shiftVolume = 9),
        )
        val next = state.nextFiring(at("2026-12-22T12:00"), KYIV)!!
        assertEquals(FiringKind.ALARM, next.kind)
        assertEquals("marimba" to 9, next.sound to next.volume)
    }

    @Test fun `отложенный помнит мелодию и громкость`() {
        val state = AlarmState(settings = Settings(snoozeMinutes = 5))
        val now = at("2026-12-22T07:00:10")
        val next = state.snoozed(now, "Работа", 0, "own:Моя.mp3", 2).nextFiring(now, KYIV)!!
        assertEquals("own:Моя.mp3" to 2, next.sound to next.volume)
        assertEquals(Duration.ofMinutes(5), Duration.between(now, next.at))
    }

    @Test fun `отложенный сигнал идёт первым и потом снимается`() {
        val state = AlarmState(plan = twoTwo("2026-12-22"), settings = Settings(snoozeMinutes = 10))
        val now = at("2026-12-22T06:00:30")
        val snoozed = state.snoozed(now, "Дневная смена", previousCount = 0)
        val next = snoozed.nextFiring(now, KYIV)!!
        assertEquals(FiringKind.SNOOZE, next.kind)
        assertEquals(Duration.ofMinutes(10), Duration.between(now, next.at))
        assertEquals(time("06:10"), next.time)
        assertEquals(1, next.snoozeCount)
        assertEquals(emptyList<Snooze>(), snoozed.afterFiring(next.at, KYIV).snoozes)
    }

    @Test fun `отложили два будильника подряд, звонят оба`() {
        val both = AlarmState()
            .snoozed(at("2026-12-22T07:00:10"), "Таблетки", 0, alarmId = 1)
            .snoozed(at("2026-12-22T07:05:20"), "Работа", 2, alarmId = 2)
        val pills = both.nextFiring(at("2026-12-22T07:05:20"), KYIV)!!
        assertEquals(Triple(at("2026-12-22T07:10:10"), "Таблетки", 1), Triple(pills.at, pills.name, pills.snoozeCount))
        val work = both.afterFiring(pills.at, KYIV).nextFiring(pills.at, KYIV)!!
        assertEquals(Triple(at("2026-12-22T07:15:20"), "Работа", 3), Triple(work.at, work.name, work.snoozeCount))

        // Тот же будильник отложили ещё раз: прежний срок отменяется, чужой остаётся.
        val again = both.snoozed(pills.at, "Таблетки", pills.snoozeCount, alarmId = 1)
        assertEquals(listOf(work.at, at("2026-12-22T07:20:10")), again.snoozes.map { it.at })
    }

    @Test fun `отозвались на второй будильник, первый сам уже не вернётся, а отложенный человеком вернётся`() {
        val both = AlarmState()
            .snoozed(at("2026-12-22T07:01:00.5"), "Подъём", 0, alarmId = 1, unanswered = true)
            .snoozed(at("2026-12-22T07:02:00"), "Таблетки", 0, alarmId = 2)
        assertEquals(listOf(at("2026-12-22T07:01"), null), both.snoozes.map { it.unanswered })
        assertEquals(both.withoutSnooze(1), both.answered())
        // Пока никто не отозвался, звонят оба.
        assertEquals("Подъём", both.nextFiring(at("2026-12-22T07:05"), KYIV)!!.name)
    }

    @Test fun `пока сигнал звонит, за ним стоит ещё один такой же`() {
        val other = AlarmState().snoozed(at("2026-12-22T06:55"), "Таблетки", 0, alarmId = 2)
        fun AlarmState.ringing(now: String, count: Int = 0) = backedUp(at(now), "Работа", count, "marimba", 9, alarmId = 1)
        // Звонит с 07:00, через минуту запасной отодвинули.
        val ringing = other.ringing("2026-12-22T07:00").ringing("2026-12-22T07:01")
        assertEquals(Snooze(at("2026-12-22T07:02:50"), "Работа", 1, "marimba", 9, alarmId = 1), ringing.snoozes.last())
        // Телефон перезагрузился: запасной звонит в свой срок, а включился позже, сразу.
        assertEquals("Работа", ringing.nextFiring(at("2026-12-22T07:02"), KYIV)!!.name)
        val late = ringing.missed(at("2026-12-22T07:02:50"), at("2026-12-22T07:00"), at("2026-12-22T07:04"), KYIV)
        assertEquals("Работа", late.catchUp(at("2026-12-22T07:04"), KYIV)!!.name)
        // Выключили: чужой отложенный остаётся. А запасной снимает только сам звонок.
        assertEquals(other, ringing.withoutSnooze(1))
        assertEquals(ringing, ringing.answered())
        // Сам он больше не отложится, но оборваться может и последний раз. А после пяти подряд не возвращается.
        assertEquals(MAX_SNOOZES + 1, other.ringing("2026-12-22T07:00", MAX_SNOOZES).snoozes.last().count)
        assertEquals(other, other.ringing("2026-12-22T07:00", 5))
    }

    @Test fun `что должно было прозвенеть, пока телефон был выключен`() {
        val once = Alarm(3, "Поезд", time("05:40"), Repeat.ONCE, dates = setOf(date("2026-12-23")))
        val off = Alarm(4, "Выключен", time("05:50"), Repeat.WEEKLY, days = DayOfWeek.entries.toSet(), enabled = false)
        val state = AlarmState(plan = twoTwo("2026-12-22"), alarms = listOf(weekly("07:00", DayOfWeek.TUESDAY), once, off))
            .snoozed(at("2026-12-22T07:01"), "Работа", 0, alarmId = 2)
        fun missed(armed: String?, fired: String?, now: String) =
            state.missed(armed?.let(::at), fired?.let(::at), at(now), KYIV).map { "${label(it)} ${it.time}" }
        val all = listOf("Работа 07:00", "Работа 07:11", "Поезд 05:40", "Дневная смена 06:00")
        assertEquals(all, missed("2026-12-22T07:00", null, "2026-12-23T06:00"))
        assertEquals(emptyList<String>(), missed("2026-12-23T05:40", null, "2026-12-23T05:39"))
        assertEquals(emptyList<String>(), missed(null, null, "2026-12-23T06:00"))
        // Первый из них всё-таки прозвенел.
        assertEquals(all.drop(1), missed("2026-12-22T07:00", "2026-12-22T07:00", "2026-12-23T06:00"))
        // Часы переводили вперёд и вернули: последний звонок остался в будущем, пропущенные всё равно видно.
        assertEquals(all, missed("2026-12-22T07:00", "2027-03-10T09:00", "2026-12-23T06:00"))
        // Телефон пролежал выключенным полгода: вспоминаем только последний месяц.
        assertEquals("Дневная смена 06:00", missed("2026-12-22T07:00", null, "2027-06-21T12:00").first())
    }

    @Test fun `часовой пояс ушёл вперёд и перескочил через звонок`() {
        // В Киеве 12:30, в Токио уже 19:30. Пропало то, что ждало своего часа, а не то, что утром прозвенело.
        val now = at("2026-12-23T12:30")
        val everyDay = DayOfWeek.entries.toTypedArray()
        val train = Alarm(3, "Поезд", time("14:00"), Repeat.ONCE, dates = setOf(date("2026-12-23")))
        val state = AlarmState(alarms = listOf(weekly("07:00", *everyDay), weekly("19:20", *everyDay), train))
            .snoozed(now, "Отложенный", 0, alarmId = 1)
        val armed = state.nextFiring(now, KYIV)!!.at
        fun missed(zone: ZoneId) = state.missed(armed, null, now, zone, armedZone = KYIV).map { it.at }
        // Момент тоже по новому поясу: 19:20 было десять минут назад, такой ещё звонит вдогонку.
        assertEquals(listOf(at("2026-12-23T14:00", TOKYO), at("2026-12-23T19:20", TOKYO)), missed(TOKYO))
        assertEquals(emptyList<Instant>(), missed(LONDON))
        assertEquals(emptyList<Instant>(), missed(KYIV))
    }

    /** Что зазвонит сразу, если в этот момент пояс с [from] сменился на [to]. */
    private fun AlarmState.ringsOnHop(now: Instant, from: ZoneId, to: ZoneId, rung: Set<String> = emptySet()): String? =
        missed(nextFiring(now, from)?.at, null, now, to, armedZone = from, rung = rung).catchUp(now, from)?.mark

    @Test fun `опоздал из-за смены пояса не больше часа, звонит сразу`() {
        // В Киеве полночь, в Токио уже семь утра.
        val now = at("2026-12-23T00:00")
        fun rings(time: String) = AlarmState(alarms = listOf(weekly(time, DayOfWeek.WEDNESDAY))).ringsOnHop(now, KYIV, TOKYO)
        assertEquals("2026-12-23T07:00", rings("07:00"))
        assertEquals("2026-12-23T06:00", rings("06:00"))
        assertNull(rings("05:59"))
        assertNull(rings("07:01"))
        // Смены по тем же правилам: подъём в 06:00.
        assertEquals("2026-12-23T06:00", AlarmState(plan = twoTwo("2026-12-22")).ringsOnHop(now, KYIV, TOKYO))
    }

    @Test fun `телефон был выключен, догоняем не больше 15 минут`() {
        val state = AlarmState(alarms = listOf(weekly("07:00", DayOfWeek.WEDNESDAY)))
        // Сколько прошло, считаем от назначенного срока, даже если пояс за это время сменился.
        for (zone in listOf(KYIV, ISTANBUL)) {
            fun rings(now: String) = state.missed(at("2026-12-23T07:00"), null, at(now), zone, KYIV).catchUp(at(now), KYIV)?.mark
            assertEquals("2026-12-23T07:00", rings("2026-12-23T07:15"))
            assertNull(rings("2026-12-23T07:16"))
        }
        // Отложенный привязан к моменту: пояс на него не влияет, и на это время уже могли звонить.
        val snoozed = AlarmState(settings = Settings(snoozeMinutes = 10)).snoozed(at("2026-12-23T07:00:30"), "", 0)
        fun late(now: String) = snoozed
            .missed(at("2026-12-23T07:10:30"), null, at(now), TOKYO, KYIV, rung = setOf("2026-12-23T07:10")).catchUp(at(now), KYIV)
        assertEquals(at("2026-12-23T07:10:30"), late("2026-12-23T07:25")?.at)
        assertNull(late("2026-12-23T07:26"))
    }

    @Test fun `пояс перескочил через несколько будильников, звонит самый громкий`() {
        val now = at("2026-12-23T06:30") // в Стамбуле 07:30
        val quiet = weekly("07:00", DayOfWeek.WEDNESDAY).copy(volume = 2)
        val loud = quiet.copy(id = 3, time = time("07:10"), volume = 9)
        val state = AlarmState(alarms = listOf(quiet, loud, loud.copy(id = 4, time = time("07:20"))))
        assertEquals("2026-12-23T07:10", state.ringsOnHop(now, KYIV, ISTANBUL))
    }

    @Test fun `у границы пояс скачет туда и обратно, каждый звонок звучит один раз`() {
        val state = AlarmState(alarms = listOf(weekly("07:00", DayOfWeek.WEDNESDAY), weekly("07:10", DayOfWeek.WEDNESDAY)))
        val rung = setOf("2026-12-23T07:00", "2026-12-23T07:10")
        // Прозвенели в Киеве, телефон на минуту поймал Берлин (там 06:29) и вернулся.
        assertNull(state.ringsOnHop(at("2026-12-23T07:30"), BERLIN, KYIV, rung))
        // Пока телефон был на берлинском, в Киеве подошёл поезд: он не звонил, и он зазвонит.
        val train = Alarm(3, "Поезд", time("07:20"), Repeat.ONCE, dates = setOf(date("2026-12-23")))
        assertEquals("2026-12-23T07:20", state.withAlarm(train).ringsOnHop(at("2026-12-23T07:30"), BERLIN, KYIV, rung))
        // Поймал Стамбул в 06:05 (там уже 07:05), прозвенел раньше срока и вернулся: в 07:00 по Киеву зазвонит снова.
        assertEquals("2026-12-23T07:00", state.ringsOnHop(at("2026-12-23T06:05"), KYIV, ISTANBUL))
        assertEquals(at("2026-12-23T07:00"), state.nextFiring(at("2026-12-23T06:10"), KYIV)!!.at)
        // А ещё один скачок в Стамбул его уже не повторяет.
        assertNull(state.ringsOnHop(at("2026-12-23T06:06"), KYIV, ISTANBUL, setOf("2026-12-23T07:00")))
    }

    @Test fun `смена часового пояса сохраняет время на часах`() {
        val state = AlarmState(plan = twoTwo("2026-12-22"))
        val now: Instant = at("2026-12-22T12:00", KYIV)
        val home = state.nextFiring(now, KYIV)!!
        val london = state.nextFiring(now, LONDON)!!
        assertEquals(time("06:00"), home.time)
        assertEquals(time("06:00"), london.time)
        assertEquals(Duration.ofHours(2), Duration.between(home.at, london.at))
    }

    @Test fun `в другом поясе может быть уже другая дата`() {
        // 22 декабря 20:40 в Киеве это 23 декабря 03:40 в Токио
        val state = AlarmState(plan = dayNightPlan())
        val now = at("2026-12-22T20:40", KYIV)
        val next = state.nextFiring(now, TOKYO)!!
        assertEquals(at("2026-12-23T06:00", TOKYO), next.at)
        assertEquals("Зазвонит через 2 ч 20 мин, сегодня", countdownText(now, next.at, TOKYO).plain())
    }

    @Test fun `после перелёта на запад будильник пересчитывается вперёд`() {
        val plan = twoTwo("2026-12-22")
        // в Киеве уже 06:30, а в Лондоне только 04:30: сегодняшний подъём снова впереди
        val now = at("2026-12-22T06:30", KYIV)
        assertEquals(at("2026-12-23T06:00", KYIV), plan.nextFiring(now, KYIV)!!.at)
        assertEquals(at("2026-12-22T06:00", LONDON), plan.nextFiring(now, LONDON)!!.at)
    }

    @Test fun `часы перевели вперёд, пропавшее время звонит в момент перевода`() {
        val alarm = Alarm(1, "Рано", time("02:30"), Repeat.DATES, dates = setOf(date("2027-03-28")))
        val next = alarm.nextFiring(at("2027-03-27T12:00", BERLIN), BERLIN)!!
        assertEquals(Instant.parse("2027-03-28T01:00:00Z"), next.at)
    }

    @Test fun `часы перевели назад, повторённое время звонит один раз`() {
        val alarm = Alarm(1, "Рано", time("02:30"), Repeat.DATES, dates = setOf(date("2027-10-31")))
        val next = alarm.nextFiring(at("2027-10-30T12:00", BERLIN), BERLIN)!!
        assertEquals(Instant.parse("2027-10-31T00:30:00Z"), next.at)
        assertNull(alarm.nextFiring(next.at, BERLIN))
    }

    @Test fun `в день перевода часов смена звонит по местному времени`() {
        val plan = ShiftPlan(Cycle(listOf(Shift.DAY), date("2027-03-01")))
        val before = plan.nextFiring(at("2027-03-27T12:00", BERLIN), BERLIN)!!
        val after = plan.nextFiring(before.at, BERLIN)!!
        assertEquals(at("2027-03-28T06:00", BERLIN), before.at)
        assertEquals(Duration.ofHours(24), Duration.between(before.at, after.at))
        val eve = plan.nextFiring(at("2027-03-27T00:00", BERLIN), BERLIN)!!
        assertEquals(Duration.ofHours(23), Duration.between(eve.at, before.at))
        assertNotNull(after)
    }

    private val gentle = Alarm(
        3, "Работа", time("07:00"), Repeat.WEEKLY, days = DayOfWeek.entries.toSet(), gentle = Gentle(5, "les"),
    )
    private val ring = at("2026-12-24T07:00")
    private val duringMusic = at("2026-12-24T06:57")

    @Test fun `музыка начинается за выбранные минуты, а у кого её нет, молчит`() {
        val next = AlarmState(alarms = listOf(gentle)).nextFiring(duringMusic, KYIV)!!
        assertEquals(ring to at("2026-12-24T06:55"), next.at to next.musicAt)
        assertEquals("les", next.gentle.sound)
        assertNull(AlarmState(alarms = listOf(gentle.copy(gentle = null))).nextFiring(duringMusic, KYIV)!!.musicAt)
        // У смен свой мягкий подъём, а отложенный звонит без музыки.
        val shifts = AlarmState(plan = twoTwo("2026-12-22"), settings = Settings(shiftGentle = Gentle(10)))
        assertEquals(at("2026-12-26T05:50"), shifts.nextFiring(duringMusic, KYIV)!!.musicAt)
        assertNull(shifts.snoozed(duringMusic, "Дневная смена", 0).nextFiring(duringMusic, KYIV)!!.musicAt)
    }

    @Test fun `совпали по минуте, музыка есть, если её просит хоть один`() {
        val plain = gentle.copy(id = 1, gentle = Gentle(0))
        val next = AlarmState(alarms = listOf(plain, gentle)).nextFiring(duringMusic, KYIV)!!
        assertEquals(1 to gentle.gentle, next.alarmId to next.gentle)
    }

    @Test fun `отменили под музыку, сегодня не звонит, а завтра как обычно`() {
        val once = Alarm(4, "Поезд", time("07:00"), Repeat.ONCE, dates = setOf(date("2026-12-24")))
        val dates = Alarm(5, "Врач", time("07:00"), Repeat.DATES, dates = setOf(date("2026-12-24"), date("2027-01-05")))
        val other = Alarm(6, "Кофе", time("07:10"), Repeat.WEEKLY, days = DayOfWeek.entries.toSet())
        val plan = twoTwo("2026-12-24").copy(dayTime = time("07:00"))
        val state = AlarmState(plan = plan, alarms = listOf(gentle, once, dates, other)).cancelled(ring, KYIV)
        assertEquals(other.id, state.nextFiring(duringMusic, KYIV)!!.alarmId)
        val next = state.alarms.map { it.nextFiring(duringMusic, KYIV)?.date }
        assertEquals(listOf(date("2026-12-25"), null, date("2027-01-05"), date("2026-12-24")), next)
        assertEquals(date("2026-12-25"), state.shiftFiring(duringMusic, KYIV)!!.date)
        // Разовый выключен, как после звонка. А в пропущенные отменённый не попадает.
        assertEquals(listOf(true, false, true, true), state.alarms.map { it.enabled })
        assertEquals(emptyList<Firing>(), state.missed(ring, null, at("2026-12-24T07:05"), KYIV))
    }

    @Test fun `отменили и передумали, на то же время можно поставить снова`() {
        val state = AlarmState(alarms = listOf(gentle), plan = twoTwo("2026-12-24").copy(dayTime = time("07:00")))
            .cancelled(ring, KYIV)
        fun AlarmState.next() = nextFiring(duringMusic, KYIV)!!.at
        assertEquals(at("2026-12-25T07:00"), state.next())
        assertEquals(ring, state.withAlarm(gentle.copy(id = 9)).next())
        assertEquals(ring, state.withAlarm(state.alarms.single().switchedOn(duringMusic, KYIV)).next())
        assertEquals(at("2026-12-24T07:30"), state.withAlarm(state.alarms.single().copy(time = time("07:30"))).next())
        assertEquals(ring, state.withPlanEnabled(false).withPlanEnabled(true).next())
    }

    @Test fun `отменили в ночь перевода часов, пропавшее время не возвращается`() {
        // 28 марта 2027 года в 03:00 часы в Киеве переводят на 04:00: будильник на 03:30 звонит в момент перевода.
        val early = gentle.copy(time = time("03:30"))
        val state = AlarmState(alarms = listOf(early))
        val first = state.nextFiring(at("2027-03-28T02:50"), KYIV)!!
        assertEquals(at("2027-03-28T04:00"), first.at)
        assertEquals(date("2027-03-29"), state.cancelled(first.at, KYIV).nextFiring(at("2027-03-28T02:50"), KYIV)!!.date)
    }
}
