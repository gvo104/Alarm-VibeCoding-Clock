package com.jover.alarm.feature.alarms

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jover.alarm.core.designsystem.JoverTheme
import com.jover.alarm.core.alarm.AlarmAccess
import com.jover.alarm.core.alarm.AlarmState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun AlarmsScreen(
    title: String,
    state: AlarmState,
    access: AlarmAccess,
    fullScreen: Boolean,
    onAction: () -> Unit,
    onSettings: () -> Unit,
) {
    if (state is AlarmState.Ringing) {
        RingingScreen(state.at, onAction)
        return
    }
    val scheduled = state as? AlarmState.Scheduled
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Column(
            modifier = Modifier.safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp,
            )
            Spacer(Modifier.height(24.dp))
            Surface(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
            ) {
                Column(Modifier.padding(24.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Canvas(Modifier.size(12.dp)) { drawCircle(colors.primary) }
                        Text(stringResource(R.string.next_alarm), style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(20.dp))
                    if (scheduled == null) EmptyTime() else AlarmTime(scheduled.at)
                    Spacer(Modifier.height(20.dp))
                    Text(
                        stringResource(if (scheduled == null) R.string.empty_alarms else R.string.alarm_test),
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            AlarmButton(if (scheduled == null) R.string.schedule_test else R.string.alarm_cancel, onAction)
            Spacer(Modifier.height(12.dp))
            val warning = when {
                access == AlarmAccess.NotificationsDisabled -> R.string.notification_warning
                access == AlarmAccess.ExactAlarmsDisabled -> R.string.exact_warning
                !fullScreen -> R.string.fullscreen_warning
                else -> null
            }
            Text(
                stringResource(warning ?: R.string.alarm_hint),
                modifier = Modifier.widthIn(max = 440.dp).padding(horizontal = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
            )
            if (warning != null) {
                TextButton(onClick = onSettings) { Text(stringResource(R.string.settings)) }
            }
        }
    }
}

@Composable
fun RingingScreen(at: Long, onStop: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.alarm_test), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            AlarmTime(at)
            Spacer(Modifier.height(48.dp))
            AlarmButton(R.string.alarm_stop, onStop)
        }
    }
}

@Composable
private fun AlarmButton(label: Int, onClick: () -> Unit) {
    Button(
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = 60.dp),
        onClick = onClick,
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun AlarmTime(at: Long) {
    val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    Text(
        time.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun EmptyTime() {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.widthIn(max = 260.dp).fillMaxWidth().height(64.dp)) {
        val step = minOf(size.width / 25, size.height / 7)
        val radius = step * 0.39f
        for (start in listOf(0, 6, 14, 20)) {
            repeat(5) { column ->
                drawCircle(color, radius, Offset((start + column + 0.5f) * step, center.y))
            }
        }
        drawCircle(color, radius, Offset(12.5f * step, center.y - 1.5f * step))
        drawCircle(color, radius, Offset(12.5f * step, center.y + 1.5f * step))
    }
}

@Preview
@Composable
private fun AlarmsPreview() {
    JoverTheme { AlarmsScreen("JoverAlarm", AlarmState.Idle, AlarmAccess.Ready, true, {}, {}) }
}
