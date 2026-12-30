package io.github.emptinessok.smena.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.alarm.SoundLibrary
import io.github.emptinessok.smena.core.Alarm
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.Gentle
import io.github.emptinessok.smena.core.Repeat
import io.github.emptinessok.smena.core.Shift
import io.github.emptinessok.smena.core.WEEKDAYS
import io.github.emptinessok.smena.core.WEEKDAYS_SHORT
import io.github.emptinessok.smena.core.countdownText
import io.github.emptinessok.smena.core.fullDay
import io.github.emptinessok.smena.core.gentleText
import io.github.emptinessok.smena.core.nextDate
import io.github.emptinessok.smena.core.nextFiring
import io.github.emptinessok.smena.core.plural
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Редактор обычного будильника. [id] null: новый. */
@Composable
fun AlarmScreen(state: AlarmState, actions: Actions, id: Int?) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val paper = LocalPaper.current
    val now = rememberNow()
    val today = remember(now, zone) { now.atZone(zone).toLocalDate() }
    val existing = id?.let { wanted -> state.alarms.firstOrNull { it.id == wanted } }
    val fresh = remember { state.newAlarm(now.atZone(zone).toLocalTime()) }
    val base = existing ?: fresh
    val saved = base.dates.filter { base.repeat == Repeat.DATES && !it.isBefore(today) }

    // Всё, что человек успел поменять, живёт здесь, пока экран открыт; сохраняется кнопкой.
    var name by rememberSaveable { mutableStateOf(base.name) }
    var time by rememberSaveable { mutableStateOf(base.time.truncatedTo(ChronoUnit.MINUTES)) }
    var repeat by rememberSaveable { mutableStateOf(base.repeat) }
    var days by rememberSaveable { mutableStateOf(base.days.ifEmpty { fresh.days }) }
    var picked by rememberSaveable { mutableStateOf(saved.toSet()) }
    var month by rememberSaveable { mutableStateOf(YearMonth.from(saved.minOrNull() ?: today)) }
    var sound by rememberSaveable { mutableStateOf(base.sound) }
    var volume by rememberSaveable { mutableIntStateOf(base.volume) }
    var chosenGentle by rememberSaveable { mutableStateOf(base.gentle) }
    val gentle = chosenGentle ?: Gentle()
    var choosingSound by rememberSaveable { mutableStateOf(false) }
    var choosingGentle by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    val draft = Alarm(
        id = existing?.id ?: state.nextAlarmId(),
        name = name.trim(),
        time = time,
        repeat = repeat,
        days = if (repeat == Repeat.WEEKLY) days else emptySet(),
        dates = when (repeat) {
            Repeat.DATES -> picked
            Repeat.ONCE -> setOf(nextDate(time, now, zone))
            Repeat.WEEKLY -> emptySet()
        },
        sound = sound,
        volume = volume,
        gentle = chosenGentle,
        // Отменили сегодняшний под музыку и поменяли что-то ещё: он не вернётся. Поменяли время: зазвонит.
        skipped = base.skipped.takeIf { time == base.time && repeat == base.repeat },
    )
    val first = draft.nextFiring(now, zone)

    fun save() {
        val moment = Instant.now()
        val alarm = if (repeat == Repeat.ONCE) draft.copy(dates = setOf(nextDate(time, moment, zone))) else draft
        val result = actions.update { it.withAlarm(alarm) }
        SoundLibrary.dropUnused(context, result.usedSounds())
        actions.announce(result.alarms.firstOrNull { it.id == alarm.id }?.nextFiring(moment, zone))
        actions.back()
    }

    fun remove() {
        val result = actions.update { it.withoutAlarm(draft.id) }
        SoundLibrary.dropUnused(context, result.usedSounds())
        actions.back()
    }

    // На низком экране удаление уходит в самый низ настроек, чтобы им осталось место.
    val low = LocalConfiguration.current.screenHeightDp < 700
    val delete: @Composable () -> Unit = {
        if (existing != null) {
            TextLink(if (confirmDelete) "Точно удалить?" else "Удалить будильник") {
                if (confirmDelete) remove() else confirmDelete = true
            }
        }
    }

    Page(
        title = if (existing == null) "Новый будильник" else "Будильник",
        onBack = actions.back,
        overlay = {
            SoundSheet(choosingSound, state, actions, sound, volume, onChoose = { sound = it }) { choosingSound = false }
            GentleSheet(choosingGentle, state, actions, gentle, volume, time, onChange = { chosenGentle = it }) { choosingGentle = false }
        },
        bottom = {
            SolidButton(
                when {
                    first != null -> "Сохранить"
                    repeat == Repeat.WEEKLY -> "Выберите хотя бы один день"
                    today in picked -> "Сегодня это время уже прошло"
                    else -> "Отметьте хотя бы один день"
                },
                enabled = first != null,
            ) { save() }
            if (!low) delete()
        },
    ) {
        TimeWheel(time) { time = it }
        Label(
            // Пустая строка держит место, чтобы экран не прыгал.
            if (first != null) countdownText(now, first.at, zone) else "",
            Modifier.fillMaxWidth().padding(top = 8.dp),
            color = paper.soft,
            align = TextAlign.Center,
        )

        Section("Повтор")
        Segmented(
            listOf(Repeat.ONCE to "Один раз", Repeat.WEEKLY to "По дням", Repeat.DATES to "По датам"),
            repeat,
        ) { repeat = it }

        when (repeat) {
            Repeat.ONCE -> Unit
            Repeat.WEEKLY -> WeekdayChips(days) { day -> days = if (day in days) days - day else days + day }
            Repeat.DATES -> {
                Box(Modifier.height(8.dp))
                MonthView(month, { month = it }) { date ->
                    PickCell(
                        date = date,
                        shift = state.plan?.shiftOn(date),
                        selected = date in picked,
                        enabled = !date.isBefore(today),
                    ) { picked = if (date in picked) picked - date else picked + date }
                }
                if (state.plan != null) {
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        listOf(Shift.DAY to "дневная смена", Shift.NIGHT to "ночная смена").forEach { (shift, words) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ShiftMark(shift, paper.soft, size = 12.dp)
                                Label(words, Modifier.padding(start = 6.dp), size = 14.sp, color = paper.soft)
                            }
                        }
                    }
                }
                if (picked.isNotEmpty()) TextLink("Снять все отметки") { picked = emptySet() }
            }
        }

        Box(Modifier.height(8.dp))
        NameRow(name) { name = it.take(40) }
        Divider()
        ValueRow("Мелодия", rememberSoundTitle(sound), height = 64.dp, FontWeight.Bold) {
            // Клавиатура от названия закрыла бы шторку.
            focus.clearFocus()
            choosingSound = true
        }
        ValueRow("Мягкий подъём", gentleText(gentle.minutes), height = 64.dp, FontWeight.Bold) {
            focus.clearFocus()
            choosingGentle = true
        }

        Section("Громкость")
        // Открыли мелодии: проба громкости замолкает, иначе звучали бы обе.
        key(choosingSound, choosingGentle) { VolumePicker(sound, volume) { volume = it } }
        // После тихой музыки нарастать незачем.
        val seconds = if (gentle.minutes > 0) 0 else state.settings.rampSeconds
        val start = if (seconds > 0) {
            "Начнёт тихо и за $seconds ${plural(seconds.toLong(), "секунду", "секунды", "секунд")} дойдёт до этой громкости."
        } else {
            "Зазвонит сразу на этой громкости. В наушниках и во время разговора начнёт тихо."
        }
        Label(
            "$start Громкость самого телефона влияет только в наушниках.",
            Modifier.padding(top = 10.dp, bottom = 24.dp),
            size = 14.sp,
            color = paper.soft,
        )
        if (low) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { delete() }
    }
}

@Composable
private fun NameRow(name: String, onChange: (String) -> Unit) {
    val paper = LocalPaper.current
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("Название", Modifier.padding(end = 16.dp), size = 17.sp, weight = FontWeight.Bold)
        BasicTextField(
            value = name,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(
                color = paper.soft,
                fontFamily = Golos,
                fontWeight = FontWeight.Medium,
                fontSize = 17.sp,
                textAlign = TextAlign.End,
            ),
            cursorBrush = SolidColor(ACCENT),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                autoCorrectEnabled = false, // иначе по Enter клавиатура меняет название по-своему: «Gym» на «By»
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "Название будильника" },
            decorationBox = { field ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                    if (name.isEmpty()) {
                        Label("Без названия", size = 17.sp, color = paper.soft.copy(alpha = 0.6f), align = TextAlign.End)
                    }
                    field()
                }
            },
        )
    }
}

/** Семь кружков: пн вт ср чт пт сб вс. Закрашенный день звонит. */
@Composable
private fun WeekdayChips(days: Set<DayOfWeek>, onToggle: (DayOfWeek) -> Unit) {
    val paper = LocalPaper.current
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        DayOfWeek.entries.forEach { day ->
            val on = day in days
            val full = WEEKDAYS[day.value - 1].lowercase()
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .widthIn(max = 56.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(CircleShape)
                        .background(if (on) ACCENT else paper.faint)
                        .toggleable(value = on, role = Role.Checkbox) { onToggle(day) }
                        .semantics { contentDescription = full },
                    contentAlignment = Alignment.Center,
                ) {
                    Label(
                        WEEKDAYS_SHORT[day.value - 1],
                        size = 14.sp,
                        weight = FontWeight.Bold,
                        color = if (on) ON_ACCENT else paper.ink,
                        align = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun PickCell(
    date: LocalDate,
    shift: Shift?,
    selected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val paper = LocalPaper.current
    val content = when {
        selected -> ON_ACCENT
        !enabled -> paper.soft.copy(alpha = 0.4f)
        else -> paper.ink
    }
    Column(
        Modifier
            .widthIn(max = 48.dp)
            .fillMaxSize()
            .clip(ArchCell)
            .background(if (selected) ACCENT else Color.Transparent)
            .toggleable(value = selected, enabled = enabled, role = Role.Checkbox) { onToggle() }
            .semantics { contentDescription = fullDay(date) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Label(
            "${date.dayOfMonth}",
            size = 18.sp,
            weight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = content,
            align = TextAlign.Center,
        )
        if (shift != null && shift.isWork) {
            ShiftMark(shift, content, Modifier.padding(top = 4.dp), size = 10.dp)
        } else {
            Box(Modifier.padding(top = 4.dp).height(10.dp))
        }
    }
}
