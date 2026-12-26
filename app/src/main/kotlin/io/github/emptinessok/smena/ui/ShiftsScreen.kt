package io.github.emptinessok.smena.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.R
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.DayInfo
import io.github.emptinessok.smena.core.Season
import io.github.emptinessok.smena.core.Shift
import io.github.emptinessok.smena.core.Sky
import io.github.emptinessok.smena.core.SkyColors
import io.github.emptinessok.smena.core.WEEKDAYS_SHORT
import io.github.emptinessok.smena.core.countdownText
import io.github.emptinessok.smena.core.describeCycle
import io.github.emptinessok.smena.core.dayText
import io.github.emptinessok.smena.core.headline
import io.github.emptinessok.smena.core.nextFiring
import io.github.emptinessok.smena.core.shiftFiring
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** День на горизонте; [extra]: в этот день есть будильник по датам. */
private class DayColumn(val info: DayInfo, val extra: Boolean) {
    /** Ни смены, ни отметки: место на горизонте свободно. */
    val free get() = !extra && !info.shift.isWork
}

/** Вкладка «Смены»: небо по часам, ближайший звонок по графику и горизонт из ближайших смен. */
@Composable
fun ShiftsScreen(state: AlarmState, actions: Actions) {
    val now = rememberNow()
    val zone = ZoneId.systemDefault()
    val local = now.atZone(zone)
    val today = local.toLocalDate()
    val minute = local.hour * 60 + local.minute
    val sky = Sky.colors(minute, LocalPaper.current.dark)
    val ink = Color(sky.ink)
    val plan = state.plan
    val firing = state.shiftFiring(now, zone)
    // График выключен: показываем, что было бы, но приглушённо.
    val paused = if (firing == null && plan != null) plan.copy(enabled = true).nextFiring(now, zone) else null

    val columns = if (plan == null) emptyList() else List(7) { index ->
        val date = today.plusDays(index.toLong())
        DayColumn(plan.day(date), extra = state.alarms.any { it.enabled && date in it.dates })
    }

    // Низкий экран: «земля» ниже, чтобы силуэту недели осталось место.
    val low = LocalConfiguration.current.screenHeightDp < 700

    SystemBars(darkTop = ink.luminance() < 0.5f, darkBottom = false)

    Column(Modifier.fillMaxSize().background(Color(sky.ground))) {
        // Небо занимает всё, что осталось над «землёй», какой бы высоты она ни вышла.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val horizon = maxHeight
            // Макет нарисован под небо высотой 610 dp: на низких экранах всё сжимается вместе с ним.
            val k = (horizon / 610.dp).coerceIn(0.66f, 1.15f)
            val timeSize = with(LocalDensity.current) { (min(maxWidth, 440.dp) * 0.232f).toSp() }
            // Крупный шрифт на маленьком экране: арки уступают место тексту над ними.
            val infoTop = max(statusBar + 64.dp, 140.dp * k)
            var infoHeight by remember { mutableIntStateOf(0) }
            val infoBottom = infoTop + with(LocalDensity.current) { infoHeight.toDp() }
            val arch = min(120.dp * k, max(34.dp, horizon - infoBottom - 20.dp))

            // Капибара отдыхает там, где два свободных дня подряд. Нет таких на неделе: нет и её.
            val rest = columns.zipWithNext().indexOfFirst { (a, b) -> a.free && b.free }
            val dimmed = plan?.enabled == false

            // Цвет текста подобран под верх и середину неба: зарево начинается не раньше, чем кончится текст.
            SkyBackdrop(minute, sky, k, textBottom = infoBottom, columns, rest, arch, dimmed)

            if (plan == null) SkyBar("Смены", 15.sp, FontWeight.SemiBold, ink, actions)
            else SkyBar(describeCycle(plan.cycle.days), 15.sp, FontWeight.SemiBold, ink, actions) { actions.open("graph") }

            Column(
                Modifier.offset(y = infoTop).onSizeChanged { infoHeight = it.height }.padding(horizontal = 24.dp),
            ) {
                if (plan == null) {
                    Label(
                        "График не настроен",
                        Modifier.widthIn(max = 300.dp),
                        size = 34.sp,
                        weight = FontWeight.Bold,
                        color = ink,
                    )
                    Label(
                        "Выберите свой график, например 2/2, и отметьте, какой сегодня день. Дальше всё посчитается само.",
                        Modifier.padding(top = 12.dp).widthIn(max = 300.dp),
                        size = 18.sp,
                        color = ink,
                    )
                } else {
                    val shown = firing ?: paused
                    Label(
                        when {
                            firing != null -> headline(firing, today)
                            !plan.enabled -> "Звонок по сменам выключен"
                            else -> "Впереди тихо"
                        },
                        size = 22.sp,
                        weight = FontWeight.SemiBold,
                        color = ink,
                        maxLines = 2,
                    )
                    BigTime(shown?.time, lit = firing != null, timeSize, ink) { shown?.let { actions.open("calendar:${it.date}") } }
                    Label(
                        when {
                            firing != null -> countdownText(now, firing.at, zone)
                            !plan.enabled -> "Не зазвонит, пока не включите"
                            else -> "Смен впереди нет"
                        },
                        Modifier.widthIn(max = 260.dp),
                        size = 18.sp,
                        color = ink,
                        lineHeight = 25.sp,
                    )
                    if (firing != null) Warning(ink, actions)
                }
            }

            if (plan != null) {
                Skyline(
                    columns,
                    rest,
                    sky,
                    next = firing?.date,
                    arch = arch,
                    dimmed = dimmed,
                    modifier = Modifier.offset(y = horizon - arch - 32.dp * k).height(arch + 32.dp * k),
                ) { date -> actions.open("calendar:$date") }
            }
            val season = Season.of(today)
            Ground(season, sky, Modifier.align(Alignment.BottomStart))
            // На тесном экране капибара меньше: текст над ней важнее.
            val room = Modifier.heightIn(max = max(0.dp, horizon - infoBottom))
            if (plan == null) {
                Capybara(R.drawable.capy_helmet, sky, room.align(Alignment.BottomEnd).padding(end = 20.dp).offset(y = CAPYBARA_STEP))
            } else if (rest >= 0) {
                val column = (maxWidth - 32.dp) / columns.size
                Box(
                    Modifier.offset(x = 16.dp + column * rest, y = CAPYBARA_STEP).width(column * 2).align(Alignment.BottomStart),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Capybara(if (columns[rest].info.sleepOff) sleepPose(season) else R.drawable.capy_tub, sky, room)
                }
            }
        }

        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = if (low) 6.dp else 10.dp)) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (plan == null) {
                    SolidButton(
                        "Настроить график",
                        Modifier.padding(top = 20.dp, bottom = 10.dp),
                        background = ACCENT,
                        content = ON_ACCENT,
                    ) { actions.open("graph") }
                } else {
                    Row(Modifier.fillMaxWidth().padding(top = if (low) 4.dp else 8.dp)) {
                        columns.forEach { column ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Label(
                                    WEEKDAYS_SHORT[column.info.date.dayOfWeek.value - 1],
                                    size = 13.sp,
                                    color = GROUND_INK.copy(alpha = 0.82f),
                                    lineHeight = 16.sp,
                                )
                                val isToday = column.info.date == today
                                Box(
                                    Modifier
                                        .padding(top = 2.dp)
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(if (isToday) ACCENT else Color.Transparent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Label(
                                        "${column.info.date.dayOfMonth}",
                                        size = 17.sp,
                                        weight = FontWeight.Bold,
                                        color = if (isToday) ON_ACCENT else GROUND_INK,
                                        align = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                    Column(Modifier.padding(start = 8.dp, end = 4.dp, top = if (low) 2.dp else 8.dp, bottom = if (low) 0.dp else 6.dp)) {
                        val height = if (low) 58.dp else 66.dp
                        Row(Modifier.height(height), verticalAlignment = Alignment.CenterVertically) {
                            Label("Будить по сменам", Modifier.weight(1f), size = 18.sp, weight = FontWeight.SemiBold, color = GROUND_INK)
                            Toggle(
                                checked = plan.enabled,
                                onChange = { on ->
                                    val saved = actions.update { it.withPlanEnabled(on) }
                                    if (on) actions.announce(saved.shiftFiring(Instant.now(), zone))
                                },
                                description = "Будить по сменам",
                                off = GROUND_INK.copy(alpha = 0.22f),
                                offKnob = GROUND_INK,
                                width = 96.dp,
                                height = 54.dp,
                            )
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(GROUND_INK.copy(alpha = 0.22f)))
                        Row(Modifier.height(height).springClick({ actions.open("calendar") }), verticalAlignment = Alignment.CenterVertically) {
                            Label("Календарь", Modifier.weight(1f), size = 18.sp, weight = FontWeight.SemiBold, color = GROUND_INK)
                            LineIcon(Icons.FORWARD, GROUND_INK, size = 22.dp, stroke = 2.4f)
                        }
                    }
                }
            }
            Tabs(Tab.SHIFTS, actions.tab, compact = low)
        }
    }
}

/**
 * Небо: градиент, звёзды и солнце или луна там, где им место по часам, но не под текстом.
 * Солнце встаёт и садится за днями, а луна всю ночь висит над ними.
 */
@Composable
private fun SkyBackdrop(
    minute: Int,
    sky: SkyColors,
    k: Float,
    textBottom: Dp,
    columns: List<DayColumn>,
    rest: Int,
    arch: Dp,
    dimmed: Boolean,
) {
    val body = Sky.body(minute)
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val ground = size.height
        val middle = (textBottom.toPx() / ground).coerceIn(0.54f, 0.9f)
        drawSky(
            sky, middle,
            Triple(0.12f, 0.66f, 2f), Triple(0.82f, 0.64f, 1.5f), Triple(0.6f, 0.73f, 2f),
            Triple(0.9f, 0.75f, 1.5f), Triple(0.73f, 0.6f, 1.5f), Triple(0.62f, 0.205f, 1.5f), Triple(0.955f, 0.36f, 2f),
        )
        var radius = (if (body.isSun) 60.dp - 16.dp * body.height else 46.dp).toPx() * k
        var height = (if (body.isSun) 200.dp else 225.dp).toPx() * k * body.height
        // На низком экране светило встаёт не выше подписи, иначе она читалась бы поверх него.
        val ceiling = ground - textBottom.toPx() - 8.dp.toPx()
        if (!body.isSun && columns.isNotEmpty()) {
            // Над днём с будильником на дату стоит ещё и метка. На тесном экране луна меньше, на совсем тесном её нет.
            val floor = (arch + if (columns.any { it.extra }) 27.dp else 10.dp).toPx()
            if (ceiling - floor < 16.dp.toPx()) return@Canvas
            radius = minOf(radius, (ceiling - floor) / 2)
            height = maxOf(height, floor + radius)
        }
        val center = Offset((60f + 270f * body.progress) / 390f * size.width, ground - minOf(height, ceiling - radius))
        if (dimmed) drawIntoCanvas { canvas ->
            // Выключенные дни полупрозрачны: вырезаем их из солнца, чтобы оно сквозь них не просвечивало.
            canvas.saveLayer(size.toRect(), Paint())
            drawBody(body, sky, center, radius)
            canvas.saveLayer(size.toRect(), Paint().apply { blendMode = BlendMode.DstOut })
            val step = (size.width - 32.dp.toPx()) / columns.size
            columns.forEachIndexed { index, day ->
                val left = 16.dp.toPx() + step * index
                if (rest < 0 || index !in rest..rest + 1) {
                    inset(left, 0f, size.width - left - step, 0f) { drawDay(day, sky, isNext = false, arch.toPx()) }
                }
            }
            canvas.restore()
            canvas.restore()
        } else {
            drawBody(body, sky, center, radius)
        }
    }
}

/** Ближайшая неделя силуэтом: смены это арки, отсыпной бугорок, выходной точка. */
@Composable
private fun Skyline(
    columns: List<DayColumn>,
    /** Первый из двух дней, на которых сидит капибара. */
    rest: Int,
    sky: SkyColors,
    next: LocalDate?,
    arch: Dp,
    dimmed: Boolean,
    modifier: Modifier,
    onDay: (LocalDate) -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp).graphicsLayer { alpha = if (dimmed) 0.45f else 1f },
    ) {
        columns.forEachIndexed { index, column ->
            val date = column.info.date
            Canvas(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(remember { MutableInteractionSource() }, indication = null) { onDay(date) }
                    .semantics { contentDescription = dayText(column.info) },
            ) {
                if (rest < 0 || index !in rest..rest + 1) drawDay(column, sky, date == next, arch.toPx())
            }
        }
    }
}

private fun DrawScope.drawDay(column: DayColumn, sky: SkyColors, isNext: Boolean, archHeight: Float) {
    val width = minOf(38.dp.toPx(), size.width - 8.dp.toPx())
    val left = (size.width - width) / 2
    val bottom = size.height
    // Свободные дни стоят над травой и того же цвета, что текст на небе: их видно в любое время суток.
    val ink = Color(sky.ink)
    val light = Color(Sky.MOON)
    // Тонкая светлая обводка не даёт дню слиться с солнцем, у ближайшего звонка она шире.
    val edge = (if (isNext) 4.dp else 1.5.dp).toPx()
    var top = bottom
    when {
        column.info.shift.isWork -> {
            val day = column.info.shift == Shift.DAY
            top = bottom - archHeight
            drawPath(archPath(left - edge, top - edge, width + edge * 2, bottom), light)
            val shape = archPath(left, top, width, bottom)
            drawPath(shape, if (day) ACCENT else Color(Sky.NIGHT_ARCH))
            if (column.info.changed) {
                // Штриховка: этот день изменён вручную.
                clipPath(shape) {
                    var y = top + width
                    while (y < bottom + width) {
                        drawLine(light.copy(alpha = 0.55f), Offset(left, y), Offset(left + width, y - width), 2.dp.toPx())
                        y += 10.dp.toPx()
                    }
                }
            }
            val center = Offset(size.width / 2, top + 21.dp.toPx())
            if (day) drawCircle(light, 11.dp.toPx(), center) else drawCrescent(center, 11.dp.toPx(), light)
        }
        column.info.sleepOff -> {
            top = bottom - 26.dp.toPx()
            drawArc(ink, 180f, 180f, useCenter = true, topLeft = Offset(left, top), size = Size(width, 52.dp.toPx()))
        }
        else -> {
            top = bottom - 21.dp.toPx()
            drawCircle(ink, 3.dp.toPx(), Offset(size.width / 2, bottom - 18.dp.toPx()))
        }
    }
    if (column.extra) {
        val center = Offset(size.width / 2, top - if (isNext) 14.dp.toPx() else 10.dp.toPx())
        drawCircle(light, 5.dp.toPx() + edge, center)
        drawCircle(ACCENT, 5.dp.toPx(), center)
    }
}
