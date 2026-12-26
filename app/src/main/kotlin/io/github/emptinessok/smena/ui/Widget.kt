package io.github.emptinessok.smena.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.Season
import io.github.emptinessok.smena.core.Sky
import io.github.emptinessok.smena.core.SkyBody
import io.github.emptinessok.smena.core.SkyColors
import io.github.emptinessok.smena.core.hhmm
import io.github.emptinessok.smena.core.nextFiring
import io.github.emptinessok.smena.core.waitText
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Что сейчас на виджете: одно и то же для любого его размера. */
class WidgetScene(
    /** «17 ч 40 мин»; null: звонить нечему. */
    val wait: String?,
    /** «07:00». */
    val time: String,
    val sky: SkyColors,
    val body: SkyBody,
    val ground: ImageBitmap,
    val capybara: ImageBitmap,
) {
    /** То же самое вслух. */
    val spoken: String get() = if (wait == null) "Звонка не будет" else "$wait до звонка в $time"
}

/** [picture] открывает рисунок из ресурсов в точках экрана. */
fun widgetScene(state: AlarmState, now: Instant, zone: ZoneId, dark: Boolean, picture: (Int) -> ImageBitmap): WidgetScene {
    val local = now.atZone(zone)
    val minute = local.hour * 60 + local.minute
    val season = Season.of(local.toLocalDate())
    val firing = state.nextFiring(now, zone)
    val noAlarms = state.plan == null && state.alarms.isEmpty() && firing == null
    return WidgetScene(
        wait = firing?.let { waitText(now, it.at) },
        time = firing?.let { hhmm(it.time) }.orEmpty(),
        sky = Sky.colors(minute, dark),
        body = Sky.body(minute),
        ground = picture(groundPicture(season)),
        capybara = picture(homePose(firing, noAlarms, local.hour, season)),
    )
}

/**
 * Рисует виджет, стороны в dp. Крошечный или огромный получает рисунок обычного размера, а до своего его уменьшит
 * или увеличит экран: иначе слова не поместились бы рядом с капибарой, а картинка стала бы слишком тяжёлой для системы.
 */
fun widgetPicture(scene: WidgetScene, width: Float, height: Float, density: Density, text: TextMeasurer): ImageBitmap {
    val scale = if (width < 130 || height < 104) min(width / 130, height / 104) else max(1f, min(width, height) / 250)
    val image = ImageBitmap((width / scale * density.density).roundToInt(), (height / scale * density.density).roundToInt())
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), Size(image.width.toFloat(), image.height.toFloat())) {
        drawWidget(scene, text)
    }
    return image
}

private val DIGIT = Regex("\\d")

/** Число вместе с пробелом перед ним. */
private val NUMBER = Regex("\u00A0?\\d+")

/** Звёзды там, где нет слов: в широком виджете они слева, а в маленьком ещё и внизу. */
private val SMALL_STARS = arrayOf(Triple(0.7f, 0.064f, 1.2f), Triple(0.95f, 0.2f, 1.6f), Triple(0.9f, 0.44f, 1.1f), Triple(0.96f, 0.6f, 1.2f))
private val STARS = SMALL_STARS + arrayOf(Triple(0.06f, 0.67f, 1.2f), Triple(0.29f, 0.75f, 1.1f))
private val WIDE_STARS = arrayOf(
    Triple(0.58f, 0.15f, 1.2f), Triple(0.68f, 0.48f, 1.1f), Triple(0.93f, 0.16f, 1.5f),
    Triple(0.97f, 0.52f, 1.1f), Triple(0.62f, 0.74f, 1.1f),
)

/** Строка: сколько места занимает в высоту и где у неё основание букв. */
private class Line(val text: TextLayoutResult, val height: Float, val base: Float)

private fun DrawScope.drawWidget(scene: WidgetScene, text: TextMeasurer) {
    val sky = scene.sky
    val ink = Color(sky.ink)
    // Все размеры в dp, точки экрана только там, где рисуем.
    val w = size.width / density
    val h = size.height / density
    val wide = w >= 300 // слова слева, капибара с луной справа от них
    val tall = h >= 215 // часы и минуты в две строки
    val small = !wide && h < 150 && w > h // под временем тесно: остальные слова сбоку от капибары
    val horizon = h - if (h < 150) 13 else 15
    val place = w - if (wide) 156 else 32

    fun words(string: String, size: Float, weight: FontWeight) =
        Line(text.measure(string, TextStyle(ink, size.sp, weight, fontFamily = Golos)), size * 1.25f, size)

    /** «17 ч 40 мин»: цифры крупно, слова рядом мельче. */
    fun timer(string: String, size: Float): Line {
        val digits = SpanStyle(fontSize = size.sp, fontWeight = FontWeight.Light, fontFamily = Unbounded, letterSpacing = (-0.03).em)
        val spans = NUMBER.findAll(string).map { AnnotatedString.Range(digits, it.range.first, it.range.last + 1) }.toList()
        val style = TextStyle(ink, (size * 0.47f).sp, FontWeight.SemiBold, fontFamily = Golos)
        return Line(text.measure(AnnotatedString(string, spans), style), size * 1.14f, size * 0.875f)
    }

    /** Наибольший размер не крупнее [most], с которым строка поместится. */
    fun fit(most: Float, line: (Float) -> Line) = most * min(1f, place * density / line(most).text.size.width)

    val rows: List<Line>
    var caption = emptyList<Line>()
    if (scene.wait == null) {
        val parts = if (small) listOf("Звонка не будет") else listOf("Звонка", "не будет")
        val size = fit(if (tall) (if (wide) 32f else 26f) else 21f) { words(parts.last(), it, FontWeight.Bold) }
        rows = parts.map { words(it, size, FontWeight.Bold) }
    } else {
        val parts = if (tall) scene.wait.split(Regex("\u00A0(?=\\d)")) else listOf(scene.wait)
        // Меряем самые широкие цифры и полную строку: иначе размер прыгал бы от минуты к минуте.
        val full = if (tall) "00\u00A0мин" else "00\u00A0ч\u00A000\u00A0мин"
        val most = if (tall) (if (wide) 54f else 42f) else if (wide) 34f else 28f
        val size = (parts.map { it.replace(DIGIT, "0") } + full).minOf { string -> fit(most) { timer(string, it) } }
        rows = parts.map { timer(it, size) }
        val letters = if (tall) 15f else if (small) 13f else 14f
        val line = words("до звонка в\u00A0${scene.time}", letters, FontWeight.Medium)
        caption = if (!small && line.text.size.width <= place * density) {
            listOf(line)
        } else {
            listOf("до звонка", "в\u00A0${scene.time}").map { words(it, letters, FontWeight.Medium) }
        }
    }

    // Одна строка вместо двух («40 мин») занимает столько же: капибара не должна расти и уменьшаться.
    val rowsHeight = if (tall && scene.wait != null) rows[0].height * 2 else rows.fold(0f) { sum, it -> sum + it.height }
    val textHeight = rowsHeight + if (caption.isEmpty()) 0f else 5 + caption[0].height * caption.size
    val top = if (wide) (horizon - 6 - textHeight) / 2 else if (small) 8f else if (tall) 18f else 16f
    // Выше этого капибаре и солнцу нельзя: там слова.
    val room = if (wide) 2f else if (small) top + rowsHeight - 2 else top + textHeight

    var k = min(1f, (horizon - room - 5) / 88)
    if (small && caption.isNotEmpty()) k = min(k, (w - 34 - caption.maxOf { it.text.size.width } / density) / 104)
    val right = if (wide) 14 else 12

    fun at(x: Float, y: Float) = Offset(x * density, y * density)

    val earth = horizon * density
    // Цвет слов подобран под верх и середину неба, поэтому зарево начинается под ними.
    inset(0f, 0f, 0f, size.height - earth) {
        drawSky(sky, min(top + textHeight, horizon - 16) / horizon, *if (wide) WIDE_STARS else if (small) SMALL_STARS else STARS)
    }
    // Солнце встаёт и садится за капибарой. Луна держится у неё перед носом: из-за спины торчали бы одни обрезки.
    val sun = scene.body.isSun
    val radius = (if (sun) 46 else 27) * k
    val x = w - right - 45 * k + (if (sun) scene.body.progress * 26 - 13 else scene.body.progress * 30 - 54) * k
    val low = horizon + radius * if (sun) 0.3f else -0.2f
    val high = max(horizon - (if (sun) 44 else 66) * k, room + 6 + radius)
    drawBody(scene.body, sky, at(x, low + (high - low) * scene.body.height), radius * density)

    drawRect(Color(sky.ground), Offset(0f, earth), Size(size.width, size.height - earth))
    drawGround(scene.ground, sky, earth)
    val pose = IntSize((scene.capybara.width * k).roundToInt(), (scene.capybara.height * k).roundToInt())
    drawImage(
        scene.capybara,
        dstOffset = IntOffset((size.width - right * density).roundToInt() - pose.width, (earth + CAPYBARA_STEP.toPx()).roundToInt() - pose.height),
        dstSize = pose,
        colorFilter = capybaraLight(sky),
    )

    var y = top
    for (line in rows) {
        drawText(line.text, topLeft = at(16f, y + line.base) - Offset(0f, line.text.firstBaseline))
        y += line.height
    }
    y += 5
    for (line in caption) {
        drawText(line.text, topLeft = at(16f, y + line.base) - Offset(0f, line.text.firstBaseline))
        y += line.height
    }

    // Углы стираем: обрезка по контуру на Android оставляет зубцы.
    val corners = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(Offset.Zero, size))
        addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(26.dp.toPx())))
    }
    drawPath(corners, Color.Black, blendMode = BlendMode.Clear)
}
