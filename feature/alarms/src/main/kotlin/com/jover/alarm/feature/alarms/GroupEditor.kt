package com.jover.alarm.feature.alarms

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.jover.alarm.core.designsystem.*
import com.jover.alarm.core.schedule.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
internal fun GroupEditor(
    initial: AlarmGroup,
    state: HomeState,
    existing: Boolean,
    close: () -> Unit,
    save: (GroupEdit) -> Unit,
    delete: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(initial) }
    var selected by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    var removed by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    var keep by rememberSaveable { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf("") }
    val dirty = draft != initial || selected.isNotEmpty() || removed.isNotEmpty()
    val back = { if (dirty) dialog = "discard" else close() }
    BackHandler(onBack = back)
    val members = draft.orderedMembers(state)
    val retained = members.filterNot { it.alarm.id in removed }
    val additions = state.ungrouped.filter { it.alarm.id in selected }
    val included = retained.map { it.alarm } + additions.map { it.alarm.join(draft, keep) }
    val next = (retained + additions).mapNotNull { it.nextAt ?: it.pausedAt }.filter { it > state.now }.minOrNull()
    val toneChanges = (retained + additions).filter { plan ->
        val inherits = if (plan.alarm.id in selected) !keep else Field.TONE !in plan.alarm.personal
        inherits && plan.alarm.settings.tone != draft.settings.tone
    }
    val invalid = included.firstOrNull { it.enabled && !it.settings.inherit(draft.settings, it.personal).audible }
    val error = when {
        draft.name.isBlank() -> "Введите название группы"
        !draft.settings.audible -> "Выберите мелодию или включите вибрацию"
        invalid != null -> "В ${invalid.time} отключены и звук, и вибрация"
        else -> null
    }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = JoverLayout.maxWidth).fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (existing) "Группа" else "Новая группа", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = back) { Text("Отмена", color = colors.onSurfaceVariant) }
            }
            Column(Modifier.widthIn(max = JoverLayout.maxWidth).weight(1f).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(draft.name, { draft = draft.copy(name = it) }, Modifier.fillMaxWidth(),
                    label = { Text("Название группы") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
                ToggleRow("Группа включена", draft.enabled) { draft = draft.copy(enabled = it) }
                if (draft.enabled && next != null && !state.blocked) {
                    val zone = ZoneId.systemDefault()
                    val time = next.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
                    Text("$time · ${nextDetail(state.now, next, zone)}", Modifier.padding(horizontal = 14.dp))
                }
                Section("БУДИЛЬНИКИ · ${included.size}") {
                    for (plan in members) {
                        val alarm = plan.alarm
                        val id = alarm.id
                        SettingRow("${alarm.time} · ${alarm.days.summary()}",
                            if (id in removed) "Вернуть" else "Исключить") {
                            removed = if (id in removed) removed - id else removed + id
                        }
                    }
                    if (removed.isNotEmpty()) Text(if (initial.enabled) "Исключённые останутся без группы со своими настройками."
                        else "Исключённые останутся без группы выключенными.", Modifier.padding(14.dp))
                    if (state.ungrouped.isNotEmpty()) {
                        SettingRow("Добавить из списка", "Выбрано ${selected.size}") { dialog = "add" }
                        if (selected.isNotEmpty()) {
                            ToggleRow("Сохранить свои", keep) { keep = it }
                            Text(if (keep) "Параметры выбранных будильников останутся личными."
                                else "Применить настройки группы к ${additions.joinToString { it.alarm.time.toString() }}",
                                Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    } else if (members.isEmpty()) Text("После сохранения добавьте будильник из карточки группы.", Modifier.padding(16.dp))
                }
                Section("КАСКАД") {
                    ToggleRow("Каскадный подъём", draft.cascade) { draft = draft.copy(cascade = it) }
                    if (draft.cascade) {
                        CascadeRamp(draft) { draft = draft.copy(firstSeconds = it) }
                        Options("Макс. пауза", draft.gapMinutes, listOf(15, 30, 45, 60, 80, 90, 120), 1..1439, "мин") {
                            draft = draft.copy(gapMinutes = it)
                        }
                        Text("Звонки с паузой до ${draft.gapMinutes} мин между соседями образуют каскад. Одиночные звонки используют настройки ниже.",
                            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 16.dp),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                RingEditor(draft.settings, cascade = draft.cascade, source = { field ->
                    val exceptions = included.filter { field.hasOverride(it.personal) }
                    if (exceptions.isEmpty()) null else Source("Свои · ${exceptions.size} из ${included.size}") {
                        dialog = field.name
                    }
                }) { _, settings -> draft = draft.copy(settings = settings) }
                if (existing) TextButton(onClick = { dialog = "delete" }) { Text("Удалить группу") }
            }
            if (error == null && toneChanges.isNotEmpty()) {
                Text("Мелодия изменится у ${toneChanges.size} из ${included.size} · " +
                    toneChanges.joinToString(limit = 3, truncated = "…") { it.alarm.time.toString() },
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
            }
            if (error == null) JoverButton("Сохранить", {
                save(GroupEdit(draft.copy(name = draft.name.trim()), selected, keep, removed))
            }, Modifier.widthIn(max = JoverLayout.maxWidth).padding(12.dp))
            else Text(error, Modifier.padding(14.dp), color = colors.primary)
        }
    }
    val dismiss = { dialog = "" }
    when (dialog) {
        "" -> Unit
        "add" -> MemberPicker(state.ungrouped, selected, dismiss) { selected = it; dismiss() }
        "delete", "discard" -> {
            val deleting = dialog == "delete"
            AlertDialog(onDismissRequest = dismiss,
                title = { Text(if (deleting) "Удалить группу «${initial.name}»?" else "Отменить изменения?") },
                text = { if (deleting) Text(if (initial.enabled) "Будильники останутся без группы с текущими настройками."
                    else "Будильники останутся без группы выключенными.") },
                confirmButton = { TextButton(onClick = if (deleting) delete else close) {
                    Text(if (deleting) "Удалить группу" else "Выйти без сохранения")
                } },
                dismissButton = { TextButton(onClick = dismiss) { Text("Назад") } })
        }
        else -> AlertDialog(onDismissRequest = dismiss, title = { Text("Личные настройки") },
            text = {
                Text(included.filter { Field.valueOf(dialog).hasOverride(it.personal) }.joinToString("\n") {
                    val value = if (dialog == Field.TONE.name) it.settings.toneName.ifBlank { "Системная" }
                        else it.label.ifBlank { it.days.summary() }
                    "${it.time} · $value"
                }, Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = { TextButton(onClick = dismiss) { Text("Понятно") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CascadeRamp(group: AlarmGroup, change: (Int) -> Unit) {
    val seconds = group.firstSeconds
    val colors = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Нарастание первого звонка", Modifier.weight(1f))
            Text("$seconds с", color = colors.primary, style = MaterialTheme.typography.titleMedium)
        }
        CompositionLocalProvider(LocalRippleConfiguration provides null) {
            Slider(seconds.toFloat(), { change(it.roundToInt()) }, Modifier.semantics {
                contentDescription = "Нарастание первого звонка"
                stateDescription = "$seconds с"
            }, valueRange = 5f..120f)
        }
        val example = (0..2).joinToString("  →  ") { index ->
            val playback = CascadeStep(0, index, 3, seconds).applyTo(group.settings)
            val ms = playback.rampMillis
            when {
                ms == 0L -> "сразу"
                ms % 1000 == 0L -> "${ms / 1000} с"
                else -> "${ms / 1000},5 с"
            }
        }
        Text("Пример для трёх звонков", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Text(example, style = MaterialTheme.typography.titleMedium)
        if (group.settings.seconds in 1 until seconds * 2) {
            Text("Нарастание ограничено половиной длительности звонка.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun MemberPicker(plans: List<AlarmPlan>, initial: Set<String>, dismiss: () -> Unit, apply: (Set<String>) -> Unit) {
    var ids by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Без группы") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for ((alarm) in plans) {
                    val checked = alarm.id in ids
                    Row(Modifier.fillMaxWidth().clickable { ids = if (checked) ids - alarm.id else ids + alarm.id }
                        .heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null)
                        Text(listOf(alarm.time.toString(), alarm.days.summary(), alarm.label)
                            .filter(String::isNotBlank).joinToString(" · "), Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { apply(ids) }) { Text("Выбрать · ${ids.size}") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Отмена") } })
}
