package com.jover.alarm.feature.alarms

import androidx.compose.foundation.clickable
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
import com.jover.alarm.core.schedule.*

@Composable
internal fun SettingRow(name: String, value: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).heightIn(min = 54.dp).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        Text("$value  ›", Modifier.widthIn(max = 164.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ToggleRow(name: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        Switch(checked, change)
    }
}

private fun duration(n: Int) = when {
    n == 0 -> "До остановки вручную"
    n % 60 == 0 -> "${n / 60} мин"
    else -> "$n с"
}

@Composable
private fun Options(
    title: String, value: Int, choices: List<Int>, range: IntRange? = null,
    unit: String = "", format: (Int) -> String = { "$it $unit" }, update: (Int) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingRow(title, format(value)) { open = true }
    if (!open) return
    var custom by rememberSaveable { mutableStateOf("") }
    val number = custom.toIntOrNull()
    val close = { open = false }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                choices.forEach { n ->
                    FilterChip(n == value, { update(n); close() }, { Text(format(n)) })
                }
            }
            if (range != null) OutlinedTextField(custom,
                { if (it.length <= 5 && it.all(Char::isDigit)) custom = it },
                label = { Text("Своё · ${range.first}–${range.last} $unit") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
        }
    }, confirmButton = {
        if (range != null) TextButton(onClick = { number?.let(update); close() },
            enabled = number != null && number in range) { Text("Применить") }
    }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}

@Composable
private fun Section(title: String, body: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.fillMaxWidth().padding(start = 14.dp, top = 14.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    Surface(shape = MaterialTheme.shapes.large) { Column(content = body) }
}

@Composable
internal fun RingEditor(s: RingSettings, change: (RingSettings) -> Unit) {
    Section("ЗВОНОК") {
        SoundRows(s, change)
        Options("Длительность", s.seconds, listOf(15, 30, 60, 120, 180, 300, 600, 0), 5..1800, "с", ::duration) {
            change(s.copy(seconds = it))
        }
        if (s.seconds == 0) Text("Долгий звонок может разрядить батарею. Для автоповтора задайте длительность.",
            Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
        if (s.tone != "silent") {
            ToggleRow("Нарастание", s.fade) { change(s.copy(fade = it)) }
            if (s.fade) {
                Options("Начальный уровень", s.startPercent, (10..90 step 10).toList(), unit = "%") {
                    change(s.copy(startPercent = it))
                }
                Options("Время нарастания", s.fadeSeconds, listOf(5, 10, 15, 20, 30, 60), 1..900, "с") {
                    change(s.copy(fadeSeconds = it))
                }
                if (s.rampMillis < s.fadeSeconds * 1000L)
                    Text("С учётом длительности · ${s.rampMillis / 1000.0} с", Modifier.padding(14.dp))
            }
        }
    }
    Section("ПОВТОРЫ") {
        ToggleRow("Отложить", s.snooze) { change(s.copy(snooze = it)) }
        val auto = s.auto > 0 && s.seconds > 0
        if (s.seconds > 0) ToggleRow("Автоповтор", auto) { change(s.copy(auto = if (it) 1 else 0)) }
        if (s.snooze || auto) Options("Интервал", s.minutes, listOf(1, 3, 5, 10, 15, 20, 30), 1..1440, "мин") {
            change(s.copy(minutes = it))
        }
        if (s.snooze) Options("Откладывания", s.limit, listOf(1, 2, 3, 5, 0),
            format = { if (it == 0) "Без лимита" else it.toString() }) { change(s.copy(limit = it)) }
        if (auto) Options("Автоповторы", s.auto, listOf(1, 2, 3, 5)) { change(s.copy(auto = it)) }
    }
}
