package io.github.emptinessok.smena.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.core.AlarmState
import io.github.emptinessok.smena.core.Gentle
import io.github.emptinessok.smena.core.Sounds
import io.github.emptinessok.smena.core.gentleText
import io.github.emptinessok.smena.core.hhmm
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Картинка в шторке: десять минут до звонка, по три столбика на минуту, и сам звонок. */
private const val BARS = 42
private const val RING_BAR = 30

/**
 * Шторка «Мягкий подъём»: за сколько до звонка начнётся тихая музыка и какая. Выбор действует сразу.
 * [volume]: громкость самого звонка. [time] null: это смены, звонок у них в разное время.
 */
@Composable
fun BoxScope.GentleSheet(
    visible: Boolean,
    state: AlarmState,
    actions: Actions,
    gentle: Gentle,
    volume: Int,
    time: LocalTime?,
    onChange: (Gentle) -> Unit,
    onDismiss: () -> Unit,
) {
    var choosingMusic by rememberSaveable { mutableStateOf(false) }
    Sheet(visible && !choosingMusic, onDismiss) {
        Label("Мягкий подъём", Modifier.padding(bottom = 16.dp), size = 22.sp, weight = FontWeight.Bold)
        Segmented(listOf(0 to "Нет", 1 to "1 мин", 5 to "5 мин", 10 to "10 мин"), gentle.minutes) {
            onChange(gentle.copy(minutes = it))
        }
        GentlePicture(gentle.minutes, time)
        if (gentle.minutes > 0) {
            ValueRow("Музыка", rememberSoundTitle(gentle.sound), height = 64.dp, FontWeight.Bold) { choosingMusic = true }
        }
        val at = time?.let { "в\u00A0${hhmm(it)}" }
        Label(
            if (gentle.minutes > 0) {
                "Музыка начнётся еле слышно ${gentleText(gentle.minutes)} до\u00A0звонка и\u00A0понемногу станет громче. " +
                    "${at?.replaceFirstChar { it.uppercase() } ?: "Потом"} зазвонит на\u00A0вашей громкости."
            } else {
                "Без музыки, ${if (at != null) "$at " else ""}зазвонит как\u00A0обычно."
            },
            Modifier.padding(top = 14.dp, bottom = 20.dp),
            size = 15.sp,
            color = LocalPaper.current.soft,
            lineHeight = 21.sp,
        )
        SolidButton("Готово", onClick = onDismiss)
    }
    SoundSheet(
        visible && choosingMusic,
        state,
        actions,
        selected = gentle.sound,
        // До звонка она дорастает до двух ступеней тише него, см. quietGain.
        volume = (volume - 2).coerceAtLeast(1),
        onChoose = { onChange(gentle.copy(sound = it)) },
        title = "Музыка до звонка",
        sounds = Sounds.calm,
    ) { choosingMusic = false }
}

/** Как это прозвучит: сначала тишина, потом растущая музыка и звонок в полный голос. */
@Composable
private fun GentlePicture(minutes: Int, time: LocalTime?) {
    val paper = LocalPaper.current
    val music = if (paper.dark) Color(0xFF8CCBF0) else Color(0xFF4A9BD0)
    val from by animateFloatAsState(RING_BAR - minutes * 3f, label = "music")
    Canvas(Modifier.fillMaxWidth().padding(top = 22.dp).height(84.dp)) {
        val step = size.width / BARS
        val width = step * 0.54f
        for (i in 0 until BARS) {
            val loud = when {
                i >= RING_BAR -> 1f
                i < from -> 0f
                else -> 0.1f + 0.42f * (i - from + 1) / (RING_BAR - from)
            }
            // Столбики разной высоты: так похоже на звук.
            val height = maxOf(width, size.height * loud * (0.6f + 0.4f * abs(sin(i * 2.1f) * cos(i * 0.83f + 1))))
            drawRoundRect(
                color = if (loud == 1f) ACCENT else if (loud > 0f) music else paper.ink.copy(alpha = 0.25f),
                topLeft = Offset((i + 0.5f) * step - width / 2, (size.height - height) / 2),
                size = Size(width, height),
                cornerRadius = CornerRadius(width / 2),
            )
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        val step = maxWidth / BARS
        if (minutes > 0) {
            // Слева от звонка тесно: подпись за минуту до него прижата к нему, а не к своему столбику.
            val tight = minutes < 4
            Mark(
                time?.minusMinutes(minutes.toLong()),
                "музыка",
                if (tight) Alignment.End else Alignment.Start,
                if (tight) Modifier.align(Alignment.TopEnd).padding(end = step * (BARS - RING_BAR) + 14.dp)
                else Modifier.offset(x = step * (RING_BAR - minutes * 3)),
            )
        }
        Mark(time, "звонок", Alignment.Start, Modifier.offset(x = step * RING_BAR))
    }
}

@Composable
private fun Mark(time: LocalTime?, word: String, side: Alignment.Horizontal, modifier: Modifier) {
    Column(modifier, horizontalAlignment = side) {
        if (time != null) Label(hhmm(time), size = 16.sp, weight = FontWeight.Bold, lineHeight = 20.sp)
        Label(word, size = 14.sp, color = LocalPaper.current.soft, lineHeight = 18.sp)
    }
}
