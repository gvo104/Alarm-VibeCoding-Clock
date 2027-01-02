package com.jover.alarm.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun NextAlarmCard(
    heading: String,
    time: LocalTime?,
    detail: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column(
            Modifier.then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Canvas(Modifier.size(14.dp)) { drawCircle(colors.primary) }
                Text(heading, style = MaterialTheme.typography.titleMedium)
            }
            if (time != null) DotClock(time, Modifier.widthIn(max = 246.dp))
            Text(detail, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun AlarmGroupCard(
    title: String,
    status: String?,
    enabled: Boolean,
    expanded: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val angle by animateFloatAsState(if (expanded) 90f else 0f, label = "expand")
    val color = MaterialTheme.colorScheme.onSurface
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).clickable(role = Role.Button, onClick = onExpand)
                        .heightIn(min = 64.dp).padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Canvas(Modifier.padding(top = 5.dp).size(20.dp).rotate(angle)) {
                        val stroke = 2.5.dp.toPx()
                        val tip = Offset(size.width * .72f, center.y)
                        drawLine(color, Offset(size.width * .32f, size.height * .12f), tip, stroke, StrokeCap.Round)
                        drawLine(color, Offset(size.width * .32f, size.height * .88f), tip, stroke, StrokeCap.Round)
                    }
                    Column(Modifier.align(Alignment.CenterVertically)) {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        if (status != null) {
                            Spacer(Modifier.height(3.dp))
                            Text(status, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                JoverSwitch(title, enabled, onEnabledChange)
            }
            AnimatedVisibility(visible = expanded) {
                Column(Modifier.padding(horizontal = JoverLayout.inset).padding(bottom = 6.dp)) {
                    content()
                }
            }
        }
    }
}

private val rowFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

@Composable
fun AlarmRow(
    time: LocalTime,
    days: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    name: String = "",
    divider: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val label = rowFormat.format(time)
    val color = if (checked && !paused) colors.onSurface else colors.outline
    Column(modifier) {
        if (divider) HorizontalDivider(thickness = .5.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(
                Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick)
                    .heightIn(min = 64.dp).padding(vertical = 8.dp, horizontal = 2.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                val stacked = maxWidth < 220.dp || LocalDensity.current.fontScale > 1.15f
                val timeStyle = if (maxWidth < 100.dp * LocalDensity.current.fontScale) {
                    MaterialTheme.typography.titleLarge
                } else MaterialTheme.typography.headlineMedium
                if (stacked || name.isNotEmpty()) {
                    Column {
                        Text(label, style = timeStyle, color = color)
                        Text(
                            if (name.isBlank()) days else "$days · $name",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (checked && !paused) colors.onSurfaceVariant else color,
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.width(132.dp), style = timeStyle, color = color)
                        Text(days, style = MaterialTheme.typography.bodyMedium, color = color)
                    }
                }
            }
            JoverSwitch(if (name.isBlank()) label else "$label · $name", checked, onCheckedChange, dimmed = paused)
        }
    }
}
