package io.github.emptinessok.smena.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.emptinessok.smena.alarm.Alarms
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.Firing
import io.github.emptinessok.smena.core.countdownText
import io.github.emptinessok.smena.data.Store
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay

/** Что экраны умеют делать, кроме как показывать. */
class Actions(
    val open: (String) -> Unit,
    val back: () -> Unit,
    val tab: (Tab) -> Unit,
    val update: ((AlarmState) -> AlarmState) -> AlarmState,
    /** Короткое подтверждение «Зазвонит через…». */
    val announce: (Firing?) -> Unit,
)

@Composable
fun App(requested: String?, onRequestHandled: () -> Unit) {
    val context = LocalContext.current
    val state by Store.observe(context).collectAsStateWithLifecycle()

    // Стек экранов в одной строке: так он переживает пересоздание окна без лишнего кода.
    // Снизу стопки всегда главная вкладка: «назад» со «Смен» ведёт на неё, а уже оттуда из приложения.
    var path by rememberSaveable { mutableStateOf("home") }
    val stack = path.split('|')
    val route = stack.last()

    // Всё, что экран держит при себе (отмеченные даты, черновик графика), живёт, пока он в стеке.
    // Ушли назад без сохранения: в следующий раз экран откроется заново, по сохранённым данным.
    val holder = rememberSaveableStateHolder()
    // При запуске и с вкладки на вкладку показываем сразу: плавное появление мигнуло бы светлым фоном
    // посреди ночного неба.
    var instant by remember { mutableStateOf(true) }
    fun isTab(place: String) = Tab.entries.any { it.route == place }
    fun moveTo(next: String) {
        instant = isTab(path.substringAfterLast('|')) && isTab(next.substringAfterLast('|'))
        val kept = next.split('|')
        // Дважды: первый раз забывается открытый экран, второй то, что Android взял с него, пока приложение было свёрнуто.
        path.split('|').filter { it !in kept }.forEach { place -> repeat(2) { holder.removeState(place) } }
        path = next
    }
    fun goBack() = moveTo(path.split('|').dropLast(1).joinToString("|").ifEmpty { "home" })

    LaunchedEffect(requested) {
        if (requested != null) {
            moveTo(if (requested == "home") "home" else "home|$requested")
            onRequestHandled()
        }
    }
    BackHandler(enabled = stack.size > 1) { goBack() }

    var banner by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(banner) {
        if (banner != null) {
            delay(4_500)
            banner = null
        }
    }

    // Разрешение на уведомления спрашиваем не при запуске, а когда появился первый будильник.
    var asked by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun askNotifications(next: AlarmState) {
        if (asked || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (next.plan?.enabled != true && next.alarms.none { it.enabled }) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        asked = true
        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val actions = Actions(
        // Второе быстрое нажатие не должно класть тот же экран в стопку ещё раз.
        open = { target -> if (path.substringAfterLast('|') != target) moveTo("$path|$target") },
        back = { goBack() },
        tab = { tab -> moveTo(if (tab == Tab.ALARMS) "home" else "home|${tab.route}") },
        update = { change -> Alarms.update(context, change).also(::askNotifications) },
        announce = { firing ->
            banner = firing?.let { countdownText(Instant.now(), it.at, ZoneId.systemDefault()) }
        },
    )

    SmenaTheme(state.settings.theme) {
        Box(Modifier.fillMaxSize().background(LocalPaper.current.bg)) {
            key(route) {
                holder.SaveableStateProvider(route) {
                    Appear(instant) {
                        Screen(route, state, actions)
                    }
                }
            }
            Banner(banner)
        }
    }
}

@Composable
private fun Appear(instant: Boolean, content: @Composable () -> Unit) {
    val shown = remember { Animatable(if (instant) 1f else 0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(180)) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }) { content() }
}

@Composable
private fun Screen(route: String, state: AlarmState, actions: Actions) {
    val name = route.substringBefore(':')
    val argument = route.substringAfter(':', "")
    when (name) {
        "shifts" -> ShiftsScreen(state, actions)
        "graph" -> GraphScreen(state, actions)
        "calendar" -> CalendarScreen(state, actions, runCatching { LocalDate.parse(argument) }.getOrNull())
        // «alarm:7» открывает существующий, «alarm:new» новый.
        "alarm" -> AlarmScreen(state, actions, argument.toIntOrNull())
        // «settings:fix»: показать, где исправить то, что мешает сигналу.
        "settings" -> SettingsScreen(state, actions, fix = argument == "fix")
        else -> HomeScreen(state, actions)
    }
}
