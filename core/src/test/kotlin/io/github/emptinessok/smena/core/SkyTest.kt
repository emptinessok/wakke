package io.github.emptinessok.smena.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SkyTest {
    private fun clock(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

    @Test fun `текст на небе читается в любую минуту и в обеих темах`() {
        for (dark in listOf(false, true)) for (minute in 0 until 1440) {
            val c = Sky.colors(minute, dark)
            val worst = minOf(Sky.contrast(c.ink, c.top), Sky.contrast(c.ink, c.mid))
            assertTrue("${clock(minute)} dark=$dark контраст $worst", worst >= 4.0)
            assertTrue("земля ${clock(minute)}", Sky.contrast(Sky.GROUND_INK, c.ground) >= 7.0)
        }
    }

    @Test fun `почти весь день контраст не ниже нормы для обычного текста`() {
        for (dark in listOf(false, true)) {
            val weak = (0 until 1440).count {
                val c = Sky.colors(it, dark)
                minOf(Sky.contrast(c.ink, c.top), Sky.contrast(c.ink, c.mid)) < 4.5
            }
            assertTrue("dark=$dark слабых минут: $weak", weak <= 60)
        }
    }

    @Test fun `обводка отделяет рабочие дни от солнца`() {
        for (dark in listOf(false, true)) for (minute in Sky.SUNRISE until Sky.SUNSET) {
            val c = Sky.colors(minute, dark)
            val worst = minOf(Sky.contrast(Sky.MOON, c.body), Sky.contrast(Sky.MOON, Sky.ACCENT), Sky.contrast(Sky.MOON, Sky.NIGHT_ARCH))
            assertTrue("${clock(minute)} dark=$dark обводка $worst", worst >= 1.35)
        }
    }

    @Test fun `рабочие дни видны на фоне неба`() {
        for (dark in listOf(false, true)) for (minute in 0 until 1440) {
            val c = Sky.colors(minute, dark)
            // Хватает и заливки, и обводки: на светлом небе видна первая, на закате вторая.
            val outline = Sky.contrast(Sky.MOON, c.bottom)
            val worst = minOf(maxOf(Sky.contrast(Sky.ACCENT, c.bottom), outline), maxOf(Sky.contrast(Sky.NIGHT_ARCH, c.bottom), outline))
            assertTrue("${clock(minute)} dark=$dark день $worst", worst >= 1.3)
        }
    }

    @Test fun `небо меняется плавно`() {
        fun channels(color: Int) = listOf(color shr 16 and 0xFF, color shr 8 and 0xFF, color and 0xFF)
        for (dark in listOf(false, true)) for (minute in 0 until 1440) {
            val a = Sky.colors(minute, dark)
            val b = Sky.colors(minute + 1, dark)
            for ((x, y) in listOf(a.top to b.top, a.mid to b.mid, a.bottom to b.bottom, a.ground to b.ground)) {
                val step = channels(x).zip(channels(y)).maxOf { abs(it.first - it.second) }
                assertTrue("скачок в ${clock(minute)}: $step", step <= 6)
            }
        }
    }

    @Test fun `солнце днём, луна ночью`() {
        assertTrue(Sky.body(12 * 60).isSun)
        assertTrue(!Sky.body(23 * 60).isSun)
        assertEquals(0f, Sky.body(Sky.SUNRISE).progress, 0.001f)
        assertEquals(0.5f, Sky.body((Sky.SUNRISE + Sky.SUNSET) / 2).progress, 0.001f)
        assertEquals(0f, Sky.body(Sky.SUNSET).progress, 0.001f)
        assertTrue(Sky.body(Sky.SUNSET - 1).progress > 0.99f)
        assertTrue(Sky.body(Sky.SUNRISE - 1).progress > 0.99f)
    }

    @Test fun `звёзды только ночью`() {
        assertEquals(1f, Sky.colors(0, false).stars, 0.001f)
        assertEquals(0f, Sky.colors(13 * 60, false).stars, 0.001f)
    }

    @Test fun `минуты за пределами суток заворачиваются`() {
        assertEquals(Sky.colors(10, false), Sky.colors(1450, false))
        assertEquals(Sky.colors(1439, false), Sky.colors(-1, false))
    }
}
