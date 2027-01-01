package com.jover.alarm.feature.alarms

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
                ScheduleFields(draft.days, if (showLabel) draft.date ?: date else null) { days, chosen ->
                    draft = draft.copy(days = days, date = chosen)
                }
                if (showLabel) {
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
