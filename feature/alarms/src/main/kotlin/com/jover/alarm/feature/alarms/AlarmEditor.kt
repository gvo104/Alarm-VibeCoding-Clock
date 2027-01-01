package com.jover.alarm.feature.alarms

import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jover.alarm.core.designsystem.*
import com.jover.alarm.core.schedule.*
import java.time.*
import java.time.format.DateTimeFormatter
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditor(
    title: String,
    alarm: Alarm,
    onClose: () -> Unit,
    onSave: (Alarm) -> Unit,
    onDelete: (() -> Unit)? = null,
    showLabel: Boolean = true,
    groups: List<AlarmGroup> = emptyList(),
    plans: List<AlarmPlan> = emptyList(),
) {
    var draft by rememberSaveable { mutableStateOf(alarm) }
    var modal by rememberSaveable { mutableStateOf("") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val close = { modal = "" }
    val back = { if (draft != alarm) modal = "discard" else onClose() }
    BackHandler(onBack = back)
    val zone = ZoneId.systemDefault()
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Instant.now()
            kotlinx.coroutines.delay(60_000 - now.toEpochMilli() % 60_000)
        }
    }
    val next = draft.copy(enabled = true).planAfter(now, zone).nextAt!!
    val date = next.atZone(zone).toLocalDate()
    val expired = draft.enabled && draft.date != null && date != draft.date
    val group = groups.find { it.id == draft.groupId }
    val step = group?.let {
        val candidate = if (draft == alarm) plans.firstOrNull { it.alarm.id == draft.id } else null
        it.steps(plans.filterNot { p -> p.alarm.id == draft.id } + (candidate ?: draft.planAfter(now, zone)))[draft.id]
    }
    val error = when {
        expired -> "Выберите будущую дату или время"
        draft.enabled && !draft.settings.audible -> "Выберите мелодию или включите вибрацию"
        else -> null
    }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = JoverLayout.maxWidth).fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = back) { Text("Отмена", color = colors.onSurfaceVariant) }
            }
            Column(
                Modifier.weight(1f).widthIn(max = JoverLayout.maxWidth).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TimeWheels(draft.time) { draft = draft.copy(time = it) }
                Text(when {
                    !draft.enabled -> "Выключен"
                    group?.enabled == false -> "Группа на паузе"
                    expired -> "Время уже прошло"
                    else -> nextDetail(now, next, zone)
                }, color = colors.onSurfaceVariant)
                WeekdayPicker(draft.days, { draft = draft.copy(days = it, date = null) })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    val days = DayOfWeek.entries
                    for ((name, group) in listOf("Будни" to days.take(5), "Выходные" to days.takeLast(2), "Каждый день" to days)) {
                        val checked = draft.days == group.toSet()
                        Surface(onClick = {
                            draft = draft.copy(date = null, days = if (checked) emptySet() else group.toSet())
                        }, shape = MaterialTheme.shapes.large,
                            color = if (checked) colors.secondary else colors.surface) {
                            Text(name, Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                                color = if (checked) colors.onSecondary else colors.onSurface,
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (showLabel) {
                    if (draft.days.isEmpty()) {
                        val format = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru"))
                        Surface(shape = MaterialTheme.shapes.large) {
                            SettingRow("Один раз", (draft.date ?: date).format(format)) { modal = "date" }
                        }
                    }
                    OutlinedTextField(draft.label, { draft = draft.copy(label = it) },
                        Modifier.fillMaxWidth(), singleLine = true, label = { Text("Подпись") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
                    ToggleRow("Включён", draft.enabled) { draft = draft.copy(enabled = it) }
                    if (groups.isNotEmpty()) {
                        Membership(draft, groups, onDelete != null, { draft = it }, onSave)
                    }
                    if (step != null) {
                        Text("Каскад · ${step.index + 1} из ${step.size}. Нарастанием управляет группа «${group?.name}». Личные настройки сохранятся.",
                            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    RingEditor(draft.settings, source = { field ->
                        group?.let {
                            val personal = field in draft.personal
                            Source(if (personal) "Своё · вернуть общее" else "Как в группе", highlighted = personal) {
                                val fields = if (personal) draft.personal - field else draft.personal + field
                                draft = draft.copy(personal = fields, settings = draft.settings.inherit(group.settings, fields))
                            }
                        }
                    }) { field, settings ->
                        val fields = if (group == null) emptySet() else draft.personal + field
                        draft = draft.copy(settings = settings, personal = fields)
                    }
                    if (onDelete != null) TextButton(onClick = { confirmDelete = true }) { Text("Удалить") }
                }
            }
            if (error == null) JoverButton("Сохранить", {
                onSave(draft.copy(label = draft.label.trim()))
            }, Modifier.widthIn(max = JoverLayout.maxWidth).padding(12.dp))
            else Text(error, Modifier.padding(14.dp), color = colors.primary)
        }
    }
    when (modal) {
        "date" -> RussianCalendar {
            val picker = rememberDatePickerState(initialSelectedDateMillis = (draft.date ?: date).toEpochDay() * 86400000L)
            DatePickerDialog(onDismissRequest = close, confirmButton = {
                TextButton(onClick = {
                    picker.selectedDateMillis?.let {
                        draft = draft.copy(date = LocalDate.ofEpochDay(it / 86400000L), days = emptySet())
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
        "discard" -> AlertDialog(onDismissRequest = close, title = { Text("Отменить изменения?") },
            confirmButton = { TextButton(onClick = onClose) { Text("Выйти без сохранения") } },
            dismissButton = { TextButton(onClick = close) { Text("Назад") } })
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
