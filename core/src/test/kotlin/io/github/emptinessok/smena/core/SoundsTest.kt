package io.github.emptinessok.smena.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundsTest {
    @Test fun `названия мелодий`() {
        assertEquals("Рассвет", Sounds.title(Sounds.DEFAULT))
        assertEquals("Капель", Sounds.title("kapel"))
        assertEquals("Тихое утро", Sounds.title(Sounds.QUIET))
        assertEquals(6, Sounds.calm.toSet().size)
        // Неизвестное имя (например, из будущей версии) играет и называется как встроенная по умолчанию.
        assertEquals("Рассвет", Sounds.title("что-то"))
        assertEquals("Моя песня", Sounds.title(Sounds.own("Моя песня.mp3")))
        assertNull(Sounds.title("content://settings/system/alarm_alert"))
    }

    @Test fun `своя и телефонная различаются`() {
        assertTrue(Sounds.isPhone("content://media/internal/audio/media/42"))
        assertEquals("a://b.mp3", Sounds.ownFile(Sounds.own("a://b.mp3")))
        assertTrue(!Sounds.isPhone(Sounds.own("a://b.mp3")))
        assertNull(Sounds.ownFile("marimba"))
    }

    @Test fun `имя для добавленного файла`() {
        assertEquals("song.mp3", Sounds.freeFileName("song.mp3", emptySet()))
        assertEquals("song (2).mp3", Sounds.freeFileName("song.mp3", setOf("song.mp3")))
        assertEquals("song (3).mp3", Sounds.freeFileName("song.mp3", setOf("song.mp3", "song (2).mp3")))
        assertEquals("b.ogg", Sounds.freeFileName("../../a/b.ogg", emptySet()))
        assertEquals("скрытый", Sounds.freeFileName(".скрытый", emptySet()))
        assertEquals("Мелодия", Sounds.freeFileName("   ", emptySet()))
        assertEquals("a".repeat(60) + ".m4a", Sounds.freeFileName("a".repeat(200) + ".m4a", emptySet()))
    }

    @Test fun `удалённая мелодия везде заменяется встроенной`() {
        val own = Sounds.own("a.mp3")
        val state = AlarmState(
            alarms = listOf(
                Alarm(1, "", time("07:00"), Repeat.ONCE, sound = own),
                Alarm(2, "", time("08:00"), Repeat.ONCE, sound = "les", gentle = Gentle(5, own)),
            ),
            settings = Settings(shiftSound = own, shiftGentle = Gentle(0, own)),
            snoozes = listOf(Snooze(java.time.Instant.EPOCH, "", 1, own)),
        )
        assertEquals(setOf(own, "les"), state.usedSounds())
        val after = state.withoutSound(own)
        assertEquals(listOf(Sounds.DEFAULT, "les"), after.alarms.map { it.sound })
        assertEquals(listOf(null, Gentle(5, Sounds.DEFAULT)), after.alarms.map { it.gentle })
        assertEquals(setOf(Sounds.DEFAULT, "les"), after.usedSounds())
    }
}
