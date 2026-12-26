package io.github.emptinessok.smena.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.DayChange
import io.github.emptinessok.smena.core.DayInfo
import io.github.emptinessok.smena.core.Shift
import io.github.emptinessok.smena.core.dayMonth
import io.github.emptinessok.smena.core.dayText
import io.github.emptinessok.smena.core.fullDay
import io.github.emptinessok.smena.core.hhmm
import io.github.emptinessok.smena.core.shiftFiring
import io.github.emptinessok.smena.core.plural
import io.github.emptinessok.smena.core.shiftName
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** Календарь на месяц: рабочие дни арками, любой день можно поменять, цикл при этом не сбивается. */
@Composable
fun CalendarScreen(state: AlarmState, actions: Actions, initialDay: LocalDate?) {
    val today = LocalDate.now()
    val plan = state.plan
    // Колбэки шторки могут жить дольше одного кадра: состояние берём всегда свежее.
    val latest by rememberUpdatedState(state)

    var month by rememberSaveable { mutableStateOf(YearMonth.from(initialDay ?: today)) }
    var opened by rememberSaveable { mutableStateOf(initialDay?.takeIf { plan != null }) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var picked by rememberSaveable { mutableStateOf(emptySet<LocalDate>()) }
    var editingTime by rememberSaveable { mutableStateOf(false) }
    /** Что-то поменяли в открытом дне: после закрытия скажем, когда теперь зазвонит. */
    var dirty by rememberSaveable { mutableStateOf(false) }
    // Последний открытый день держим, пока шторка уезжает вниз.
    val shownDay = remember { arrayOfNulls<LocalDate>(1) }

    fun announce(saved: AlarmState) {
        actions.announce(saved.shiftFiring(Instant.now(), ZoneId.systemDefault()))
    }

    fun change(date: LocalDate, change: DayChange?) {
        actions.update { current -> current.copy(plan = current.plan?.withChange(date, change)) }
        dirty = true
    }

    fun close() {
        opened = null
        if (dirty) announce(latest)
        dirty = false
    }

    fun applyToPicked(shift: Shift?) {
        val saved = actions.update { current ->
            var next = current.plan
            picked.forEach { date -> next = next?.withChange(date, shift?.let { DayChange(it) }) }
            current.copy(plan = next)
        }
        announce(saved)
        picking = false
        picked = emptySet()
    }

    Page(
        title = "Календарь",
        onBack = actions.back,
        bottom = {
            if (plan == null) {
                SolidButton("Настроить график") { actions.open("graph") }
            } else if (picking) {
                Label(
                    if (picked.isEmpty()) "Отметьте дни в календаре"
                    else "Выбрано: ${picked.size} ${plural(picked.size.toLong(), "день", "дня", "дней")}",
                    Modifier.padding(bottom = 10.dp),
                    size = 17.sp,
                    weight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Выходные" to Shift.OFF, "Дневные" to Shift.DAY, "Ночные" to Shift.NIGHT, "По графику" to null)
                        .forEach { (title, shift) ->
                            SolidButton(title, Modifier.weight(1f), enabled = picked.isNotEmpty(), compact = true) {
                                applyToPicked(shift)
                            }
                        }
                }
                TextLink("Отмена") {
                    picking = false
                    picked = emptySet()
                }
            } else {
                SolidButton("Отметить несколько дней") { picking = true }
                Label(
                    "Для отпуска и подмен",
                    Modifier.padding(top = 6.dp),
                    size = 14.sp,
                    color = LocalPaper.current.soft,
                )
            }
        },
        overlay = {
            if (opened != null) shownDay[0] = opened
            val info = shownDay[0]?.let { plan?.day(it) }
            Sheet(visible = opened != null && info != null && !editingTime, onDismiss = ::close) {
                if (info != null) {
                    DaySheet(
                        info = info,
                        onShift = { shift -> change(info.date, DayChange(shift)) },
                        onTime = { editingTime = true },
                        onReset = { change(info.date, null) },
                        onDone = ::close,
                    )
                }
            }
            TimeSheet(
                visible = opened != null && info != null && editingTime,
                title = info?.let { "Подъём ${dayMonth(it.date)}" }.orEmpty(),
                initial = info?.time ?: LocalTime.of(6, 0),
                onDismiss = { editingTime = false },
            ) { time ->
                if (info != null) {
                    // Обычное время графика не запоминаем как особенное.
                    val own = time.takeIf { it != plan?.usualTime(info.shift) }
                    change(info.date, DayChange(info.shift, own))
                }
                editingTime = false
            }
        },
    ) {
        MonthView(month, { month = it }) { date ->
            val info = plan?.day(date)
            val extra = state.alarms.any { it.enabled && date in it.dates }
            DayCell(
                date = date,
                info = info,
                extra = extra,
                today = date == today,
                past = date.isBefore(today),
                selected = picking && date in picked,
                enabled = plan != null,
            ) {
                if (picking) {
                    picked = if (date in picked) picked - date else picked + date
                } else {
                    opened = date
                }
            }
        }
        Legend()
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    info: DayInfo?,
    extra: Boolean,
    today: Boolean,
    past: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val paper = LocalPaper.current
    val shift = info?.shift ?: Shift.OFF
    val background = when {
        selected -> paper.solid
        shift == Shift.DAY -> paper.day
        shift == Shift.NIGHT -> paper.night
        info?.changed == true -> paper.faint
        else -> Color.Transparent
    }
    val content = when {
        selected -> paper.onSolid
        // Прошедшие смены приглушены, и на бледной арке читается только обычный цвет текста.
        past || !shift.isWork -> paper.ink
        shift == Shift.DAY -> ON_ACCENT
        else -> paper.nightMark
    }
    val description = buildString {
        append(info?.let(::dayText) ?: fullDay(date))
        if (info?.changed == true) append(", изменено")
        if (extra) append(", есть будильник по дате")
    }
    Box(
        Modifier
            .fillMaxSize()
            .clip(ArchCell)
            .background(background.copy(alpha = if (past && background != Color.Transparent) 0.45f else background.alpha))
            .selectable(selected = selected, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (info?.changed == true) hatch(content.copy(alpha = 0.3f))
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(if (today) paper.solid else Color.Transparent),
                contentAlignment = Alignment.Center,
            ) {
                Label(
                    "${date.dayOfMonth}",
                    size = 17.sp,
                    weight = if (shift.isWork || today) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        today -> paper.onSolid
                        past && !shift.isWork -> paper.soft.copy(alpha = 0.6f)
                        else -> content
                    },
                    align = TextAlign.Center,
                )
            }
            Canvas(Modifier.padding(top = 2.dp).size(14.dp)) {
                val center = Offset(size.width / 2, size.height / 2)
                when {
                    shift == Shift.DAY -> drawCircle(content, 4.5.dp.toPx(), center)
                    shift == Shift.NIGHT -> drawCrescent(center, 6.dp.toPx(), content)
                    info?.sleepOff == true -> drawArc(
                        paper.soft, 180f, 180f, useCenter = true,
                        topLeft = Offset(center.x - 8.dp.toPx(), center.y - 4.dp.toPx()),
                        size = Size(16.dp.toPx(), 12.dp.toPx()),
                    )
                }
            }
        }
        if (extra) {
            Canvas(Modifier.fillMaxSize()) {
                // Ободок: белая точка на оранжевой клетке иначе почти не видна.
                val center = Offset(size.width - 9.dp.toPx(), 9.dp.toPx())
                drawCircle(if (selected) paper.solid else paper.onSolid, 6.dp.toPx(), center)
                drawCircle(if (selected) paper.onSolid else paper.solid, 4.dp.toPx(), center)
            }
        }
    }
}

/** Штриховка «изменено вручную». */
private fun DrawScope.hatch(color: Color) {
    val step = 9.dp.toPx()
    var x = step
    while (x < size.width + size.height) {
        drawLine(color, Offset(x, 0f), Offset(x - size.height, size.height), 2.dp.toPx())
        x += step
    }
}

@Composable
private fun Legend() {
    val paper = LocalPaper.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            listOf("дневная смена" to paper.day, "ночная смена" to paper.night),
            listOf("будильник по дате" to paper.solid, "штриховка: изменено" to paper.soft),
        ).forEach { row ->
            Row {
                row.forEach { (title, color) ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
                        Label(title, Modifier.padding(start = 8.dp), size = 14.sp, color = paper.soft)
                    }
                }
            }
        }
    }
}

@Composable
private fun DaySheet(
    info: DayInfo,
    onShift: (Shift) -> Unit,
    onTime: () -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
) {
    Label(fullDay(info.date), size = 22.sp, weight = FontWeight.Bold)
    Label(
        when {
            info.time != null -> "${shiftName(info.shift)}, подъём в ${hhmm(info.time!!)}"
            info.sleepOff -> "Отсыпной после ночи"
            else -> "Выходной, будильник молчит"
        } + if (info.changed) ". Изменено вручную" else "",
        Modifier.padding(top = 4.dp, bottom = 16.dp),
        color = LocalPaper.current.soft,
    )
    Segmented(listOf(Shift.DAY to "Днём", Shift.NIGHT to "В ночь", Shift.OFF to "Выходной"), info.shift, onSelect = onShift)
    info.time?.let { time ->
        TimeRow("Подъём в этот день", time, onTime)
    }
    if (info.changed) TextLink("Вернуть по графику", onClick = onReset)
    SolidButton("Готово", Modifier.padding(top = 12.dp), onClick = onDone)
}
