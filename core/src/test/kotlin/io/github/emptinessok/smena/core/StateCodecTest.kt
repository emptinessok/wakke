package io.github.emptinessok.smena.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class StateCodecTest {
    private val full = AlarmState(
        plan = dayNightPlan()
            .copy(
                dayTime = time("05:45"), nightTime = time("18:10"), enabled = false,
                skipped = LocalDateTime.parse("2026-12-24T18:10"),
            )
            .withChange(date("2027-01-05"), DayChange(Shift.OFF))
            .withChange(date("2027-01-06"), DayChange(Shift.NIGHT, time("16:00"))),
        alarms = listOf(
            Alarm(
                1, "Подработка в субботу", time("07:30"), Repeat.DATES,
                dates = setOf(date("2027-01-12"), date("2027-01-05")),
                sound = "own:Моя песня 100% (2).mp3", volume = 10, gentle = Gentle(0, "own:Тихая: до 100% громкости.mp3"),
            ),
            Alarm(2, "Проверка", time("09:00:30"), Repeat.ONCE, dates = setOf(date("2026-12-23")), temporary = true),
            Alarm(3, "", time("10:00"), Repeat.DATES, enabled = false),
            Alarm(
                4, "Работа", time("07:00"), Repeat.WEEKLY,
                days = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY, DayOfWeek.SUNDAY),
                sound = "content://media/internal/audio/media/42?title=a%20b", volume = 1,
                gentle = Gentle(5), skipped = LocalDateTime.parse("2026-12-25T07:00"),
            ),
        ),
        settings = Settings(
            5, 0, vibrate = false, shiftSound = "les", shiftVolume = 3, theme = ThemeMode.DARK,
            shiftGentle = Gentle(10, "content://media/internal/audio/media/42?title=a%20b"), ringMinutes = 1,
        ),
        snoozes = listOf(
            Snooze(
                Instant.ofEpochMilli(1_798_000_000_000), "Работа и дорога", 2, "own:a b.ogg", 10, alarmId = 4,
                unanswered = Instant.ofEpochMilli(1_797_999_400_000),
            ),
            Snooze(Instant.ofEpochMilli(1_798_000_300_000), "Дневная смена", 1),
        ),
    )

    @Test fun `сохранили и прочитали то же самое`() {
        assertEquals(full, StateCodec.decode(StateCodec.encode(full)))
        assertEquals(AlarmState(), StateCodec.decode(StateCodec.encode(AlarmState())))
    }

    /** Ровно то, что записала версия 1.1. */
    private val previous = """
        smena 2
        plan DDNNOOOO 2026-12-22 05:45 18:10 1
        change 2027-01-06 N 16:00
        alarm 1 07:00 1 WEEKLY 15 - M 0 own:Моя%20песня.mp3 Работа
        alarm 2 09:30 0 DATES - 2027-01-05,2027-01-12 G 0 rassvet 
        snooze 1798000000000 2 1 M own:Моя%20песня.mp3 Работа
        settings 5 60 0 DARK G les
    """.trimIndent() + "\n"

    @Test fun `данные версии 1,1 переносятся, «сразу максимум» это 10, «постепенно» громкость телефона`() {
        val state = StateCodec.decode(previous) { 4 }
        assertEquals(
            AlarmState(
                plan = dayNightPlan().copy(dayTime = time("05:45"), nightTime = time("18:10"))
                    .withChange(date("2027-01-06"), DayChange(Shift.NIGHT, time("16:00"))),
                alarms = listOf(
                    Alarm(
                        1, "Работа", time("07:00"), Repeat.WEEKLY, days = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                        sound = "own:Моя песня.mp3", volume = 10,
                    ),
                    Alarm(
                        2, "", time("09:30"), Repeat.DATES, enabled = false,
                        dates = setOf(date("2027-01-05"), date("2027-01-12")), volume = 4,
                    ),
                ),
                settings = Settings(5, 60, vibrate = false, shiftSound = "les", shiftVolume = 4, theme = ThemeMode.DARK, shiftGentle = Gentle()),
                snoozes = listOf(
                    Snooze(Instant.ofEpochMilli(1_798_000_000_000), "Работа", 2, "own:Моя песня.mp3", 10, alarmId = 1),
                ),
            ),
            state,
        )
        // Дальше хранится уже в новом виде и громкость телефона больше не спрашивает.
        assertEquals(state, StateCodec.decode(StateCodec.encode(state)) { error("не нужна") })
    }

    /** Ровно то, что писали версии с 1.2 по 1.4.2. */
    private val beforeMusic = """
        smena 3
        plan DDOO 2026-12-22 06:00 17:30 1
        alarm 1 07:00 1 WEEKLY 12345 - 8 0 rassvet Работа и дорога
        alarm 2 09:30 0 ONCE - 2026-12-27 3 0 own:Моя%20песня.mp3 
        settings 10 30 1 SYSTEM 8 les
    """.trimIndent() + "\n"

    @Test fun `данные до 1,5 читаются как были, у заведённых музыки до звонка нет, у новых есть`() {
        val state = StateCodec.decode(beforeMusic) { error("не нужна") }
        assertEquals(
            AlarmState(
                plan = twoTwo("2026-12-22"),
                alarms = listOf(
                    Alarm(1, "Работа и дорога", time("07:00"), Repeat.WEEKLY, days = DayOfWeek.entries.take(5).toSet()),
                    Alarm(
                        2, "", time("09:30"), Repeat.ONCE, enabled = false, dates = setOf(date("2026-12-27")),
                        sound = "own:Моя песня.mp3", volume = 3,
                    ),
                ),
                settings = Settings(shiftSound = "les", shiftGentle = Gentle()),
            ),
            state,
        )
        assertEquals(state, StateCodec.decode(StateCodec.encode(state)))
        assertEquals(NEW_GENTLE, state.newAlarm(time("18:33")).gentle)
        // Графика не было: когда его заведут, он тоже новый.
        val noPlan = StateCodec.decode(beforeMusic.lines().filterNot { it.startsWith("plan") }.joinToString("\n"))
        assertEquals(NEW_GENTLE, noPlan.settings.shiftGentle)
    }

    /** Ровно то, что писали версии с 1.5 по 1.6.2. */
    private val beforeRingMinutes = """
        smena 4
        plan DDOO 2026-12-22 06:00 17:30 1 2026-12-30T06:00
        alarm 1 07:00 1 WEEKLY 12345 - 8 0 rassvet 5:tihoe 2026-12-30T07:00 Работа и дорога
        alarm 2 09:30 0 ONCE - 2026-12-27 3 0 own:Моя%20песня.mp3 - - 
        settings 15 60 0 DARK 6 les 1:own:Тихая.mp3
    """.trimIndent() + "\n"

    @Test fun `данные версий 1,5 и 1,6 читаются как были, без ответа звонит те же 10 минут`() {
        val state = StateCodec.decode(beforeRingMinutes) { error("не нужна") }
        assertEquals(
            AlarmState(
                plan = twoTwo("2026-12-22").copy(skipped = LocalDateTime.parse("2026-12-30T06:00")),
                alarms = listOf(
                    Alarm(
                        1, "Работа и дорога", time("07:00"), Repeat.WEEKLY, days = DayOfWeek.entries.take(5).toSet(),
                        gentle = Gentle(5), skipped = LocalDateTime.parse("2026-12-30T07:00"),
                    ),
                    Alarm(
                        2, "", time("09:30"), Repeat.ONCE, enabled = false, dates = setOf(date("2026-12-27")),
                        sound = "own:Моя песня.mp3", volume = 3,
                    ),
                ),
                settings = Settings(
                    15, 60, vibrate = false, shiftSound = "les", shiftVolume = 6, theme = ThemeMode.DARK,
                    shiftGentle = Gentle(1, "own:Тихая.mp3"), ringMinutes = 10,
                ),
            ),
            state,
        )
        assertEquals(state, StateCodec.decode(StateCodec.encode(state)))
    }

    /** Ровно то, что писали версия 1.7 и первая сборка 1.7.1. */
    private val beforeUnanswered = """
        smena 5
        alarm 1 07:00 1 WEEKLY 12345 - 8 0 rassvet 5:tihoe - Работа и дорога
        snooze 1798000000000 2 1 8 rassvet Работа и дорога
        snooze 1798000300000 1 - 3 own:Моя%20песня.mp3 
        settings 10 30 1 SYSTEM 8 rassvet 5:tihoe 1
    """.trimIndent() + "\n"

    @Test fun `данные версии 1,7 читаются как были, отложенный без отметки вернётся в любом случае`() {
        val state = StateCodec.decode(beforeUnanswered) { error("не нужна") }
        assertEquals(
            AlarmState(
                alarms = listOf(
                    Alarm(
                        1, "Работа и дорога", time("07:00"), Repeat.WEEKLY, days = DayOfWeek.entries.take(5).toSet(),
                        gentle = Gentle(5),
                    ),
                ),
                settings = Settings(ringMinutes = 1),
                snoozes = listOf(
                    Snooze(Instant.ofEpochMilli(1_798_000_000_000), "Работа и дорога", 2, alarmId = 1),
                    Snooze(Instant.ofEpochMilli(1_798_000_300_000), "", 1, "own:Моя песня.mp3", 3),
                ),
            ),
            state,
        )
        assertEquals(state, state.answered())
        assertEquals(state, StateCodec.decode(StateCodec.encode(state)))
    }

    @Test fun `непонятный мягкий подъём не отменяет будильник`() {
        val text = StateCodec.encode(full).replace(" 5:tihoe ", " ??? ")
        assertEquals(full.alarms.map { if (it.id == 4) it.copy(gentle = null) else it }, StateCodec.decode(text).alarms)
    }

    /** Ровно то, что записала первая версия приложения. */
    private val old = """
        smena 1
        plan DDNNOOOO 2026-12-22 05:45 18:10 0
        change 2027-01-06 N 16:00
        alarm 1 07:30 1 0 2027-01-05,2027-01-12 Подработка в субботу
        alarm 2 09:00 1 1 2026-12-23 Разовый
        alarm 3 10:00 0 0 - 
        snooze 1798000000000 2 Дневная смена
        settings 5 60 0 DARK content://media/internal/audio/media/42?title=a%20b
    """.trimIndent() + "\n"

    @Test fun `настройки первой версии переносятся`() {
        val sound = "content://media/internal/audio/media/42?title=a%20b"
        val state = StateCodec.decode(old) { 6 }
        assertEquals(
            dayNightPlan().copy(dayTime = time("05:45"), nightTime = time("18:10"), enabled = false)
                .withChange(date("2027-01-06"), DayChange(Shift.NIGHT, time("16:00"))),
            state.plan,
        )
        assertEquals(
            listOf(
                Alarm(
                    1, "Подработка в субботу", time("07:30"), Repeat.DATES,
                    dates = setOf(date("2027-01-05"), date("2027-01-12")), sound = sound, volume = 6,
                ),
                // Имя «Разовый» придумывало само приложение: теперь это видно и так.
                Alarm(2, "", time("09:00"), Repeat.ONCE, dates = setOf(date("2026-12-23")), sound = sound, volume = 6),
                Alarm(3, "", time("10:00"), Repeat.DATES, enabled = false, sound = sound, volume = 6),
            ),
            state.alarms,
        )
        assertEquals(
            Settings(5, 60, vibrate = false, shiftSound = sound, shiftVolume = 6, theme = ThemeMode.DARK, shiftGentle = Gentle()),
            state.settings,
        )
        assertEquals(
            listOf(Snooze(Instant.ofEpochMilli(1_798_000_000_000), "Дневная смена", 2, sound, 6)),
            state.snoozes,
        )
        // Дальше хранится уже в новом виде и читается так же.
        assertEquals(state, StateCodec.decode(StateCodec.encode(state)))
    }

    @Test fun `«громкость сразу» из первой версии звонит без нарастания и дальше`() {
        val state = StateCodec.decode("smena 1\nalarm 1 07:00 1 0 2027-01-05 \nsettings 10 0 1 SYSTEM -\n")
        assertEquals(0, state.settings.rampSeconds)
        assertEquals(Sounds.DEFAULT, state.settings.shiftSound)
    }

    @Test fun `пусто и мусор дают чистое состояние`() {
        assertEquals(AlarmState(), StateCodec.decode(null))
        assertEquals(AlarmState(), StateCodec.decode(""))
        assertEquals(AlarmState(), StateCodec.decode("что-то другое"))
    }

    @Test fun `испорченная строка не ломает остальное`() {
        val text = StateCodec.encode(full).replace("alarm 2 09:00:30", "alarm 2 9 утра")
        val decoded = StateCodec.decode(text)
        assertEquals(listOf(1, 3, 4), decoded.alarms.map { it.id })
        assertEquals(full.plan, decoded.plan)
    }

    @Test fun `непонятная громкость не отменяет будильник`() {
        val line = "smena 3\nalarm 1 07:00 1 WEEKLY 1 - %s 0 rassvet Работа\n"
        fun volume(code: String) = StateCodec.decode(line.format(code)) { 4 }.alarms.single().volume
        assertEquals(listOf(10, 1, 4), listOf("99", "0", "?").map(::volume))
    }

    @Test fun `повторившийся номер будильника отбрасывается`() {
        val line = StateCodec.encode(full).lines().first { it.startsWith("alarm 4 ") }
        assertEquals(full, StateCodec.decode(StateCodec.encode(full) + line + "\n"))
    }

    @Test fun `перевод строки в названии не портит файл`() {
        val state = AlarmState(alarms = listOf(Alarm(1, "Две\nстроки", time("07:00"), Repeat.ONCE)))
        assertEquals("Две строки", StateCodec.decode(StateCodec.encode(state)).alarms.single().name)
    }
}
