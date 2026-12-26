package io.github.emptinessok.smena.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Две главные вкладки. */
enum class Tab(val route: String, val title: String, val icon: String) {
    ALARMS("home", "Будильник", Icons.BELL),
    SHIFTS("shifts", "Смены", Icons.LOOP),
}

/** Переключатель вкладок на «земле» внизу экрана. */
@Composable
fun Tabs(active: Tab, onSelect: (Tab) -> Unit, compact: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Tab.entries.forEach { tab ->
            val on = tab == active
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = if (compact) 52.dp else 62.dp)
                    .clip(CircleShape)
                    .background(if (on) GROUND_INK.copy(alpha = 0.18f) else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab) { onSelect(tab) }
                    .alpha(if (on) 1f else 0.72f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineIcon(tab.icon, GROUND_INK, size = 22.dp, stroke = 2.2f)
                Spacer(Modifier.width(10.dp))
                Label(tab.title, size = 16.sp, weight = if (on) FontWeight.Bold else FontWeight.Medium, color = GROUND_INK, maxLines = 1)
            }
        }
    }
}
