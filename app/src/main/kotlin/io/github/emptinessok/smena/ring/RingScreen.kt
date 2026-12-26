package io.github.emptinessok.smena.ring

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.R
import io.github.emptinessok.smena.alarm.Ringing
import io.github.emptinessok.smena.core.Season
import io.github.emptinessok.smena.core.Sky
import io.github.emptinessok.smena.core.fullDay
import io.github.emptinessok.smena.core.hhmm
import io.github.emptinessok.smena.core.plural
import io.github.emptinessok.smena.ui.CAPYBARA_STEP
import io.github.emptinessok.smena.ui.Capybara
import io.github.emptinessok.smena.ui.GROUND_INK
import io.github.emptinessok.smena.ui.Ground
import io.github.emptinessok.smena.ui.Label
import io.github.emptinessok.smena.ui.SystemBars
import io.github.emptinessok.smena.ui.Unbounded
import io.github.emptinessok.smena.ui.sleepPose
import io.github.emptinessok.smena.ui.springClick
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Пока звонит, солнце само понемногу поднимается. А под тихую музыку ждёт за горизонтом. */
private const val AUTO_RISE = 0.22f

/** Поднял выше этой отметки и отпустил: будильник выключен. */
private const val THRESHOLD = 0.55f

private val SunLow = Color(0xFFFF7A33)
private val SunHigh = Color(0xFFFFC633)

/**
 * Сигнал. Выключается восходом: солнце нужно поднять из-за горизонта.
 * Случайное касание спросонья сигнал не выключит, а крупная кнопка «Отложить» всегда под пальцем.
 *
 * Тихая музыка перед ним: тот же экран, только темно. Поднял солнце: не будет и звонка.
 * А кнопка убирает одну музыку, и до звонка можно ещё поспать.
 */
@Composable
fun RingScreen(
    ringing: Ringing,
    snoozeMinutes: Int,
    dark: Boolean,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ringAt = ringing.until?.let { hhmm(it) }
    val rest = if (ringAt == null) AUTO_RISE else 0f
    val progress = remember { Animatable(0f) }
    val leaving = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val dismiss by rememberUpdatedState(onDismiss)
    var now by remember { mutableStateOf(LocalDateTime.now()) }

    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay(1_000)
        }
    }
    LaunchedEffect(ringing) {
        leaving.value = false
        progress.snapTo(0f)
        if (rest > 0f) progress.animateTo(rest, tween(40_000, easing = LinearEasing))
    }

    val finishRising: () -> Unit = {
        if (!leaving.value) {
            leaving.value = true
            scope.launch {
                progress.animateTo(1f, tween(500, easing = FastOutSlowInEasing))
                dismiss()
            }
        }
    }

    val rise = progress.value.coerceIn(0f, 1f)
    val sky = Sky.colors((if (ringAt == null) 330 + 270 * rise else 278 + 180 * rise).roundToInt(), dark)
    val ink = Color(sky.ink)
    val sunColor = lerp(SunLow, SunHigh, rise)
    SystemBars(
        darkTop = Color(sky.ink).luminance() < 0.5f,
        darkBottom = Color(sky.ground).luminance() > 0.5f,
    )

    val breathe by rememberInfiniteTransition(label = "halo").animateFloat(
        initialValue = 1.12f,
        targetValue = 1.34f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "halo",
    )

    // Горизонт идёт по верхнему краю нижней панели, какой бы высоты она ни получилась.
    var groundPx by remember { mutableIntStateOf(0) }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .drawBehind {
                // До звонка светлеет только у самой земли, и свет расходится по небу вслед за солнцем.
                val middle = if (ringAt == null) 0.5f else maxOf(0.5f, 0.82f - rise)
                val end = if (ringAt == null) size.height else size.height - groundPx
                drawRect(Brush.verticalGradient(0f to Color(sky.top), middle to Color(sky.mid), 1f to Color(sky.bottom), endY = end))
            }
            .pointerInput(Unit) {
                val travel = size.height * 0.4f
                var value = 0f
                var armed = false
                val release = {
                    if (value >= THRESHOLD) {
                        finishRising()
                    } else {
                        scope.launch { progress.animateTo(rest, spring(dampingRatio = 0.5f, stiffness = 300f)) }
                    }
                    Unit
                }
                detectVerticalDragGestures(
                    onDragStart = {
                        value = progress.value
                        armed = value >= THRESHOLD
                    },
                    onDragEnd = release,
                    onDragCancel = release,
                ) { change, amount ->
                    if (!leaving.value) {
                        change.consume()
                        value = (value - amount / travel).coerceIn(0f, 1f)
                        if ((value >= THRESHOLD) != armed) {
                            armed = !armed
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                        val target = value
                        scope.launch { progress.snapTo(target) }
                    }
                }
            }
            .pointerInput(Unit) {
                // Просто тронул: солнце подпрыгивает и показывает, куда его тянуть.
                detectTapGestures {
                    if (!leaving.value) {
                        scope.launch {
                            val back = progress.value
                            progress.animateTo(back + 0.14f, tween(170, easing = FastOutSlowInEasing))
                            progress.animateTo(back, spring(dampingRatio = 0.35f, stiffness = 260f))
                        }
                    }
                }
            },
    ) {
        val horizon = maxHeight - with(LocalDensity.current) { groundPx.toDp() }
        val radius = maxWidth * 0.27f
        val centerY = horizon + (if (ringAt == null) 26.dp else 70.dp) - maxHeight * 0.4f * rise
        val sunX = maxWidth / 2 - radius
        val sunY = centerY - radius

        Box(
            Modifier
                .offset(x = sunX, y = sunY)
                .size(radius * 2)
                .graphicsLayer {
                    scaleX = breathe
                    scaleY = breathe
                }
                .background(lerp(SunLow, Color.White, if (ringAt == null) 1f else rise).copy(alpha = 0.16f), CircleShape),
        )
        Box(
            Modifier
                .offset(x = sunX, y = sunY)
                .size(radius * 2)
                .clip(CircleShape)
                .background(sunColor)
                .semantics {
                    contentDescription = "Солнце. Потяните вверх, чтобы " +
                        if (ringAt == null) "выключить будильник" else "в $ringAt не зазвонило"
                    onClick(label = if (ringAt == null) "Выключить" else "Не звонить") {
                        finishRising()
                        true
                    }
                },
        )

        val timeSize = with(LocalDensity.current) { (maxWidth * 0.23f).toSp() }
        Column(Modifier.statusBarsPadding().padding(horizontal = 24.dp).padding(top = 36.dp)) {
            val title = when {
                ringAt == null -> ringing.label
                rise < THRESHOLD -> "Зазвонит в $ringAt"
                else -> "В $ringAt не зазвонит"
            }
            Label(title, size = 22.sp, weight = FontWeight.SemiBold, color = ink, maxLines = 2)
            Label(
                hhmm(now.toLocalTime()),
                Modifier.padding(vertical = 4.dp),
                size = timeSize,
                weight = FontWeight.Light,
                family = Unbounded,
                color = ink,
                maxLines = 1,
            )
            Label(fullDay(now.toLocalDate()), size = 18.sp, color = ink)
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { groundPx = it.height }
                .background(Color(sky.ground))
                .navigationBarsPadding()
                .heightIn(min = 184.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.Bottom,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val hint = when {
                ringAt == null -> "Потяните солнце вверх, чтобы выключить"
                rise < THRESHOLD -> "Уже встали? Потяните солнце вверх,\nи в $ringAt не зазвонит"
                // Вторая строка пустая: иначе горизонт под пальцем опустится.
                else -> "Отпустите солнце\n"
            }
            Label(
                hint,
                Modifier.fillMaxWidth().padding(bottom = if (ringAt == null) 18.dp else 12.dp),
                size = 15.sp,
                color = GROUND_INK,
                align = TextAlign.Center,
            )
            val snooze = "Отложить на $snoozeMinutes " +
                plural(snoozeMinutes.toLong(), "минуту", "минуты", "минут")
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .springClick(onSnooze)
                    .clip(RoundedCornerShape(36.dp))
                    .background(if (ringAt == null) GROUND_INK else GROUND_INK.copy(alpha = 0.15f)),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (ringAt == null) {
                    Label(snooze, size = 21.sp, weight = FontWeight.Bold, color = Color(sky.ground), align = TextAlign.Center)
                } else {
                    Label("Ещё посплю", size = 21.sp, weight = FontWeight.Bold, color = GROUND_INK, align = TextAlign.Center)
                    Label("тишина до $ringAt", size = 15.sp, color = GROUND_INK.copy(alpha = 0.82f), align = TextAlign.Center)
                }
            }
        }
        val lift = with(LocalDensity.current) { groundPx.toDp() }
        val season = Season.of(now.toLocalDate())
        Ground(season, sky, Modifier.align(Alignment.BottomStart).offset(y = -lift))
        // Звонок разбудил и её. Потянулась: солнце поднято достаточно, можно отпускать.
        val pose = when {
            rise >= THRESHOLD -> R.drawable.capy_stretch
            ringAt == null -> R.drawable.capy_awake
            else -> sleepPose(season)
        }
        Capybara(pose, sky, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp).offset(y = CAPYBARA_STEP - lift))
    }
}
