package io.github.emptinessok.smena.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.core.Alarm
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.Firing
import io.github.emptinessok.smena.core.FiringKind
import io.github.emptinessok.smena.core.Repeat
import io.github.emptinessok.smena.core.Season
import io.github.emptinessok.smena.core.Sky
import io.github.emptinessok.smena.core.SkyColors
import io.github.emptinessok.smena.core.WEEKDAYS_SHORT
import io.github.emptinessok.smena.core.countdownText
import io.github.emptinessok.smena.core.describeRepeat
import io.github.emptinessok.smena.core.hhmm
import io.github.emptinessok.smena.core.mainHeadline
import io.github.emptinessok.smena.core.nextFiring
import io.github.emptinessok.smena.core.switchedOn
import io.github.emptinessok.smena.core.weekdaysText
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/**
 * Главный экран: небо по часам, крупное время ближайшего звонка (любого, в том числе по сменам)
 * и список обычных будильников на «земле».
 */
@Composable
fun HomeScreen(state: AlarmState, actions: Actions) {
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val local = now.atZone(zone)
    val minute = local.hour * 60 + local.minute
    val sky = Sky.colors(minute, LocalPaper.current.dark)
    val ink = Color(sky.ink)
    val firing = state.nextFiring(now, zone)
    val alarms = state.alarms.sortedWith(compareBy<Alarm> { it.time }.thenBy { it.id })
    val list = rememberLazyListState()

    fun switch(alarm: Alarm, on: Boolean) {
        val saved = actions.update { current ->
            val latest = current.alarms.firstOrNull { it.id == alarm.id }
            when {
                latest == null -> current
                on -> current.withAlarm(latest.switchedOn(Instant.now(), zone))
                else -> current.withAlarmOff(alarm.id)
            }
        }
        if (on) {
            val next = saved.alarms.firstOrNull { it.id == alarm.id }?.nextFiring(Instant.now(), zone)
            // Все отмеченные дни уже прошли: включать нечего, открываем выбор дат.
            if (next == null) actions.open("alarm:${alarm.id}") else actions.announce(next)
        }
    }

    SystemBars(darkTop = ink.luminance() < 0.5f, darkBottom = false)

    BoxWithConstraints(Modifier.fillMaxSize().background(Color(sky.ground))) {
        // Низкий экран: время поменьше, чтобы список не остался без места.
        val shrink = (maxHeight / 780.dp).coerceIn(0.72f, 1f)
        val width = min(maxWidth, 440.dp)
        Column(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
                item(key = "sky") {
                    // Под текстом остаётся полоса чистого неба: там зарево и путь солнца.
                    val glow = 72.dp * shrink
                    val noAlarms = state.plan == null && alarms.isEmpty() && firing == null
                    val season = Season.of(local.toLocalDate())
                    SkyHeader(minute, sky, glow, shrink, season, homePose(firing, noAlarms, local.hour, season)) {
                        SkyBar("Wakke", 17.sp, FontWeight.Bold, ink, actions)
                        Column(
                            Modifier
                                .padding(horizontal = 24.dp)
                                .padding(top = 14.dp * shrink, bottom = glow),
                        ) {
                            if (noAlarms) {
                                FirstOpening(ink)
                            } else {
                                NextRing(firing, now, zone, ink, width, shrink, actions)
                            }
                        }
                    }
                }
                items(alarms, key = { it.id }) { alarm ->
                    AlarmRow(
                        alarm = alarm,
                        next = firing != null && firing.kind == FiringKind.ALARM && firing.alarmId == alarm.id,
                        now = now,
                        onOpen = { actions.open("alarm:${alarm.id}") },
                        onToggle = { on -> switch(alarm, on) },
                    )
                }
                if (alarms.isEmpty() && state.plan != null) {
                    item(key = "empty") {
                        Label(
                            "Обычных будильников пока нет.",
                            Modifier.padding(24.dp).widthIn(max = 300.dp),
                            size = 17.sp,
                            color = GROUND_INK,
                            lineHeight = 24.sp,
                        )
                    }
                }
            }
            Column(Modifier.navigationBarsPadding().padding(top = 8.dp, bottom = 10.dp)) {
                Row(
                    Modifier
                        .padding(horizontal = 16.dp)
                        .fillMaxWidth()
                        .springClick({ actions.open("alarm:new") })
                        .heightIn(min = 60.dp)
                        .clip(CircleShape)
                        .background(ACCENT),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineIcon(Icons.PLUS, ON_ACCENT, size = 22.dp, stroke = 2.6f)
                    Label("Новый будильник", Modifier.padding(start = 10.dp), size = 18.sp, weight = FontWeight.Bold, color = ON_ACCENT, maxLines = 1)
                }
                Spacer(Modifier.height(10.dp))
                Tabs(Tab.ALARMS, actions.tab, compact = shrink < 0.9f)
            }
        }
        // Список уезжает под часы телефона: полоса цвета неба проявляется вместе с прокруткой.
        val fade = with(LocalDensity.current) { 32.dp.toPx() }
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .graphicsLayer {
                    alpha = if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / fade).coerceAtMost(1f)
                }
                .background(Color(sky.top)),
        )
    }
}

/** Самое первое открытие: ни обычных будильников, ни смен. */
@Composable
private fun FirstOpening(ink: Color) {
    Label(
        "Будильников пока нет",
        Modifier.padding(top = 8.dp).widthIn(max = 300.dp),
        size = 34.sp,
        weight = FontWeight.Bold,
        color = ink,
    )
    Label(
        "Заведите обычный кнопкой внизу. А если работаете по сменам, загляните на вкладку «Смены».",
        Modifier.padding(top = 12.dp, bottom = 24.dp).widthIn(max = 250.dp),
        size = 17.sp,
        color = ink,
        lineHeight = 24.sp,
    )
}

/** Ближайший звонок: чей, во сколько и сколько ждать. */
@Composable
private fun NextRing(
    firing: Firing?,
    now: Instant,
    zone: ZoneId,
    ink: Color,
    width: Dp,
    shrink: Float,
    actions: Actions,
) {
    val timeSize = with(LocalDensity.current) { (width * 0.232f * shrink).toSp() }
    Label(
        if (firing != null) mainHeadline(firing, now.atZone(zone).toLocalDate()) else "Всё выключено",
        size = 21.sp,
        weight = FontWeight.SemiBold,
        color = ink,
        maxLines = 2,
    )
    BigTime(firing?.time, lit = firing != null, timeSize, ink) {
        when (firing?.kind) {
            FiringKind.SHIFT -> actions.tab(Tab.SHIFTS)
            FiringKind.ALARM -> actions.open("alarm:${firing.alarmId}")
            else -> Unit
        }
    }
    Label(
        if (firing != null) countdownText(now, firing.at, zone) else "Не зазвонит, пока не включите",
        // Правее живёт капибара.
        Modifier.widthIn(max = min(250.dp, width - 134.dp)),
        size = 17.sp,
        color = ink,
        lineHeight = 23.sp,
    )
    if (firing?.kind == FiringKind.SNOOZE) {
        TextLink("Не звонить", Modifier.offset(x = (-12).dp), color = ink) {
            actions.update { it.withoutSnooze(firing.alarmId) }
        }
    }
    if (firing != null) Warning(ink, actions)
}

/** Небо над списком: градиент, звёзды, солнце или луна под текстом и капибара справа. */
@Composable
private fun SkyHeader(
    minute: Int,
    sky: SkyColors,
    glow: Dp,
    shrink: Float,
    season: Season,
    pose: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    val body = Sky.body(minute)
    Box {
        Column(
            Modifier.fillMaxWidth().clipToBounds().drawBehind {
                // Цвет текста подобран под верх и середину неба, поэтому зарево начинается только под текстом.
                drawSky(
                    sky, middle = 1f - glow.toPx() / size.height,
                    Triple(0.08f, 0.92f, 1.5f), Triple(0.29f, 0.955f, 2f), Triple(0.53f, 0.9f, 1.5f),
                    Triple(0.81f, 0.3f, 1.5f), Triple(0.955f, 0.42f, 2f),
                )
                // Солнце и луна идут за часами слева направо и садятся перед капибарой.
                val radius = glow.toPx() * 0.39f
                val from = 24.dp.toPx() + radius
                val to = size.width - 110.dp.toPx() * shrink - radius
                val center = Offset(from + (to - from) * body.progress, size.height - glow.toPx() * 0.55f * body.height)
                drawBody(body, sky, center, radius)
            },
            content = content,
        )
        Ground(season, sky, Modifier.align(Alignment.BottomStart))
        Capybara(
            pose,
            sky,
            Modifier.align(Alignment.BottomEnd).padding(end = 12.dp).offset(y = CAPYBARA_STEP).graphicsLayer {
                scaleX = shrink
                scaleY = shrink
                transformOrigin = TransformOrigin(1f, 1f)
            },
        )
    }
}

@Composable
private fun AlarmRow(
    alarm: Alarm,
    next: Boolean,
    now: Instant,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val ink = GROUND_INK
    // Крупный системный шрифт: название уходит под время, рядом ему не хватит места.
    val stacked = LocalDensity.current.fontScale > 1.15f
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Полоса слева отмечает будильник, который зазвонит следующим.
            Box(
                Modifier
                    .size(5.dp, 60.dp)
                    .clip(RoundedCornerShape(topEnd = 5.dp, bottomEnd = 5.dp))
                    .background(if (next) ACCENT else Color.Transparent),
            )
            Column(
                Modifier
                    .weight(1f)
                    .heightIn(min = 92.dp)
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onOpen)
                    .padding(start = 19.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                    .alpha(if (alarm.enabled) 1f else 0.66f),
                verticalArrangement = Arrangement.Center,
            ) {
                if (stacked) {
                    RowTime(alarm, ink)
                    if (alarm.name.isNotBlank()) RowName(alarm, ink)
                } else {
                    Row {
                        RowTime(alarm, ink, Modifier.alignByBaseline())
                        RowName(alarm, ink, Modifier.alignByBaseline().padding(start = 12.dp))
                    }
                }
                if (alarm.repeat == Repeat.WEEKLY) {
                    WeekRhythm(alarm.days, if (alarm.enabled) ACCENT else ink, ink)
                } else {
                    Label(describeRepeat(alarm, now, ZoneId.systemDefault()), size = 14.sp, color = ink, lineHeight = 20.sp)
                }
            }
            Toggle(
                checked = alarm.enabled,
                onChange = onToggle,
                description = "Будильник ${hhmm(alarm.time)}",
                off = ink.copy(alpha = 0.22f),
                offKnob = ink,
                width = 82.dp,
                height = 48.dp,
            )
            Spacer(Modifier.width(20.dp))
        }
        Box(Modifier.padding(start = 24.dp, end = 20.dp).fillMaxWidth().height(1.dp).background(ink.copy(alpha = 0.22f)))
    }
}

@Composable
private fun RowTime(alarm: Alarm, ink: Color, modifier: Modifier = Modifier) {
    Label(hhmm(alarm.time), modifier, size = 36.sp, weight = FontWeight.Light, family = Unbounded, color = ink, maxLines = 1)
}

@Composable
private fun RowName(alarm: Alarm, ink: Color, modifier: Modifier = Modifier) {
    Label(alarm.name, modifier, size = 15.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 1)
}

/** Неделя лентой в миниатюре: день со звонком столбиком, остальные точкой. */
@Composable
private fun WeekRhythm(days: Set<DayOfWeek>, mark: Color, ink: Color) {
    val words = weekdaysText(days)
    Row(Modifier.padding(top = 2.dp).clearAndSetSemantics { contentDescription = words }) {
        DayOfWeek.entries.forEach { day ->
            val on = day in days
            Column(Modifier.width(26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(18.dp), contentAlignment = Alignment.BottomCenter) {
                    if (on) {
                        Box(Modifier.size(8.dp, 16.dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(mark))
                    } else {
                        Box(Modifier.padding(bottom = 2.dp).size(4.dp).clip(CircleShape).background(ink.copy(alpha = 0.45f)))
                    }
                }
                Label(
                    WEEKDAYS_SHORT[day.value - 1],
                    size = 11.sp,
                    weight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) ink else ink.copy(alpha = 0.68f),
                    lineHeight = 14.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
