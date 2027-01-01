package com.jover.alarm.feature.alarms

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jover.alarm.core.designsystem.WeekdayPicker
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleFields(
    selected: Set<DayOfWeek>,
    date: LocalDate?,
    change: (Set<DayOfWeek>, LocalDate?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var choosing by rememberSaveable { mutableStateOf(false) }
    val close = { choosing = false }
    WeekdayPicker(selected, { change(it, null) })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        val days = DayOfWeek.entries
        for ((name, group) in listOf("Будни" to days.take(5), "Выходные" to days.takeLast(2), "Каждый день" to days)) {
            val checked = selected == group.toSet()
            Surface(onClick = {
                change(if (checked) emptySet() else group.toSet(), null)
            }, shape = MaterialTheme.shapes.large,
                color = if (checked) colors.secondary else colors.surface) {
                Text(name, Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                    color = if (checked) colors.onSecondary else colors.onSurface,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (selected.isEmpty() && date != null) {
        val format = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru"))
        Surface(shape = MaterialTheme.shapes.large) {
            SettingRow("Один раз", date.format(format)) { choosing = true }
        }
    }
    if (choosing && date != null) RussianCalendar {
        val picker = rememberDatePickerState(initialSelectedDateMillis = date.toEpochDay() * 86400000L)
        DatePickerDialog(onDismissRequest = close, confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let {
                    change(emptySet(), LocalDate.ofEpochDay(it / 86400000L))
                    close()
                }
            }) { Text("Выбрать") }
        }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } }) {
            DatePicker(picker, showModeToggle = false, title = null, headline = {
                val chosen = picker.selectedDateMillis?.let { LocalDate.ofEpochDay(it / 86400000L) }
                val format = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru"))
                Text(chosen?.format(format) ?: "Выберите дату",
                    Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge)
            })
        }
    }
}

@Composable
private fun RussianCalendar(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val current = LocalConfiguration.current
    val localized = remember(context, current) {
        context.createConfigurationContext(Configuration(current).apply { setLocale(Locale.forLanguageTag("ru-RU")) })
    }
    CompositionLocalProvider(
        LocalContext provides localized,
        LocalConfiguration provides localized.resources.configuration,
        content = content,
    )
}
