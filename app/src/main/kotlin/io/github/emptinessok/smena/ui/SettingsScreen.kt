package io.github.emptinessok.smena.ui

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import io.github.emptinessok.smena.alarm.SoundLibrary
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.MAX_SNOOZES
import io.github.emptinessok.smena.core.Repeat
import io.github.emptinessok.smena.core.Settings
import io.github.emptinessok.smena.core.ThemeMode
import io.github.emptinessok.smena.core.gentleText
import io.github.emptinessok.smena.core.lossText
import io.github.emptinessok.smena.core.nextFiring
import io.github.emptinessok.smena.core.rungText
import io.github.emptinessok.smena.data.Store
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay

private const val TEST_NAME = "Проверка"

/** [fix]: сюда привело предупреждение, поэтому показываем строку, где исправить то, что мешает. */
@Composable
fun SettingsScreen(state: AlarmState, actions: Actions, fix: Boolean) {
    val context = LocalContext.current
    val settings = state.settings
    val paper = LocalPaper.current
    val reliability = rememberReliability()
    val blinking = if (fix) reliability.trouble else null
    var choosingSound by rememberSaveable { mutableStateOf(false) }
    var choosingGentle by rememberSaveable { mutableStateOf(false) }

    fun save(change: (Settings) -> Settings) {
        val result = actions.update { it.copy(settings = change(it.settings)) }
        SoundLibrary.dropUnused(context, result.usedSounds())
    }

    Page(
        title = "Настройки",
        onBack = actions.back,
        overlay = {
            SoundSheet(
                choosingSound,
                state,
                actions,
                selected = settings.shiftSound,
                volume = settings.shiftVolume,
                onChoose = { sound -> save { it.copy(shiftSound = sound) } },
            ) { choosingSound = false }
            GentleSheet(
                choosingGentle,
                state,
                actions,
                settings.shiftGentle,
                volume = settings.shiftVolume,
                time = null,
                onChange = { gentle -> save { it.copy(shiftGentle = gentle) } },
            ) { choosingGentle = false }
        },
    ) {
        Section("Проверка")
        SolidButton("Позвонить через минуту") {
            val at = LocalDateTime.now().plusSeconds(60).truncatedTo(ChronoUnit.SECONDS)
            val saved = actions.update { current ->
                // Прошлая проверка больше не нужна. Мелодия и громкость те же, что достались бы новому будильнику.
                val cleared = current.copy(alarms = current.alarms.filterNot { it.temporary })
                cleared.withAlarm(
                    cleared.newAlarm(at.toLocalTime()).copy(
                        name = TEST_NAME,
                        repeat = Repeat.ONCE,
                        days = emptySet(),
                        dates = setOf(at.toLocalDate()),
                        temporary = true,
                    ),
                )
            }
            actions.announce(saved.alarms.lastOrNull()?.nextFiring(Instant.now(), ZoneId.systemDefault()))
        }
        Label(
            "Нажмите, заблокируйте телефон и положите на стол. Так видно, что сигнал проходит на вашем устройстве.",
            Modifier.padding(top = 10.dp),
            size = 15.sp,
            color = paper.soft,
        )

        // Каждый звонок меняет состояние, вместе с ним перечитываем и счёт. Ещё не звонил: и показывать нечего.
        val history = remember(state) { Store.history(context) }
        if (history.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Label("Прозвенело за месяц", size = 18.sp, weight = FontWeight.SemiBold)
                    Label(lossText(history), size = 14.sp, color = paper.soft)
                }
                Label(rungText(history), size = 20.sp, weight = FontWeight.Bold)
            }
        }

        // Эта строка нужна, только когда мешает.
        if (reliability.silenced) {
            Check(
                "«Не беспокоить» глушит будильник",
                "Выключите этот режим или разрешите в нём будильники",
                ok = false, action = "Открыть", blink = blinking == Trouble.SILENCED,
            ) {
                SystemScreens.doNotDisturb(context)
            }
        }
        Check(
            "Уведомления",
            "Без них сигнал не покажется на экране",
            reliability.notifications && reliability.ringNotification,
            blink = blinking == Trouble.NOTIFICATIONS,
        ) { SystemScreens.notifications(context) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Check("Экран поверх блокировки", "Чтобы сигнал открывался сам", reliability.fullScreen, blink = blinking == Trouble.FULL_SCREEN) {
                SystemScreens.fullScreen(context)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Check("Точное время", "Без разрешения сигнал может опоздать", reliability.exactAlarms, blink = blinking == Trouble.EXACT_ALARMS) {
                SystemScreens.exactAlarms(context)
            }
        }
        if (reliability.restricted) {
            Check(
                "Работа в фоне запрещена",
                "Разрешите её в разделе «Батарея», иначе после перезагрузки будильник может не прозвенеть",
                ok = false, action = "Открыть", blink = blinking == Trouble.RESTRICTED,
            ) { SystemScreens.details(context) }
        } else {
            Check(
                "Без экономии батареи",
                if (strictBrand == null) "Обычно не обязательно" else "Чтобы телефон не остановил будильник ночью",
                reliability.unrestrictedBattery,
            ) { SystemScreens.battery(context) }
        }
        // Включено ли это уже, узнать нельзя, поэтому галочки здесь не бывает.
        if (strictBrand == "Samsung") {
            Check("Не усыплять Wakke", "Samsung усыпляет приложения, которые давно не открывали. Добавьте Wakke в список", ok = false, action = "Открыть") {
                SystemScreens.autostart(context)
            }
        } else if (strictBrand != null) {
            Check("Автозапуск", "Без него $strictBrand может не дать будильнику прозвенеть. Включите Wakke в списке", ok = false, action = "Открыть") {
                SystemScreens.autostart(context)
            }
        }

        // Графика нет: эти настройки только мешали бы.
        if (state.plan != null) {
            Section("Будильник по сменам")
            ValueRow("Мелодия", rememberSoundTitle(settings.shiftSound), height = 60.dp, FontWeight.SemiBold) { choosingSound = true }
            ValueRow("Мягкий подъём", gentleText(settings.shiftGentle.minutes), height = 60.dp, FontWeight.SemiBold) { choosingGentle = true }
            Label("Громкость", Modifier.padding(top = 14.dp, bottom = 10.dp), size = 17.sp, weight = FontWeight.SemiBold)
            key(choosingSound, choosingGentle) {
                VolumePicker(settings.shiftSound, settings.shiftVolume) { value -> save { it.copy(shiftVolume = value) } }
            }
        }

        Section("Отложить на")
        Segmented(listOf(5 to "5 минут", 10 to "10 минут", 15 to "15 минут"), settings.snoozeMinutes) { value ->
            save { it.copy(snoozeMinutes = value) }
        }

        Section("Сколько звонить без ответа")
        Segmented(listOf(1 to "1 минуту", 5 to "5 минут", 10 to "10 минут"), settings.ringMinutes) { value ->
            save { it.copy(ringMinutes = value) }
        }
        Label(
            "Потом будильник отложится сам. После $MAX_SNOOZES повторов замолчит и пришлёт уведомление.",
            Modifier.padding(top = 10.dp),
            size = 14.sp,
            color = paper.soft,
        )

        Section("Нарастание громкости")
        Segmented(listOf(0 to "Нет", 15 to "15 сек", 30 to "30 сек", 60 to "1 мин"), settings.rampSeconds) { value ->
            save { it.copy(rampSeconds = value) }
        }
        Label(
            "Сама громкость, как и мелодия, у каждого будильника своя: откройте его и выберите. " +
                "С\u00A0мягким подъёмом нарастания нет: после тихой музыки звонит сразу на своей громкости.",
            Modifier.padding(top = 10.dp),
            size = 14.sp,
            color = paper.soft,
        )

        Row(Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Вибрация", Modifier.weight(1f), size = 20.sp, weight = FontWeight.Bold)
            Toggle(settings.vibrate, { value -> save { it.copy(vibrate = value) } }, description = "Вибрация")
        }

        Section("Тема")
        Segmented(
            listOf(ThemeMode.SYSTEM to "Как в телефоне", ThemeMode.LIGHT to "Светлая", ThemeMode.DARK to "Тёмная"),
            settings.theme,
        ) { value -> save { it.copy(theme = value) } }

        SolidButton(
            "Отправить отзыв",
            Modifier.padding(vertical = 24.dp),
            background = paper.faint,
            content = paper.ink,
            icon = Icons.BUG,
        ) { SystemScreens.feedback(context) }
    }
}

/** [blink]: исправлять нужно здесь. */
@Composable
private fun Check(
    title: String,
    hint: String,
    ok: Boolean,
    action: String = "Включить",
    blink: Boolean = false,
    fix: () -> Unit,
) {
    val paper = LocalPaper.current
    Row(Modifier.fillMaxWidth().padding(top = 18.dp).blinkFrame(blink), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Label(title, size = 18.sp, weight = FontWeight.SemiBold)
            Label(hint, size = 14.sp, color = paper.soft)
        }
        if (ok) {
            LineIcon(Icons.CHECK, paper.ink, Modifier.padding(horizontal = 16.dp), size = 24.dp, stroke = 2.4f)
        } else {
            TextLink(action, color = paper.ink, onClick = fix)
        }
    }
}

/** Рамка вокруг строки мигает дважды. */
@Composable
private fun Modifier.blinkFrame(on: Boolean): Modifier {
    val color = LocalPaper.current.day
    val gap = with(LocalDensity.current) { 8.dp.toPx() }
    val view = remember { BringIntoViewRequester() }
    var frame by remember { mutableStateOf(Rect.Zero) }
    var lit by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (on && lit) 1f else 0f, tween(300), label = "frame")
    LaunchedEffect(on) {
        if (!on) return@LaunchedEffect
        // Сначала появится сам экран, потом строка: на маленьком телефоне она бывает ниже его края.
        delay(300)
        view.bringIntoView(frame.inflate(gap))
        repeat(2) {
            lit = true
            delay(300)
            lit = false
            delay(300)
        }
    }
    return this
        .bringIntoViewRequester(view)
        .onSizeChanged { frame = it.toSize().toRect().inflate(gap) }
        .drawBehind { drawRoundRect(color, frame.topLeft, frame.size, CornerRadius(12.dp.toPx()), Stroke(2.dp.toPx()), alpha) }
}
