package com.jover.alarm.feature.alarms

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import com.jover.alarm.core.schedule.*

@Composable
internal fun Membership(
    draft: Alarm,
    groups: List<AlarmGroup>,
    existing: Boolean,
    update: (Alarm) -> Unit,
    save: (Alarm) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var copying by rememberSaveable { mutableStateOf(false) }
    val current = groups.find { it.id == draft.groupId }
    Surface(shape = MaterialTheme.shapes.large) {
        Column {
            SettingRow("Группа", current?.name ?: "Без группы") { copying = false; open = true }
            if (existing) SettingRow("Создать копию", "Выбрать группу") { copying = true; open = true }
        }
    }
    if (!open) return
    var keep by rememberSaveable { mutableStateOf(false) }
    val close = { open = false }
    AlertDialog(onDismissRequest = close,
        title = { Text(if (copying) "Куда скопировать?" else "Группа") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (copying) Text("Копия сохранится выключенной. Оригинал останется без изменений.")
                if (!copying && current?.enabled == false)
                    Text("При выходе из группы будильник останется выключенным. Его можно включить отдельно.")
                ToggleRow("Сохранить свои", keep) { keep = it }
                Text(if (keep) "Все текущие параметры станут личными." else "Будут применены настройки выбранной группы.",
                    style = MaterialTheme.typography.bodyMedium)
                for (target in listOf(null) + groups) {
                    TextButton(onClick = {
                        val joined = draft.join(target, keep)
                        when {
                            copying -> save(joined.independentCopy())
                            current == target -> Unit
                            current?.enabled == false -> update(joined.copy(enabled = false))
                            else -> update(joined)
                        }
                        close()
                    }) { Text(target?.name ?: "Без группы") }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Отмена") } },
    )
}
