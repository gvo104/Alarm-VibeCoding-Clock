package com.jover.alarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jover.alarm.core.designsystem.*
import java.time.LocalTime

@Composable
internal fun SampleEditor(
    group: String,
    initial: SampleAlarm?,
    onClose: () -> Unit,
    onSave: (SampleAlarm) -> Unit,
) {
    val alarm = initial ?: SampleAlarm(LocalTime.of(7, 30))
    var hours by rememberSaveable { mutableStateOf(alarm.time.hour.toString().padStart(2, '0')) }
    var minutes by rememberSaveable { mutableStateOf(alarm.time.minute.toString().padStart(2, '0')) }
    var days by remember { mutableStateOf(alarm.days) }
    val hour = hours.toIntOrNull()
    val minute = minutes.toIntOrNull()

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(12.dp),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(vertical = 18.dp, horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Демо · $group", style = MaterialTheme.typography.titleLarge)
                Row(
                    Modifier.widthIn(max = 290.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NumberField("Часы", hours, Modifier.weight(1f)) { hours = it }
                    Text(":", style = MaterialTheme.typography.titleLarge)
                    NumberField("Минуты", minutes, Modifier.weight(1f)) { minutes = it }
                }
                WeekdayPicker(days, onSelectionChange = { days = it })
                if (hour != null && hour in 0..23 && minute != null && minute in 0..59) {
                    JoverButton("Сохранить", onClick = {
                        onSave(alarm.copy(time = LocalTime.of(hour, minute), days = days))
                    })
                } else {
                    Text("Введите время от 00:00 до 23:59")
                }
                TextButton(onClick = onClose) { Text("Отмена") }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        modifier = modifier,
        onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) onChange(it) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.titleLarge,
        label = { Text(label) },
        singleLine = true,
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
