package io.github.emptinessok.smena.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.emptinessok.smena.core.WEEKDAYS_SHORT
import io.github.emptinessok.smena.core.monthGrid
import io.github.emptinessok.smena.core.monthTitle
import java.time.LocalDate
import java.time.YearMonth

/** Месяц с листанием стрелками и свайпом. Что рисовать в клетке, решает экран. */
@Composable
fun MonthView(
    month: YearMonth,
    onMonth: (YearMonth) -> Unit,
    cell: @Composable (LocalDate) -> Unit,
) {
    val current by rememberUpdatedState(month)
    val change by rememberUpdatedState(onMonth)
    Column(
        Modifier.fillMaxWidth().pointerInput(Unit) {
            var dragged = 0f
            detectHorizontalDragGestures(
                onDragStart = { dragged = 0f },
                onDragEnd = {
                    if (dragged > 56.dp.toPx()) change(current.minusMonths(1))
                    if (dragged < -56.dp.toPx()) change(current.plusMonths(1))
                },
            ) { _, amount -> dragged += amount }
        },
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(Icons.BACK, "Прошлый месяц") { onMonth(month.minusMonths(1)) }
            Label(
                monthTitle(month),
                Modifier.weight(1f),
                size = 20.sp,
                weight = FontWeight.Bold,
                align = TextAlign.Center,
            )
            RoundIconButton(Icons.FORWARD, "Следующий месяц") { onMonth(month.plusMonths(1)) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            WEEKDAYS_SHORT.forEach {
                Label(
                    it,
                    Modifier.weight(1f),
                    size = 13.sp,
                    weight = FontWeight.SemiBold,
                    color = LocalPaper.current.soft,
                    align = TextAlign.Center,
                )
            }
        }
        monthGrid(month).chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                week.forEach { date ->
                    Box(Modifier.weight(1f).height(60.dp), contentAlignment = Alignment.Center) {
                        if (date != null) cell(date)
                    }
                }
            }
        }
    }
}
