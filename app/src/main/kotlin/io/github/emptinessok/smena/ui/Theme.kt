package io.github.emptinessok.smena.ui

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import io.github.emptinessok.smena.R
import io.github.emptinessok.smena.core.ThemeMode

val Golos = FontFamily(
    Font(R.font.golos_medium, FontWeight.Medium),
    Font(R.font.golos_semibold, FontWeight.SemiBold),
    Font(R.font.golos_bold, FontWeight.Bold),
)

/** Для крупного времени. */
val Unbounded = FontFamily(
    Font(R.font.unbounded_light, FontWeight.Light),
    // Нужен, когда в настройках телефона включён жирный шрифт: система просит начертание плотнее.
    Font(R.font.unbounded_regular, FontWeight.Normal),
)

/** Цвета «бумажных» экранов. Главный экран и сигнал берут цвета у неба. */
@Immutable
data class Paper(
    val dark: Boolean,
    val bg: Color,
    val raised: Color,
    val ink: Color,
    val soft: Color,
    val faint: Color,
    val day: Color,
    val night: Color,
    val nightMark: Color,
    val solid: Color,
    val onSolid: Color,
)

val LightPaper = Paper(
    dark = false,
    bg = Color(0xFFF3F8FB),
    raised = Color(0xFFFFFFFF),
    ink = Color(0xFF0C2136),
    soft = Color(0xFF4C6478),
    faint = Color(0x140C2136),
    day = Color(0xFFF7941D),
    night = Color(0xFF2460A8),
    nightMark = Color(0xFFFFFFFF),
    solid = Color(0xFF17384F),
    onSolid = Color(0xFFFFFFFF),
)

val DarkPaper = Paper(
    dark = true,
    bg = Color(0xFF0E1925),
    raised = Color(0xFF1A2A3A),
    ink = Color(0xFFF2F7FB),
    soft = Color(0xFFA0B4C4),
    faint = Color(0x1CF2F7FB),
    day = ACCENT,
    night = Color(0xFF6AA8EA),
    nightMark = Color(0xFF0E1925),
    solid = Color(0xFFF2F7FB),
    onSolid = Color(0xFF0E1925),
)

val LocalPaper = staticCompositionLocalOf { LightPaper }

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun SmenaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPaper provides if (isDark(mode)) DarkPaper else LightPaper, content = content)
}

/**
 * Приложение рисует и под панелями телефона. Прозрачный низ просим сами: до Android 10 библиотека подкладывает
 * под «Назад» и «Домой» светлую полосу, и на тёмной земле этих кнопок не видно.
 */
fun ComponentActivity.drawBehindBars() =
    enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(Color.Transparent.toArgb(), Color.Transparent.toArgb()))

/** Цвет значков в строке состояния и в панели навигации. */
@Composable
fun SystemBars(darkTop: Boolean, darkBottom: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = darkTop
        controller.isAppearanceLightNavigationBars = darkBottom
    }
}
