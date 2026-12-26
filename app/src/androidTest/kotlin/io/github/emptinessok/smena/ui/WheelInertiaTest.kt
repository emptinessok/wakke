package io.github.emptinessok.smena.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import io.github.emptinessok.smena.core.ThemeMode
import java.time.LocalTime
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Барабан времени крутится с инерцией. Время жеста задаёт сам тест, поэтому результат не зависит
 * от скорости эмулятора, в отличие от `adb shell input swipe`.
 */
class WheelInertiaTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun flickGoesFartherThanSlowDragAlongTheSamePath() {
        compose.setContent {
            SmenaTheme(ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    // Шторка целиком: внутри неё барабан и живёт.
                    TimeSheet(true, "Подъём", LocalTime.of(6, 0), {}, {})
                }
            }
        }
        val slow = swipeMinutes(millis = 2_000)
        val flick = (swipeMinutes(millis = 150) - slow + 60) % 60
        assertTrue("slow=$slow flick=$flick", slow in 2..4 && flick >= slow + 2)
    }

    private fun minutes() = compose.onNode(hasContentDescription("Минуты:", substring = true))

    /** Ведёт пальцем по всей высоте барабана минут и возвращает, на чём он остановился. */
    private fun swipeMinutes(millis: Long): Int {
        minutes().performTouchInput { swipeUp(startY = bottom - 1f, endY = top + 1f, durationMillis = millis) }
        compose.waitForIdle()
        val description = minutes().fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
        return description.substringAfter(": ").toInt()
    }
}
