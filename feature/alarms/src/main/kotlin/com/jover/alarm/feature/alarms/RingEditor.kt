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
import androidx.compose.ui.platform.LocalFocusManager
import com.jover.alarm.core.schedule.*

internal data class Source(val label: String, val highlighted: Boolean = true, val click: (() -> Unit)? = null)

@Composable
private fun RowScope.SettingName(name: String, source: Source?) {
    Column(Modifier.weight(1f)) {
        Text(name)
        if (source != null) {
            val tap = source.click
            Text(source.label, Modifier.then(if (tap == null) Modifier else Modifier.clickable(onClick = tap))
                .padding(vertical = 5.dp), style = MaterialTheme.typography.bodyMedium,
                color = if (!source.highlighted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun SettingRow(name: String, value: String, source: Source? = null, click: () -> Unit) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().clickable {
        focus.clearFocus()
        click()
    }.heightIn(min = 54.dp).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SettingName(name, source)
        Text("$value  ›", Modifier.widthIn(max = 164.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToggleRow(name: String, checked: Boolean, source: Source? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingName(name, source)
        CompositionLocalProvider(LocalRippleConfiguration provides null) {
            Switch(checked, change)
        }
    }
}

private fun duration(n: Int) = when {
    n == 0 -> "До остановки вручную"
    n % 60 == 0 -> "${n / 60} мин"
    else -> "$n с"
}

@Composable
internal fun Options(
    title: String, value: Int, choices: List<Int>, range: IntRange? = null,
    unit: String = "", format: (Int) -> String = { "$it $unit" }, source: Source? = null, update: (Int) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingRow(title, format(value), source) { open = true }
    if (open) NumberOptionsDialog(title, value, choices, range, unit, format, { open = false }, update)
}

@Composable
internal fun NumberOptionsDialog(
    title: String, value: Int, choices: List<Int>, range: IntRange?,
    unit: String, format: (Int) -> String, close: () -> Unit, update: (Int) -> Unit,
) {
    var custom by rememberSaveable { mutableStateOf("") }
    val number = custom.toIntOrNull()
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
internal fun Section(title: String, body: @Composable ColumnScope.() -> Unit) {
    Text(title, Modifier.fillMaxWidth().padding(start = 14.dp, top = 14.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    Surface(shape = MaterialTheme.shapes.large) { Column(content = body) }
}

@Composable
internal fun PersonalRingEditor(
    settings: RingSettings,
    group: AlarmGroup?,
    own: Set<Field>,
    change: (RingSettings, Set<Field>) -> Unit,
) {
    RingEditor(settings, source = { field ->
        group?.let {
            val personal = field.hasOverride(own)
            Source(if (personal) "Своё · вернуть общее" else "Как в группе", highlighted = personal) {
                val fields = if (personal) own - field.settingFields() else own + field.settingFields()
                change(settings.inherit(group.settings, fields), fields)
            }
        }
    }, cascade = group?.cascade == true) { field, updated ->
        change(updated, own + field.settingFields())
    }
}

// Keep older, independently stored fade and duration overrides readable and reset both together.
private fun Field.settingFields() = if (this == Field.RAMP) setOf(Field.FADE, Field.RAMP) else setOf(this)
internal fun Field.hasOverride(own: Set<Field>) = this in own || (this == Field.RAMP && Field.FADE in own)

@Composable
internal fun RingEditor(
    s: RingSettings,
    source: (Field) -> Source? = { null },
    cascade: Boolean = false,
    change: (Field, RingSettings) -> Unit,
) {
    Section("ЗВОНОК") {
        SoundRows(s, source, change)
        Options("Длительность", s.seconds, listOf(15, 30, 60, 120, 180, 300, 600, 0), 5..1800, "с", ::duration, source = source(Field.DURATION)) {
            change(Field.DURATION, s.copy(seconds = it))
        }
        if (s.seconds == 0) Text("Долгий звонок может разрядить батарею. Для автоповтора задайте длительность.",
            Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
        if (s.tone != "silent") {
            Options(if (cascade) "Нарастание вне каскада" else "Нарастание",
                if (s.fade) s.fadeSeconds else 0, listOf(0, 5, 10, 15, 20, 30, 60), 1..900, "с",
                format = { if (it == 0) "Сразу" else "$it с" }, source = source(Field.RAMP)) {
                change(Field.RAMP, s.copy(fade = it > 0, fadeSeconds = if (it > 0) it else s.fadeSeconds))
            }
            if (s.fade) {
                Options(if (cascade) "Старт вне каскада" else "Начальный уровень",
                    s.startPercent, (10..90 step 10).toList(), unit = "%", source = source(Field.START)) {
                    change(Field.START, s.copy(startPercent = it))
                }
                if (s.rampMillis < s.fadeSeconds * 1000L)
                    Text("С учётом длительности · ${s.rampMillis / 1000.0} с", Modifier.padding(14.dp))
            }
        }
    }
    Section("ПОВТОРЫ") {
        ToggleRow("Отложить", s.snooze, source = source(Field.SNOOZE)) { change(Field.SNOOZE, s.copy(snooze = it)) }
        val auto = s.autoEnabled && s.seconds > 0
        if (s.seconds > 0) ToggleRow("Автоповтор", auto, source = source(Field.AUTO)) { change(Field.AUTO, s.copy(autoEnabled = it)) }
        if (s.snooze || auto) Options("Интервал", s.minutes, listOf(1, 3, 5, 10, 15, 20, 30), 1..1440, "мин", source = source(Field.MINUTES)) {
            change(Field.MINUTES, s.copy(minutes = it))
        }
        if (s.snooze) Options("Откладывания", s.limit, listOf(1, 2, 3, 5, 0),
            format = { if (it == 0) "Без лимита" else it.toString() }, source = source(Field.LIMIT)) { change(Field.LIMIT, s.copy(limit = it)) }
        if (auto) Options("Автоповторы", s.auto.coerceAtLeast(1), listOf(1, 2, 3, 5), source = source(Field.AUTO_LIMIT)) { change(Field.AUTO_LIMIT, s.copy(auto = it)) }
    }
}
