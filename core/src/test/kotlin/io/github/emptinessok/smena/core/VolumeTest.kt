package io.github.emptinessok.smena.core

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeTest {
    @Test fun `ползунок телефона наверху, шаги громкости равные, от едва слышно до полной`() {
        assertEquals(1f, gain(10, phone = 1f), 0f)
        assertEquals(0.0056f, gain(1, phone = 1f), 0.0001f)
        VOLUMES.zipWithNext { quiet, loud -> assertEquals(0.562f, gain(quiet, 1f) / gain(loud, 1f), 0.001f) }
    }

    @Test fun `ползунок не наверху, приглушаем только разницу, а усилить не можем`() {
        assertEquals(gain(9, phone = 1f), gain(4, phone = 0.5f), 0.001f)
        assertEquals(1f, gain(5, phone = 0.5f), 0f)
        assertEquals(1f, gain(10, phone = 0.5f), 0f)
    }

    @Test fun `музыка до звонка растёт от неслышной до двух ступеней тише звонка`() {
        assertEquals(gain(1, 1f), gain(8, 1f) * quietGain(0f), 0.0001f)
        assertEquals(gain(6, 1f), gain(8, 1f) * quietGain(1f), 0.0001f)
        (0..10).map { quietGain(it / 10f) }.zipWithNext { quiet, loud -> assertEquals(true, quiet < loud) }
    }
}
