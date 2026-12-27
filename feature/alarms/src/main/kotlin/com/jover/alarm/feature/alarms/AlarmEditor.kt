package com.jover.alarm.feature.alarms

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
import com.jover.alarm.core.schedule.Alarm
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

fun Set<DayOfWeek>.summary(): String = when {
    isEmpty() -> "Один раз"
    size == 7 -> "Ежедневно"
    this == DayOfWeek.entries.take(5).toSet() -> "Пн–Пт"
    this == setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) -> "Сб–Вс"
    else -> sorted().joinToString(", ") {
        it.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("ru")).trimEnd('.').replaceFirstChar(Char::titlecase)
    }
}

@Composable
fun AlarmEditor(
    title: String,
    alarm: Alarm,
    onClose: () -> Unit,
    onSave: (Alarm) -> Unit,
    onDelete: (() -> Unit)? = null,
    showLabel: Boolean = true,
) {
    var hours by rememberSaveable { mutableStateOf(alarm.time.hour.toString().padStart(2, '0')) }
    var minutes by rememberSaveable { mutableStateOf(alarm.time.minute.toString().padStart(2, '0')) }
    var days by rememberSaveable { mutableStateOf(alarm.days.toList()) }
    var label by rememberSaveable { mutableStateOf(alarm.label) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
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
                Text(title, style = MaterialTheme.typography.titleLarge)
                Row(
                    Modifier.widthIn(max = 290.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NumberField("Часы", hours, Modifier.weight(1f)) { hours = it }
                    Text(":", style = MaterialTheme.typography.titleLarge)
                    NumberField("Минуты", minutes, Modifier.weight(1f)) { minutes = it }
                }
                if (showLabel) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Подпись") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                Text(days.toSet().summary(), style = MaterialTheme.typography.bodyLarge)
                WeekdayPicker(days.toSet(), onSelectionChange = { days = it.toList() })
                if (hour != null && hour in 0..23 && minute != null && minute in 0..59) {
                    JoverButton("Сохранить", onClick = {
                        onSave(alarm.copy(time = LocalTime.of(hour, minute), days = days.toSet(), label = label.trim()))
                    })
                } else {
                    Text("Введите время от 00:00 до 23:59")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)) {
                    TextButton(onClick = onClose) { Text("Отмена", color = MaterialTheme.colorScheme.onSurface) }
                    if (onDelete != null) {
                        TextButton(onClick = { confirmDelete = true }) { Text("Удалить") }
                    }
                }
            }
        }
    }
    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить будильник на ${alarm.time}?") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = onDelete) { Text("Удалить будильник") }
                    TextButton(onClick = { confirmDelete = false }) {
                        Text("Отмена", color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            },
        )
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
