package io.github.emptinessok.smena.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.emptinessok.smena.R
import io.github.emptinessok.smena.core.Firing
import io.github.emptinessok.smena.core.FiringKind
import io.github.emptinessok.smena.core.Season
import io.github.emptinessok.smena.core.SkyColors
import kotlin.math.roundToInt

/** Задние лапы стоят на горизонте, в траве, передние заходят на «землю». */
val CAPYBARA_STEP = 2.dp

/** Рисунок земли: ширина куска, который повторяется без шва, и сколько его выше и ниже горизонта. */
private val GROUND_WIDTH = 360.dp
private val GROUND_ABOVE = 17.dp
private val GROUND_BELOW = 10.5.dp

// В порядке Season: зима, весна, лето, осень. У одетых по 4 dp запаса с боков, под поля шляпы.
private val GROUND = intArrayOf(R.drawable.ground_winter, R.drawable.ground_spring, R.drawable.ground_summer, R.drawable.ground_autumn)
private val YAWN = intArrayOf(R.drawable.capy_yawn_winter, R.drawable.capy_yawn_spring, R.drawable.capy_yawn_summer, R.drawable.capy_yawn_autumn)
private val STAND = intArrayOf(R.drawable.capy_stand_winter, R.drawable.capy_stand_spring, R.drawable.capy_stand_summer, R.drawable.capy_stand_autumn)
private val TEA = intArrayOf(R.drawable.capy_tea_winter, R.drawable.capy_tea_spring, R.drawable.capy_tea_summer, R.drawable.capy_tea_autumn)
private val SLEEP = intArrayOf(R.drawable.capy_sleep_winter, R.drawable.capy_sleep_spring, R.drawable.capy_sleep_summer, R.drawable.capy_sleep_autumn)

private val MOONLIGHT = Color(0xFFB4C8EA)

/** Ночью капибара темнеет вместе с небом. */
fun capybaraLight(sky: SkyColors): ColorFilter = ColorFilter.tint(lerp(Color.White, MOONLIGHT, sky.stars), BlendMode.Modulate)

/** Маленькая капибара на горизонте. Все картинки в одной мере, поэтому рост у неё один. */
@Composable
fun Capybara(@DrawableRes pose: Int, sky: SkyColors, modifier: Modifier = Modifier) {
    // Озвучивать её незачем: всё, что она показывает, есть и словами.
    Image(painterResource(pose), contentDescription = null, modifier, colorFilter = capybaraLight(sky))
}

/** Трава, цветы, листья или снег вдоль горизонта. Ставить нижним краем на горизонт: лишнее опустится само. */
@Composable
fun Ground(season: Season, sky: SkyColors, modifier: Modifier = Modifier) {
    val image = ImageBitmap.imageResource(groundPicture(season))
    Canvas(modifier.fillMaxWidth().height(GROUND_ABOVE + GROUND_BELOW).offset(y = GROUND_BELOW)) {
        drawGround(image, sky, GROUND_ABOVE.toPx())
    }
}

/** Та же полоска на любом рисунке, [horizon] в точках экрана. */
fun DrawScope.drawGround(image: ImageBitmap, sky: SkyColors, horizon: Float) {
    // Ночью темнеет сильнее капибары: иначе снег светился бы.
    val light = Color(1f - 0.6f * sky.stars, 1f - 0.5f * sky.stars, 1f - 0.4f * sky.stars)
    val piece = IntSize(GROUND_WIDTH.roundToPx(), (GROUND_ABOVE + GROUND_BELOW).roundToPx())
    val top = (horizon - GROUND_ABOVE.toPx()).roundToInt()
    for (x in 0..size.width.toInt() step piece.width) {
        drawImage(image, dstOffset = IntOffset(x, top), dstSize = piece, colorFilter = ColorFilter.tint(light, BlendMode.Modulate))
    }
}

@DrawableRes
fun groundPicture(season: Season): Int = GROUND[season.ordinal]

@DrawableRes
fun sleepPose(season: Season): Int = SLEEP[season.ordinal]

/** Чем занята капибара на главном экране: сначала важное для будильника, потом время суток. */
@DrawableRes
fun homePose(firing: Firing?, noAlarms: Boolean, hour: Int, season: Season): Int = when {
    noAlarms -> R.drawable.capy_clock
    firing == null -> R.drawable.capy_tub
    firing.kind == FiringKind.SNOOZE -> SLEEP[season.ordinal]
    firing.kind == FiringKind.SHIFT -> R.drawable.capy_helmet
    hour in 5..9 -> YAWN[season.ordinal]
    hour in 10..17 -> STAND[season.ordinal]
    hour in 18..21 -> TEA[season.ordinal]
    else -> SLEEP[season.ordinal]
}
