package com.jover.alarm.feature.alarms

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.designsystem.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun AlarmsScreen(
    title: String,
    state: AlarmState,
    access: AlarmAccess,
    fullScreen: Boolean,
    onAction: () -> Unit,
    onSettings: () -> Unit,
    onMoveLater: (Long) -> Unit,
    onDemo: (() -> Unit)? = null,
) {
    if (state is AlarmState.Ringing) {
        RingingScreen(state.at, onAction)
        return
    }
    val scheduled = (state as? AlarmState.Scheduled)?.at?.let(::localTime)
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = JoverLayout.page, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = JoverLayout.maxWidth).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(JoverLayout.gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    title,
                    Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.headlineLarge,
                )
                NextAlarmCard(
                    heading = stringResource(R.string.next_alarm),
                    time = scheduled,
                    detail = if (scheduled == null) stringResource(R.string.empty_alarms)
                    else stringResource(R.string.scheduled_detail, scheduled.format(seconds)),
                )
                JoverButton(
                    stringResource(if (scheduled == null) R.string.schedule_test else R.string.alarm_cancel),
                    onClick = onAction,
                )
                if (state is AlarmState.Scheduled) {
                    JoverButton(
                        stringResource(R.string.alarm_move_later),
                        onClick = { onMoveLater(state.at) },
                        secondary = true,
                    )
                }
                val warning = when {
                    access == AlarmAccess.NotificationsDisabled -> R.string.notification_warning
                    access == AlarmAccess.ExactAlarmsDisabled -> R.string.exact_warning
                    !fullScreen -> R.string.fullscreen_warning
                    else -> null
                }
                Text(
                    stringResource(warning ?: R.string.alarm_hint),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = colors.onSurfaceVariant,
                )
                if (warning != null) {
                    TextButton(onClick = onSettings) { Text(stringResource(R.string.settings)) }
                }
                if (onDemo != null && scheduled == null) {
                    JoverButton(stringResource(R.string.demo), onClick = onDemo, secondary = true)
                }
            }
        }
    }
}

private val seconds = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

private fun localTime(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime()

@Composable
fun RingingScreen(at: Long, onStop: () -> Unit) {
    RingingLayout(title = stringResource(R.string.alarm_test), time = localTime(at)) {
        JoverButton(stringResource(R.string.alarm_stop), onClick = onStop)
    }
}

@Preview
@Composable
private fun AlarmsPreview() {
    JoverTheme { AlarmsScreen("JoverAlarm", AlarmState.Idle, AlarmAccess.Ready, true, {}, {}, {}) }
}
