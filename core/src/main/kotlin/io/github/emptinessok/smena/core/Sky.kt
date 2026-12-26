package io.github.emptinessok.smena.core

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Цвета главного экрана в данную минуту суток. Все цвета в формате ARGB. */
data class SkyColors(
    val top: Int,
    val mid: Int,
    val bottom: Int,
    val ground: Int,
    /** Цвет текста на небе. */
    val ink: Int,
    /** Солнце или луна. */
    val body: Int,
    /** Насколько видны звёзды, 0..1. */
    val stars: Float,
)

/** Где сейчас солнце (или луна). */
data class SkyBody(
    val isSun: Boolean,
    /** 0 на восходе, 1 на закате. */
    val progress: Float,
    /** 0 у горизонта, 1 в самой высокой точке. */
    val height: Float,
)

/**
 * Небо идёт за часами телефона: восход в 6:00, закат в 19:00.
 * Настоящее время восхода в городе пользователя не учитывается: для этого нужна геолокация.
 */
object Sky {
    const val SUNRISE = 6 * 60
    const val SUNSET = 19 * 60
    private const val DAY = 24 * 60

    const val DARK_INK = 0xFF0C2136.toInt()
    const val LIGHT_INK = 0xFFFFFFFF.toInt()

    /** Текст на «земле». */
    const val GROUND_INK = 0xFFF2F7FB.toInt()

    /** Кнопки и дневные смены. */
    const val ACCENT = 0xFFFF9A1F.toInt()

    /** Луна, а ещё обводка и значки рабочих дней. */
    const val MOON = 0xFFFFF0C2.toInt()

    /** Арка ночной смены. Дневная берёт цвет кнопок. */
    const val NIGHT_ARCH = 0xFF6AA8EA.toInt()

    /** Цвета здесь без прозрачности: 0xRRGGBB, её добавляет [mix]. */
    private class Key(
        val minute: Int,
        val top: Int,
        val mid: Int,
        val bottom: Int,
        val ground: Int,
        val sun: Int,
        val stars: Float,
    )

    private fun night(minute: Int) =
        Key(minute, 0x0B1B33, 0x143350, 0x2A5876, 0x0E1925, 0xFF9A3D, 1f)

    private val light = listOf(
        night(0),
        night(4 * 60 + 30),
        Key(5 * 60 + 30, 0x2A5482, 0x33608C, 0xE58A4E, 0x10202F, 0xFFB03D, 0.3f),
        Key(7 * 60, 0x86C8EE, 0xBDE3F4, 0xFFEBC0, 0x17384F, 0xFFC043, 0f),
        Key(10 * 60, 0x66B9E9, 0xA6DBF5, 0xE4F5FB, 0x17384F, 0xFFC633, 0f),
        Key(16 * 60, 0x66B9E9, 0xA6DBF5, 0xE4F5FB, 0x17384F, 0xFFC633, 0f),
        Key(18 * 60 + 30, 0x86B9DA, 0xAFD0DF, 0xFFE0A8, 0x15304A, 0xFFA83C, 0f),
        Key(19 * 60 + 45, 0x2A5482, 0x33608C, 0xDE6F38, 0x102133, 0xFF7F38, 0.4f),
        night(21 * 60),
        night(DAY),
    )

    private val dark = listOf(
        night(0),
        night(4 * 60 + 30),
        Key(5 * 60 + 30, 0x112B4A, 0x244C70, 0xBE5C2E, 0x0E1925, 0xFFB03D, 0.4f),
        Key(7 * 60, 0x1C4D78, 0x2F6B97, 0x5088A8, 0x0F1C29, 0xFFC043, 0f),
        Key(10 * 60, 0x1A5688, 0x2A74AA, 0x4A8FBA, 0x0F1C29, 0xFFC633, 0f),
        Key(16 * 60, 0x1A5688, 0x2A74AA, 0x4A8FBA, 0x0F1C29, 0xFFC633, 0f),
        Key(18 * 60 + 30, 0x1F4A74, 0x3A6A90, 0xDE662C, 0x0F1B28, 0xFFC04F, 0f),
        Key(19 * 60 + 45, 0x132E50, 0x294D72, 0xB4532F, 0x0E1925, 0xFF7F38, 0.5f),
        night(21 * 60),
        night(DAY),
    )

    fun colors(minute: Int, darkTheme: Boolean): SkyColors {
        val keys = if (darkTheme) dark else light
        val m = Math.floorMod(minute, DAY)
        val next = keys.indexOfFirst { it.minute > m }
        val a = keys[next - 1]
        val b = keys[next]
        val t = (m - a.minute).toFloat() / (b.minute - a.minute)

        val top = mix(a.top, b.top, t)
        val mid = mix(a.mid, b.mid, t)
        return SkyColors(
            top = top,
            mid = mid,
            bottom = mix(a.bottom, b.bottom, t),
            ground = mix(a.ground, b.ground, t),
            ink = inkFor(top, mid),
            body = if (body(m).isSun) mix(a.sun, b.sun, t) else MOON,
            stars = a.stars + (b.stars - a.stars) * t,
        )
    }

    fun body(minute: Int): SkyBody {
        val m = Math.floorMod(minute, DAY)
        val isSun = m in SUNRISE until SUNSET
        val progress = if (isSun) {
            (m - SUNRISE).toFloat() / (SUNSET - SUNRISE)
        } else {
            Math.floorMod(m - SUNSET, DAY).toFloat() / (DAY - (SUNSET - SUNRISE))
        }
        // Корень поднимает солнце быстрее: уже через час после восхода оно выше силуэта недели.
        return SkyBody(isSun, progress, sqrt(sin(PI * progress)).toFloat())
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        var result = 0xFF shl 24
        for (shift in intArrayOf(16, 8, 0)) {
            val x = a ushr shift and 0xFF
            val y = b ushr shift and 0xFF
            result = result or ((x + (y - x) * t).roundToInt() shl shift)
        }
        return result
    }

    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val c = (color ushr shift and 0xFF) / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    /** Контраст по WCAG, от 1 до 21. */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a) + 0.05
        val lb = luminance(b) + 0.05
        return if (la > lb) la / lb else lb / la
    }

    /** Контраст с тем из двух цветов фона, на котором видно хуже. */
    private fun worst(color: Int, a: Int, b: Int): Double = minOf(contrast(color, a), contrast(color, b))

    /**
     * Тёмно-синий или белый, а в те несколько минут на рассвете и закате,
     * когда синего не хватает для контраста, чёрный.
     */
    private fun inkFor(top: Int, mid: Int): Int {
        if (worst(DARK_INK, top, mid) >= 4.5) return DARK_INK
        val black = 0xFF000000.toInt()
        return if (worst(black, top, mid) > worst(LIGHT_INK, top, mid)) black else LIGHT_INK
    }
}
