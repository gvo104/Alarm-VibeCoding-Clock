package com.jover.alarm

import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.jover.alarm.core.designsystem.*
import com.jover.alarm.core.schedule.Alarm
import com.jover.alarm.feature.alarms.AlarmEditor
import java.time.LocalTime

@Composable
internal fun SampleEditor(
    group: String,
    initial: SampleAlarm?,
    onClose: () -> Unit,
    onSave: (SampleAlarm) -> Unit,
) {
    val sample = initial ?: SampleAlarm(LocalTime.of(7, 30))
    AlarmEditor(
        title = "Демо · $group",
        alarm = remember { Alarm(sample.time, sample.days) },
        onClose = onClose,
        onSave = { onSave(sample.copy(time = it.time, days = it.days)) },
        showLabel = false,
    )
}

@Composable
internal fun SampleRinging(group: SampleGroup, alarm: SampleAlarm, onClose: (String) -> Unit) {
    val day = alarm.days.minOrNull() ?: java.time.DayOfWeek.MONDAY
    val remaining = group.alarms.filter {
        it.checked && it.time > alarm.time && (day in it.days || it.days.isEmpty() && day == java.time.DayOfWeek.MONDAY)
    }
    val count = remaining.size
    val noun = when {
        count % 100 in 11..14 -> "звонков"
        count % 10 == 1 -> "звонок"
        count % 10 in 2..4 -> "звонка"
        else -> "звонков"
    }
    val skipLabel = "Пропустить ещё $count $noun сегодня"
    var confirm by remember { mutableStateOf(false) }
    val skip = { onClose("Демо · Остальные звонки пропущены") }
    RingingLayout(
        title = group.name,
        time = alarm.time,
        label = "Подъём",
        detail = remaining.firstOrNull()?.let { "Следующий в группе в ${it.time}" },
    ) {
        JoverButton("Отложить на 10 мин", onClick = { onClose("Демо · Отложено до ${alarm.time.plusMinutes(10)}") })
        JoverButton("Остановить", onClick = { onClose("Демо · Звонок остановлен") }, secondary = true)
        if (count > 0) HoldToSkip(
            label = skipLabel,
            hint = "Удерживайте 1 секунду",
            onComplete = skip,
            onAccessibleClick = { confirm = true },
        )
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("$skipLabel?") },
            confirmButton = { TextButton(onClick = skip) { Text("Пропустить") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
        )
    }
}
