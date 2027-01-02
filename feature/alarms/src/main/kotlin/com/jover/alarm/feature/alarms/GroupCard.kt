package com.jover.alarm.feature.alarms

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jover.alarm.core.designsystem.*
import com.jover.alarm.core.schedule.*
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Keep the sequence stable when the master switch removes Android appointments.
internal fun AlarmGroup.orderedMembers(state: HomeState): List<AlarmPlan> {
    val members = state.alarms.filter { it.alarm.groupId == id }
    if (!cascade) return members
    val zone = ZoneId.systemDefault()
    return members.sortedBy { plan ->
        plan.nextAt ?: plan.pausedAt ?: plan.alarm.copy(enabled = true).planAfter(state.now, zone).nextAt
    }
}

@Composable
internal fun GroupCard(
    group: AlarmGroup,
    state: HomeState,
    expanded: Boolean,
    expand: () -> Unit,
    configure: () -> Unit,
    undoSkip: (Long) -> Unit,
    toggle: (Boolean) -> Unit,
    add: () -> Unit,
    addSeries: () -> Unit,
    edit: (String) -> Unit,
    toggleAlarm: (Alarm, Boolean) -> Unit,
) {
    val members = group.orderedMembers(state)
    val steps = group.steps(members)
    val selected = members.count { it.alarm.enabled }
    val zone = ZoneId.systemDefault()
    val format = DateTimeFormatter.ofPattern("HH:mm")
    val next = members.mapNotNull { it.nextAt }.filter { it > state.now }.minOrNull()
    val status = when {
        !group.enabled -> "Группа выключена"
        selected == 0 -> "Нет включённых"
        state.blocked -> "Нет доступа"
        next != null -> "Далее в ${next.atZone(zone).format(format)}"
        else -> "Нет назначений"
    }
    AlarmGroupCard(group.name, "$selected из ${members.size} · $status", group.enabled, expanded, toggle, expand) {
        val positions = members.indices.filter { members[it].alarm.id in steps }
        val dates = members.map { (it.nextAt ?: it.pausedAt)?.atZone(zone)?.toLocalDate() }
        members.forEachIndexed { index, plan ->
            val alarm = plan.alarm
            val step = steps[alarm.id]
            val previous = positions.lastOrNull { it < index }?.let(members::get)
            val following = positions.firstOrNull { it > index }?.let(members::get)
            val before = previous?.let { steps[it.alarm.id] }
            val after = following?.let { steps[it.alarm.id] }
            val days = buildList {
                if (group.cascade && dates[index] != null && dates[index]?.minusDays(1) == dates.subList(0, index).lastOrNull { it != null })
                    add("Следующий день")
                add(plan.scheduleLabel(state.now, zone))
                if ((plan.skipped?.at ?: 0) > state.now.toEpochMilli()) add("Пропуск")
                if (plan.isRepeat) add("Повтор в ${plan.nextAt?.atZone(zone)?.format(format)}")
                if (alarm.personal.isNotEmpty()) {
                    val count = Field.entries.count { it != Field.FADE && it.hasOverride(alarm.personal) }
                    add("Свои · $count")
                }
            }.joinToString(" · ")
            Box(Modifier.fillMaxWidth()) {
                if (step != null) {
                    CascadeMarker(step, before?.firstAt == step.firstAt, after?.firstAt == step.firstAt, Modifier.matchParentSize())
                } else if (before != null && before.firstAt == after?.firstAt) {
                    CascadeMarker(null, true, true, Modifier.matchParentSize())
                }
                AlarmRow(alarm.time, days, alarm.enabled, { toggleAlarm(alarm, it) }, { edit(alarm.id) },
                    Modifier.fillMaxWidth().padding(start = if (steps.isEmpty()) 0.dp else 20.dp), paused = !group.enabled, name = alarm.label, divider = index != 0)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = add) { Text("＋ Будильник") }
            TextButton(onClick = addSeries) { Text("＋ Серия") }
            SettingsButton("Настроить ${group.name}", configure)
        }
    }
    val skips = members.mapNotNull { it.skipped }.filter { it.at > state.now.toEpochMilli() }
    for ((batch, events) in skips.groupBy { it.batch }) {
        val first = java.time.Instant.ofEpochMilli(events.minOf { it.at }).atZone(zone)
        val time = if (first.toLocalDate() == state.now.atZone(zone).toLocalDate()) first.format(format)
            else first.format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val suffix = if (events.size > 1) " и ещё ${events.size - 1}" else ""
            Text("Пропуск · $time$suffix", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { undoSkip(batch) }) { Text("Отменить пропуск") }
        }
    }
}

@Composable
private fun CascadeMarker(step: CascadeStep?, before: Boolean, after: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier.semantics {
        if (step != null) contentDescription = "Каскад, ${step.index + 1} из ${step.size}"
    }) {
        val x = 5.dp.toPx()
        val point = Offset(x, center.y)
        if (before) drawLine(colors.outlineVariant, Offset(x, 0f), point, 1.dp.toPx())
        if (after) drawLine(colors.outlineVariant, point, Offset(x, size.height), 1.dp.toPx())
        if (step == null) return@Canvas
        drawCircle(colors.surface, 6.dp.toPx(), point)
        drawCircle(colors.primary.copy(alpha = .35f + .65f * step.progress), 4.dp.toPx(), point)
    }
}
