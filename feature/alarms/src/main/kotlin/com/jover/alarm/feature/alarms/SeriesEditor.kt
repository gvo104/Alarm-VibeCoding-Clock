package com.jover.alarm.feature.alarms

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jover.alarm.core.designsystem.JoverButton
import com.jover.alarm.core.designsystem.JoverLayout
import com.jover.alarm.core.schedule.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun alarmCount(n: Int): String {
    val noun = when {
        n % 100 in 11..14 -> "будильников"
        n % 10 == 1 -> "будильник"
        n % 10 in 2..4 -> "будильника"
        else -> "будильников"
    }
    return "$n $noun"
}

private enum class Picker { COUNT, INTERVAL, GROUP }

@Composable
internal fun SeriesEditor(
    state: HomeState,
    initialGroup: String?,
    close: () -> Unit,
    create: (SeriesPreview) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    var draft by rememberSaveable {
        val nextHour = state.now.atZone(zone).toLocalTime().plusHours(1).withMinute(0).withSecond(0).withNano(0)
        mutableStateOf(AlarmSeries(start = nextHour, groupId = initialGroup))
    }
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    val dismiss = { picker = null }
    val saving = state.seriesStatus is SeriesStatus.Saving || state.seriesStatus is SeriesStatus.Saved
    val cancel = { if (!saving) close() }
    BackHandler(onBack = cancel)
    val group = state.groups.find { it.id == draft.groupId }
    val settings = draft.ringSettings(group)
    var expanded by rememberSaveable { mutableStateOf(false) }
    val preview = remember(draft, state.alarms, state.now, zone) { draft.preview(state.alarms, state.now, zone) }
    val error = when {
        draft.groupId != null && group == null -> "Выберите другую группу"
        preview.error == SeriesError.PAST -> "Выберите будущую дату начала"
        preview.error == SeriesError.TOO_LONG -> "Серия должна быть короче суток. Уменьшите количество или интервал."
        preview.missing.isEmpty() -> "Все будильники уже есть"
        !settings.audible -> "Выберите мелодию или включите вибрацию"
        else -> null
    }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = JoverLayout.maxWidth).fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Серия будильников", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = cancel) { Text("Отмена", color = colors.onSurfaceVariant) }
            }
            Column(
                Modifier.weight(1f).widthIn(max = JoverLayout.maxWidth).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = JoverLayout.page),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                TimeWheels(draft.start, compact = true) { draft = draft.copy(start = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Parameter("Количество", draft.count.toString(), Modifier.weight(1f)) { picker = Picker.COUNT }
                    Parameter("Интервал", "${draft.intervalMinutes} мин", Modifier.weight(1f)) { picker = Picker.INTERVAL }
                }
                ScheduleFields(draft.days, draft.date ?: preview.rows.firstOrNull()?.date ?: state.now.atZone(zone).toLocalDate()) { days, date ->
                    draft = draft.copy(days = days, date = date)
                }
                if (state.groups.isNotEmpty() || draft.groupId != null) {
                    Surface(shape = MaterialTheme.shapes.large) {
                        SettingRow("Группа", group?.name ?: "Без группы") { picker = Picker.GROUP }
                    }
                }
                if (group?.enabled == false) {
                    Text("Группа на паузе. Звонки не назначатся до её включения.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
                Surface(shape = MaterialTheme.shapes.large) {
                    val summary = when {
                        group != null && draft.personal.isEmpty() -> "Как в группе"
                        else -> settings.toneName.ifBlank { "Системная" }
                    }
                    SettingRow("Звонок и повторы", if (expanded) "Свернуть" else summary) { expanded = !expanded }
                }
                if (expanded) {
                    Text("Только для новых будильников серии. После создания каждый можно изменить отдельно.",
                        Modifier.padding(horizontal = 14.dp), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                    PersonalRingEditor(settings, group, draft.personal) { updated, fields ->
                        draft = draft.copy(settings = updated, personal = fields)
                    }
                }
                if (preview.rows.isNotEmpty()) SeriesList(preview)
                Spacer(Modifier.height(6.dp))
            }
            if (state.seriesStatus == SeriesStatus.Stale) Text(
                "Расписание изменилось. Проверьте обновлённый список.",
                Modifier.padding(horizontal = 16.dp), color = colors.primary,
            )
            when {
                saving -> Text("Сохраняем…", Modifier.padding(18.dp))
                error != null -> Text(error, Modifier.padding(16.dp), color = colors.primary)
                else -> JoverButton("Создать ${alarmCount(preview.missing.size)}",
                    onClick = { create(preview) },
                    modifier = Modifier.widthIn(max = JoverLayout.maxWidth).padding(12.dp))
            }
        }
    }
    when (picker) {
        Picker.COUNT -> NumberOptionsDialog("Количество", draft.count, listOf(2, 3, 4, 5, 6, 8, 10),
            AlarmSeries.COUNTS, "", Int::toString, dismiss) { draft = draft.copy(count = it) }
        Picker.INTERVAL -> NumberOptionsDialog("Интервал", draft.intervalMinutes, listOf(1, 3, 5, 10, 15, 20, 30, 60),
            AlarmSeries.INTERVALS, "мин", { "$it мин" }, dismiss) { draft = draft.copy(intervalMinutes = it) }
        Picker.GROUP -> AlertDialog(onDismissRequest = dismiss, title = { Text("Группа") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (choice in listOf(null) + state.groups) {
                    TextButton(onClick = { draft = draft.copy(groupId = choice?.id); dismiss() }) {
                        Text(choice?.name ?: "Без группы")
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = dismiss) { Text("Отмена") } })
        null -> Unit
    }
}

@Composable
private fun Parameter(label: String, value: String, modifier: Modifier, edit: () -> Unit) {
    Surface(onClick = edit, modifier = modifier, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))

@Composable
private fun SeriesList(preview: SeriesPreview) {
    val colors = MaterialTheme.colorScheme
    val skipped = preview.rows.size - preview.missing.size
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text("ПРЕДПРОСМОТР", style = MaterialTheme.typography.labelMedium, color = colors.primary)
        if (skipped > 0) Text("Уже есть · $skipped", style = MaterialTheme.typography.labelMedium)
    }
    Surface(shape = MaterialTheme.shapes.large) {
        Column {
            for ((index, slot) in preview.rows.withIndex()) {
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp), thickness = .5.dp)
                if (index > 0 && slot.time < preview.rows[index - 1].time) {
                    Text("Следующий день", Modifier.padding(start = 14.dp, top = 8.dp),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
                val existing = slot.existing.isNotEmpty()
                val color = if (existing) colors.onSurfaceVariant else colors.onSurface
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Canvas(Modifier.size(7.dp)) { drawCircle(if (existing) colors.outlineVariant else colors.primary) }
                    Text(slot.time.toString(), style = MaterialTheme.typography.titleLarge, color = color)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(slot.date?.format(dateFormat) ?: slot.days.summary(),
                            style = MaterialTheme.typography.bodyMedium, color = color)
                        if (existing) {
                            val enabled = slot.existing.count { it.enabled }
                            val status = when {
                                slot.existing.size > 1 -> "включено $enabled из ${slot.existing.size}"
                                enabled > 0 -> "включён"
                                else -> "выключен"
                            }
                            Text("Уже есть · $status", style = MaterialTheme.typography.bodyMedium, color = color)
                        }
                    }
                }
            }
        }
    }
    if (skipped > 0) Text("Существующие будильники останутся без изменений.",
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
}
