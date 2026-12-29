package io.github.emptinessok.smena.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.core.Shift
import io.github.emptinessok.smena.core.Sky
import io.github.emptinessok.smena.core.SkyBody
import io.github.emptinessok.smena.core.SkyColors
import io.github.emptinessok.smena.core.hhmm
import java.time.LocalTime

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 16.sp,
    weight: FontWeight = FontWeight.Medium,
    color: Color = LocalPaper.current.ink,
    align: TextAlign = TextAlign.Start,
    family: FontFamily = Golos,
    lineHeight: TextUnit = size * 1.3f,
    underline: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    /** Для самого крупного времени: цифры чуть ближе друг к другу и никогда не переносятся. */
    tight: Boolean = false,
    /** Цифры одной ширины: поля со временем друг под другом выходят одинаковыми. */
    tabular: Boolean = false,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = weight,
            fontFamily = family,
            textAlign = align,
            lineHeight = lineHeight,
            textDecoration = if (underline) TextDecoration.Underline else TextDecoration.None,
            letterSpacing = if (tight) (-0.02).em else TextUnit.Unspecified,
            fontFeatureSettings = if (tabular) "tnum" else null,
        ),
        maxLines = maxLines,
        softWrap = !tight,
        overflow = if (tight) TextOverflow.Visible else TextOverflow.Ellipsis,
    )
}

/** Нажатие с пружинкой: кнопка чуть проседает под пальцем. */
@Composable
fun Modifier.springClick(
    onClick: () -> Unit,
    enabled: Boolean = true,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 700f),
        label = "press",
    )
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

@Composable
fun SolidButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = LocalPaper.current.solid,
    content: Color = LocalPaper.current.onSolid,
    compact: Boolean = false,
    icon: String? = null,
    onClick: () -> Unit,
) {
    val paper = LocalPaper.current
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .springClick(onClick, enabled)
            .clip(RoundedCornerShape(32.dp))
            .background(if (enabled) background else paper.faint)
            .padding(horizontal = if (compact) 4.dp else 20.dp, vertical = if (compact) 8.dp else 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) LineIcon(icon, content, Modifier.padding(end = 10.dp))
        Label(
            text,
            size = if (compact) 14.sp else 19.sp,
            weight = FontWeight.Bold,
            color = if (enabled) content else paper.soft,
            align = TextAlign.Center,
        )
    }
}

@Composable
fun TextLink(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalPaper.current.soft,
    align: TextAlign = TextAlign.Center,
    onClick: () -> Unit,
) {
    Box(
        modifier.heightIn(min = 52.dp).springClick(onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(text, size = 16.sp, weight = FontWeight.SemiBold, color = color, underline = true, align = align)
    }
}

/** Цвет кнопок, текст и значки поверх него и текст на «земле»: в обеих темах одни и те же. */
val ACCENT = Color(Sky.ACCENT)
val ON_ACCENT = Color(0xFF0E1925)
val GROUND_INK = Color(Sky.GROUND_INK)

/** Значки 24×24, рисуются линией. */
object Icons {
    const val LOOP = "M4 12a8 8 0 0 1 13.7 -5.6L20 8.7M20 4v4.7h-4.7M20 12a8 8 0 0 1 -13.7 5.6L4 15.3M4 20v-4.7h4.7"
    const val BELL = "M6 16v-5a6 6 0 0 1 12 0v5l1.6 2.2H4.4zM10.2 20.5a2 2 0 0 0 3.6 0"
    const val BACK = "M14.5 5L8 12l6.5 7"
    const val FORWARD = "M9.5 5L16 12l-6.5 7"
    const val UP_DOWN = "M7 9.5l5-5 5 5M7 14.5l5 5 5-5"
    const val PLUS = "M12 5v14M5 12h14"
    const val MINUS = "M5 12h14"
    const val TUNE = "M4 7h9M19 7h1M4 17h1M11 17h9M16 4.5v5M8 14.5v5"
    const val CHECK = "M5 12.5l4.5 4.5L19 7.5"
    const val TRASH = "M5 7h14M10 7V5h4v2M7 7l1 12h8l1-12"
    const val BUG = "M7 13a5 5 0 0 1 10 0v2a5 5 0 0 1 -10 0zM9 8a3 3 0 0 1 6 0M12 12v8M7 12H3M17 12h4M7 16l-3 3M17 16l3 3M7 10L4 7M17 10l3-3"

    /** Закрашенные, с тонкой обводкой: она скругляет углы. */
    const val PLAY = "M8.5 6l9.5 6-9.5 6z"
    const val STOP = "M7.5 7.5h9v9h-9z"
}

@Composable
fun LineIcon(data: String, color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp, stroke: Float = 2f, filled: Boolean = false) {
    val path = remember(data) { PathParser().parsePathString(data).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            if (filled) drawPath(path, color)
            drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun RoundIconButton(
    icon: String,
    description: String,
    enabled: Boolean = true,
    tint: Color = LocalPaper.current.ink,
    background: Color = LocalPaper.current.faint,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(52.dp)
            .springClick(onClick, enabled)
            .clip(CircleShape)
            .background(background)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(icon, if (enabled) tint else tint.copy(alpha = 0.3f), stroke = 2.3f)
    }
}

/** Арка: прямое основание и полукруглый верх. Так выглядит рабочий день. */
fun archPath(left: Float, top: Float, width: Float, bottom: Float): Path = Path().apply {
    moveTo(left, bottom)
    lineTo(left, top + width / 2)
    arcTo(Rect(left, top, left + width, top + width), 180f, 180f, false)
    lineTo(left + width, bottom)
    close()
}

fun DrawScope.drawCrescent(center: Offset, radius: Float, color: Color) {
    val full = Path().apply { addOval(Rect(center, radius)) }
    val bite = Path().apply { addOval(Rect(center + Offset(radius * 0.55f, -radius * 0.35f), radius * 0.85f)) }
    drawPath(Path.combine(PathOperation.Difference, full, bite), color)
}

/** Клетка календаря: арка, как у рабочего дня на главном. */
val ArchCell = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 8.dp, bottomEnd = 8.dp)

/** Солнце у дневной смены, месяц у ночной, точка у выходного. */
@Composable
fun ShiftMark(shift: Shift, color: Color, modifier: Modifier = Modifier, size: Dp = 12.dp) {
    Canvas(modifier.size(size)) {
        val radius = this.size.minDimension / 2
        when (shift) {
            Shift.DAY -> drawCircle(color, radius * 0.86f)
            Shift.NIGHT -> drawCrescent(center, radius, color)
            Shift.OFF -> drawCircle(color, radius * 0.35f)
        }
    }
}

/** Крупный переключатель: кружок доезжает с отскоком. */
@Composable
fun Toggle(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    description: String,
    on: Color = ACCENT,
    off: Color = LocalPaper.current.faint,
    offKnob: Color = LocalPaper.current.soft,
    width: Dp = 92.dp,
    height: Dp = 52.dp,
) {
    val view = LocalView.current
    val gap = 5.dp
    val dot = height - gap * 2
    val x by animateDpAsState(
        targetValue = if (checked) width - dot - gap else gap,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow),
        label = "knob",
    )
    val track by animateColorAsState(if (checked) on else off, label = "track")
    Box(
        Modifier
            .size(width, height)
            .clip(CircleShape)
            .background(track)
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onChange(it)
                },
            )
            .semantics { contentDescription = description },
    ) {
        Box(Modifier.offset(x = x, y = gap).size(dot).clip(CircleShape).background(if (checked) Color.White else offKnob))
    }
}

@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val paper = LocalPaper.current
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(paper.faint).padding(4.dp),
    ) {
        options.forEach { (value, title) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(if (on) paper.solid else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Label(title, size = 15.sp, weight = FontWeight.SemiBold, color = if (on) paper.onSolid else paper.ink, align = TextAlign.Center)
            }
        }
    }
}

@Composable
fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(label, Modifier.weight(1f), size = 18.sp, weight = FontWeight.SemiBold)
        RoundIconButton(Icons.MINUS, "Меньше: $label", enabled = value > range.first) { onChange(value - 1) }
        Label("$value", Modifier.width(68.dp), size = 28.sp, weight = FontWeight.Light, family = Unbounded, align = TextAlign.Center)
        RoundIconButton(Icons.PLUS, "Больше: $label", enabled = value < range.last) { onChange(value + 1) }
    }
}

/** Заголовок раздела внутри экрана. */
@Composable
fun Section(text: String) {
    Label(text, Modifier.padding(top = 24.dp, bottom = 12.dp), size = 20.sp, weight = FontWeight.Bold)
}

@Composable
fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalPaper.current.faint))
}

@Composable
fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(Icons.BACK, "Назад", onClick = onBack)
        Label(title, Modifier.weight(1f).padding(start = 14.dp), size = 22.sp, weight = FontWeight.Bold, maxLines = 1)
    }
}

/** Обычный экран: шапка, прокручиваемое содержимое, кнопка внизу и слой для шторок. */
@Composable
fun Page(
    title: String,
    onBack: () -> Unit,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val paper = LocalPaper.current
    SystemBars(darkTop = !paper.dark, darkBottom = !paper.dark)
    Box(Modifier.fillMaxSize().background(paper.bg)) {
        Column(Modifier.fillMaxSize().imePadding()) {
            TopBar(title, onBack)
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                content = content,
            )
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                bottom?.invoke(this)
            }
        }
        overlay()
    }
}

/** Шторка снизу. */
@Composable
fun BoxScope.Sheet(visible: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val paper = LocalPaper.current
    BackHandler(enabled = visible, onBack = onDismiss)
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
    }
    val limit = (LocalConfiguration.current.screenHeightDp * 0.9f).dp
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { it },
        exit = slideOutVertically { it },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = limit)
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(paper.raised)
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            content = content,
        )
    }
}

/** Короткое подтверждение внизу экрана: «Зазвонит через…». */
@Composable
fun BoxScope.Banner(text: String?) {
    val paper = LocalPaper.current
    val shown = remember { arrayOf("") }
    if (text != null) shown[0] = text
    AnimatedVisibility(
        visible = text != null,
        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp),
        enter = slideInVertically(spring(dampingRatio = 0.7f)) { -it * 2 } + fadeIn(),
        exit = fadeOut(),
    ) {
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(paper.solid).padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Label(shown[0], color = paper.onSolid, size = 17.sp, weight = FontWeight.SemiBold)
        }
    }
}

/** Строка «что: сколько», по нажатию открывает барабан. */
@Composable
fun TimeRow(label: String, time: LocalTime, onClick: () -> Unit) {
    val paper = LocalPaper.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).springClick(onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(label, Modifier.weight(1f).padding(end = 10.dp), size = 17.sp, weight = FontWeight.SemiBold)
        // Та же полоса, что у барабана, и стрелки вверх-вниз: видно, что время здесь выбирают.
        Row(
            Modifier
                .clip(RoundedCornerShape(24.dp))
                .background(paper.faint)
                .padding(start = 13.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(hhmm(time), size = 34.sp, weight = FontWeight.Light, family = Unbounded, maxLines = 1, tabular = true)
            LineIcon(Icons.UP_DOWN, ACCENT, Modifier.padding(start = 5.dp), size = 22.dp, stroke = 2.6f)
        }
    }
}

/** Шторка с барабаном и одной кнопкой. */
@Composable
fun BoxScope.TimeSheet(
    visible: Boolean,
    title: String,
    initial: LocalTime,
    onDismiss: () -> Unit,
    onPicked: (LocalTime) -> Unit,
) {
    Sheet(visible, onDismiss) {
        var draft by remember { mutableStateOf(initial) }
        Label(title, Modifier.padding(bottom = 12.dp), size = 22.sp, weight = FontWeight.Bold)
        TimeWheel(initial) { draft = it }
        SolidButton("Готово", Modifier.padding(top = 16.dp)) { onPicked(draft) }
    }
}

/** Шапка главных вкладок: название и вход в настройки. Если название что-то открывает, оно выглядит кнопкой. */
@Composable
fun SkyBar(title: String, size: TextUnit, weight: FontWeight, ink: Color, actions: Actions, onTitle: (() -> Unit)? = null) {
    val faint = ink.copy(alpha = 0.08f)
    Row(
        Modifier.statusBarsPadding().fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f, fill = false)
                .padding(end = 8.dp)
                .then(if (onTitle == null) Modifier else Modifier.springClick(onTitle).clip(CircleShape).background(faint))
                .heightIn(min = 52.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Label(title, Modifier.weight(1f, fill = false), size = size, weight = weight, color = ink, maxLines = 2)
            if (onTitle != null) LineIcon(Icons.FORWARD, ink, Modifier.padding(start = 6.dp), size = 18.dp, stroke = 2.4f)
        }
        RoundIconButton(Icons.TUNE, "Настройки", tint = ink, background = faint) { actions.open("settings") }
    }
}

/** Крупное время ближайшего звонка; [lit]: он включён. */
@Composable
fun BigTime(time: LocalTime?, lit: Boolean, size: TextUnit, ink: Color, onClick: () -> Unit) {
    Label(
        time?.let(::hhmm) ?: "--:--",
        Modifier
            .padding(vertical = 4.dp)
            .alpha(if (lit) 1f else 0.4f)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        size = size,
        weight = FontWeight.Light,
        color = ink,
        family = Unbounded,
        lineHeight = size * 1.1f,
        maxLines = 1,
        tight = true,
    )
}

/** Что мешает ближайшему звонку. Ведёт в настройки, к строке, где это исправить. */
@Composable
fun Warning(ink: Color, actions: Actions) {
    val warning = rememberReliability().warning ?: return
    TextLink(warning, Modifier.offset(x = (-12).dp), color = ink, align = TextAlign.Start) { actions.open("settings:fix") }
}

/** Небо: до [middle] ровное, под текст, ниже зарево. Звёзды в долях ширины и высоты: там, где нет текста. */
fun DrawScope.drawSky(sky: SkyColors, middle: Float, vararg stars: Triple<Float, Float, Float>) {
    drawRect(Brush.verticalGradient(0f to Color(sky.top), middle to Color(sky.mid), 1f to Color(sky.bottom)))
    if (sky.stars == 0f) return
    val color = Color(sky.body).copy(alpha = 0.75f * sky.stars)
    stars.forEach { (x, y, radius) -> drawCircle(color, radius.dp.toPx(), Offset(x * size.width, y * size.height)) }
}

fun DrawScope.drawBody(body: SkyBody, sky: SkyColors, center: Offset, radius: Float) =
    if (body.isSun) drawCircle(Color(sky.body), radius, center) else drawCrescent(center, radius, Color(sky.body))
