package com.jover.alarm.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun JoverButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    secondary: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 62.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (secondary) colors.secondaryContainer else colors.secondary,
            contentColor = if (secondary) colors.onSecondaryContainer else colors.onSecondary,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
fun AddButton(description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FloatingActionButton(
        onClick = onClick,
        modifier = modifier.size(70.dp).semantics { contentDescription = description },
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(26.dp)) {
            drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 3.dp.toPx(), StrokeCap.Round)
            drawLine(color, Offset(center.x, 0f), Offset(center.x, size.height), 3.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
fun JoverSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, dimmed: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(if (checked) 1f else 0f, label = "thumb")
    Box(
        Modifier.size(52.dp, JoverLayout.touch)
            .semantics { contentDescription = label }
            .toggleable(checked, interactionSource = null, indication = null,
                role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(52.dp, 28.dp).alpha(if (dimmed) 0.6f else 1f)) {
            drawRoundRect(
                lerp(colors.surfaceVariant, colors.secondary, position),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(center.y),
            )
            drawCircle(
                lerp(colors.outline, colors.onSecondary, position),
                radius = 10.5.dp.toPx(),
                center = Offset(center.y + position * (size.width - size.height), center.y),
            )
        }
    }
}

@Composable
fun WeekdayPicker(
    selected: Set<DayOfWeek>,
    onSelectionChange: (Set<DayOfWeek>) -> Unit,
    modifier: Modifier = Modifier,
    locale: Locale = Locale.forLanguageTag("ru"),
) {
    val colors = MaterialTheme.colorScheme
    val cell = maxOf(JoverLayout.touch, 38.dp * LocalDensity.current.fontScale)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val perRow = if (maxWidth >= cell * 7) 7 else 4
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            maxItemsInEachRow = perRow,
        ) {
            DayOfWeek.entries.forEach { day ->
                val checked = day in selected
                val name = day.getDisplayName(TextStyle.FULL, locale)
                Box(
                    Modifier.size(cell).clip(CircleShape)
                        .semantics { contentDescription = name }
                        .toggleable(checked, role = Role.Checkbox) {
                            onSelectionChange(if (it) selected + day else selected - day)
                        }
                        .padding(3.dp)
                        .background(if (checked) colors.secondary else colors.surfaceVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        day.getDisplayName(TextStyle.SHORT, locale).trimEnd('.').replaceFirstChar { it.titlecase(locale) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (checked) colors.onSecondary else colors.onSurface,
                    )
                }
            }
        }
    }
}
