package io.github.emptinessok.smena.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.Cycle
import io.github.emptinessok.smena.core.Patterns
import io.github.emptinessok.smena.core.Shift
import io.github.emptinessok.smena.core.ShiftPlan
import io.github.emptinessok.smena.core.Sky
import io.github.emptinessok.smena.core.nextFiring
import io.github.emptinessok.smena.core.positionLabel
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private enum class Preset(val title: String) {
    TWO("2/2"), THREE("3/3"), FIVE("5/2"), NIGHTS("С ночными"), OWN("Свой")
}

private fun presetOf(days: List<Shift>): Preset = when (days) {
    Patterns.TWO_TWO -> Preset.TWO
    Patterns.THREE_THREE -> Preset.THREE
    Patterns.FIVE_TWO -> Preset.FIVE
    else -> {
        val work = days.takeWhile { it == Shift.DAY }.size
        if (work > 0 && days.drop(work).isNotEmpty() && days.drop(work).all { it == Shift.OFF }) Preset.OWN else Preset.NIGHTS
    }
}

/** Настройка графика: выбрать ритм, показать пальцем на сегодняшний день, задать время подъёма. */
@Composable
fun GraphScreen(state: AlarmState, actions: Actions) {
    val today = LocalDate.now()
    val plan = state.plan
    val initial = plan?.cycle?.days ?: Patterns.TWO_TWO

    var preset by rememberSaveable { mutableStateOf(presetOf(initial)) }
    var days by rememberSaveable { mutableStateOf(initial) }
    var position by rememberSaveable { mutableIntStateOf(plan?.cycle?.indexOn(today) ?: 0) }
    var work by rememberSaveable {
        mutableIntStateOf(if (presetOf(initial) == Preset.OWN) initial.count { it == Shift.DAY } else 4)
    }
    var off by rememberSaveable {
        mutableIntStateOf(if (presetOf(initial) == Preset.OWN) initial.count { it == Shift.OFF } else 2)
    }
    var dayTime by rememberSaveable { mutableStateOf(plan?.dayTime ?: LocalTime.of(6, 0)) }
    var nightTime by rememberSaveable { mutableStateOf(plan?.nightTime ?: LocalTime.of(17, 30)) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    val hasWork = days.any { it.isWork }

    fun apply(next: List<Shift>, at: Int) {
        days = next
        position = at.coerceIn(0, next.lastIndex)
    }

    fun choose(next: Preset) {
        preset = next
        when (next) {
            Preset.TWO -> apply(Patterns.TWO_TWO, 0)
            Preset.THREE -> apply(Patterns.THREE_THREE, 0)
            // Пятидневка почти всегда идёт по дням недели.
            Preset.FIVE -> apply(Patterns.FIVE_TWO, today.dayOfWeek.value - 1)
            Preset.NIGHTS -> apply(if (Shift.NIGHT in initial) initial else Patterns.DAY_NIGHT, 0)
            Preset.OWN -> apply(Patterns.workOff(work, off), 0)
        }
    }

    Page(
        title = "График смен",
        onBack = actions.back,
        bottom = {
            SolidButton(if (hasWork) "Сохранить график" else "Добавьте хотя бы одну смену", enabled = hasWork) {
                val cycle = Cycle.withTodayAt(days, today, position)
                val saved = actions.update { current ->
                    val base = current.plan?.withCycle(cycle) ?: ShiftPlan(cycle)
                    current.copy(plan = base.copy(dayTime = dayTime, nightTime = nightTime, enabled = true))
                }
                actions.announce(saved.plan?.nextFiring(Instant.now(), ZoneId.systemDefault()))
                actions.back()
            }
        },
        overlay = {
            TimeSheet(
                visible = editing != null,
                title = if (editing == "night") "Перед ночной сменой" else "Перед дневной сменой",
                initial = if (editing == "night") nightTime else dayTime,
                onDismiss = { editing = null },
            ) { picked ->
                if (editing == "night") nightTime = picked else dayTime = picked
                editing = null
            }
        },
    ) {
        PresetPicker(preset, ::choose)

        if (preset == Preset.OWN) {
            Stepper("Рабочих дней", work, 1..31) {
                work = it
                apply(Patterns.workOff(work, off), position)
            }
            Stepper("Выходных дней", off, 1..31) {
                off = it
                apply(Patterns.workOff(work, off), position)
            }
        }

        Section("Какой день цикла сегодня?")
        Label("Нажмите на него", color = LocalPaper.current.soft, modifier = Modifier.padding(bottom = 12.dp))
        CyclePicker(days, position) { position = it }

        if (preset == Preset.NIGHTS) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val more = days.size < Cycle.MAX_LENGTH
                listOf(Shift.DAY to "+ день", Shift.NIGHT to "+ ночь", Shift.OFF to "+ выходной").forEach { (shift, title) ->
                    SolidButton(
                        title,
                        Modifier.weight(1f),
                        enabled = more,
                        background = LocalPaper.current.faint,
                        content = LocalPaper.current.ink,
                        compact = true,
                    ) { apply(days + shift, position) }
                }
            }
            if (days.size > 1) TextLink("Убрать последний день") { apply(days.dropLast(1), position) }
        }

        Section("Во сколько будить")
        if (Shift.DAY in days) TimeRow("Перед дневной сменой", dayTime) { editing = "day" }
        if (Shift.NIGHT in days) TimeRow("Перед ночной сменой", nightTime) { editing = "night" }
        Box(Modifier.height(16.dp))
    }
}

@Composable
private fun PresetPicker(selected: Preset, onSelect: (Preset) -> Unit) {
    val paper = LocalPaper.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(listOf(Preset.TWO, Preset.THREE, Preset.FIVE), listOf(Preset.NIGHTS, Preset.OWN)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { preset ->
                    val on = preset == selected
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 60.dp)
                            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp, bottomStart = 10.dp, bottomEnd = 10.dp))
                            .background(if (on) paper.solid else paper.faint)
                            .selectable(selected = on, role = Role.RadioButton) { onSelect(preset) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Label(preset.title, size = 18.sp, weight = FontWeight.Bold, color = if (on) paper.onSolid else paper.ink)
                    }
                }
            }
        }
    }
}

/** Весь цикл силуэтом: нажатие выбирает сегодняшний день. */
@Composable
private fun CyclePicker(days: List<Shift>, position: Int, onPick: (Int) -> Unit) {
    val paper = LocalPaper.current
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (position - 2).coerceAtLeast(0))
    LaunchedEffect(days) { list.animateScrollToItem((position - 2).coerceAtLeast(0)) }
    // Подписи растут вместе с системным шрифтом, поэтому и колонки шире.
    val column = 68.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    LazyRow(state = list, modifier = Modifier.fillMaxWidth()) {
        items(days.size) { index ->
            val shift = days[index]
            val today = index == position
            val label = positionLabel(days, index)
            // Арка «сегодня» закрашена, как выбранный график: в светлой теме тёмная, в тёмной
            // светлая. Поэтому смена внутри берёт цвета другой темы, иначе они сольются.
            val colors = when {
                !today -> paper
                paper.dark -> LightPaper
                else -> DarkPaper
            }
            Column(
                Modifier
                    .width(column)
                    .selectable(selected = today, role = Role.RadioButton) { onPick(index) }
                    .semantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp)
                        .clip(RoundedCornerShape(topStartPercent = 50, topEndPercent = 50))
                        .background(if (today) paper.solid else Color.Transparent)
                        .padding(top = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Label(
                        if (today) "сегодня" else "",
                        size = 13.sp,
                        weight = FontWeight.Bold,
                        color = paper.onSolid,
                    )
                    Canvas(Modifier.padding(top = 6.dp).size(40.dp, 112.dp)) {
                        if (shift.isWork) {
                            drawPath(archPath(0f, 0f, size.width, size.height), if (shift == Shift.DAY) colors.day else colors.night)
                            val mark = Color(Sky.MOON)
                            val center = Offset(size.width / 2, 22.dp.toPx())
                            if (shift == Shift.DAY) drawCircle(mark, 11.dp.toPx(), center) else drawCrescent(center, 11.dp.toPx(), mark)
                        } else {
                            drawCircle(
                                if (today) paper.onSolid else paper.soft,
                                5.dp.toPx(),
                                Offset(size.width / 2, size.height - 20.dp.toPx()),
                            )
                        }
                    }
                }
                Label(
                    label.replace(' ', '\n'),
                    Modifier.padding(top = 4.dp).heightIn(min = 36.dp),
                    size = 13.sp,
                    weight = if (today) FontWeight.Bold else FontWeight.Medium,
                    color = if (today) paper.ink else paper.soft,
                    align = TextAlign.Center,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}
