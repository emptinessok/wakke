package io.github.emptinessok.smena.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private val ITEM = 72.dp

/** Барабан выбора времени: крутится с инерцией, щёлкает и вибрирует на каждом значении. */
@Composable
fun TimeWheel(initial: LocalTime, onChange: (LocalTime) -> Unit) {
    var hour by remember { mutableIntStateOf(initial.hour) }
    var minute by remember { mutableIntStateOf(initial.minute) }
    val paper = LocalPaper.current
    Box(Modifier.fillMaxWidth().height(ITEM * 3), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(ITEM).clip(RoundedCornerShape(24.dp)).background(paper.faint))
        Row(verticalAlignment = Alignment.CenterVertically) {
            WheelColumn(count = 24, value = initial.hour, name = "Часы") {
                hour = it
                onChange(LocalTime.of(hour, minute))
            }
            Label(":", Modifier.padding(horizontal = 4.dp), size = 44.sp, weight = FontWeight.Light, family = Unbounded)
            WheelColumn(count = 60, value = initial.minute, name = "Минуты") {
                minute = it
                onChange(LocalTime.of(hour, minute))
            }
        }
    }
}

@Composable
private fun WheelColumn(count: Int, value: Int, name: String, onValue: (Int) -> Unit) {
    // Список из сотен повторов: крутить можно в обе стороны без упора.
    val start = count * 500 + value
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start - 1)
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(onValue)
    val center by remember {
        derivedStateOf {
            val height = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
            val past = height > 0 && state.firstVisibleItemScrollOffset > height / 2
            state.firstVisibleItemIndex + 1 + if (past) 1 else 0
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { center }.distinctUntilChanged().drop(1).collect { index ->
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            report(index % count)
        }
    }
    LazyColumn(
        state = state,
        flingBehavior = rememberSnapFlingBehavior(state),
        modifier = Modifier
            .width(116.dp)
            .height(ITEM * 3)
            .semantics { contentDescription = "$name: ${center % count}" },
    ) {
        items(count * 1000) { index ->
            val selected = index == center
            Box(
                Modifier
                    .width(116.dp)
                    .height(ITEM)
                    .clickable(remember { MutableInteractionSource() }, indication = null) {
                        scope.launch { state.animateScrollToItem((index - 1).coerceAtLeast(0)) }
                    }
                    .graphicsLayer { alpha = if (selected) 1f else 0.32f },
                contentAlignment = Alignment.Center,
            ) {
                Label(
                    "%02d".format(index % count),
                    size = if (selected) 44.sp else 34.sp,
                    weight = FontWeight.Light,
                    family = Unbounded,
                    align = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}
