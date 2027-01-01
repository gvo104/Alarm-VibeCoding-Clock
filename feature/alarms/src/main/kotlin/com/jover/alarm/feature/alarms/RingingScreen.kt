package com.jover.alarm.feature.alarms

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.designsystem.HoldToSkip
import com.jover.alarm.core.designsystem.JoverButton
import com.jover.alarm.core.designsystem.RingingLayout
import com.jover.alarm.core.schedule.AlarmEvent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun skipLabel(count: Int, cascade: Boolean): String {
    val noun = when {
        count % 100 in 11..14 -> "звонков"
        count % 10 == 1 -> "звонок"
        count % 10 in 2..4 -> "звонка"
        else -> "звонков"
    }
    val scope = if (cascade) "каскада" else "сегодня"
    return "Пропустить ещё $count $noun $scope"
}

@Composable
fun RingingScreen(
    ringing: AlarmState.Ringing,
    onSnooze: (AlarmEvent) -> Unit,
    onStop: (AlarmEvent) -> Unit,
    onSkip: (AlarmState.Ringing) -> Unit,
) = key(ringing.event) {
    val zone = ZoneId.systemDefault()
    val time = Instant.ofEpochMilli(ringing.at).atZone(zone)
    val schedule = ringing.schedule
    val cascade = ringing.plan.step != null
    val detail = buildList {
        if (ringing.waiting.isNotEmpty()) add("В очереди — " + ringing.waiting.joinToString())
        schedule.next?.atZone(zone)?.let { next ->
            val where = when {
                cascade && schedule.count > 0 -> " в каскаде"
                ringing.group != null -> " в группе"
                else -> ""
            }
            val day = when (next.toLocalDate()) {
                time.toLocalDate() -> ""
                time.toLocalDate().plusDays(1) -> " завтра"
                else -> next.format(DateTimeFormatter.ofPattern(" dd.MM"))
            }
            add("Следующий$where$day в ${next.format(DateTimeFormatter.ofPattern("HH:mm"))}")
        }
    }.joinToString("\n").ifBlank { null }
    RingingLayout(
        title = ringing.group ?: ringing.title,
        time = time.toLocalTime(),
        label = ringing.plan.alarm.label.takeIf { ringing.group != null && it.isNotBlank() },
        detail = detail,
    ) {
        if (ringing.canSnooze) JoverButton("Отложить на ${ringing.plan.alarm.settings.minutes} мин",
            onClick = { onSnooze(ringing.event) })
        JoverButton(stringResource(R.string.alarm_stop), onClick = { onStop(ringing.event) }, secondary = ringing.canSnooze)
        if (schedule.count > 0) key(schedule.targets) {
            var confirm by remember { mutableStateOf(false) }
            val label = skipLabel(schedule.count, cascade)
            HoldToSkip(label, "Удерживайте 1 секунду",
                onComplete = { onSkip(ringing) }, onAccessibleClick = { confirm = true })
            if (confirm) AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("$label?") },
                confirmButton = { TextButton(onClick = { onSkip(ringing) }) { Text("Пропустить") } },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
            )
        }
    }
}
