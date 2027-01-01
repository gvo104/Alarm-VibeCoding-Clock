package com.jover.alarm.feature.alarms

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.jover.alarm.core.alarm.AlarmEngine
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.designsystem.*
import com.jover.alarm.core.schedule.Alarm
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.core.schedule.AlarmEvent
import com.jover.alarm.core.schedule.AlarmGroup
import com.jover.alarm.core.schedule.GroupEdit
import com.jover.alarm.core.schedule.join
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun AlarmsScreen(
    title: String,
    state: HomeState,
    onAction: (HomeAction) -> Unit,
    onSettings: (AlarmAccess) -> Unit,
    onDemo: (() -> Unit)? = null,
) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var groupEditor by rememberSaveable { mutableStateOf<String?>(null) }
    var creatingIn by rememberSaveable { mutableStateOf<String?>(null) }
    var collapsed by rememberSaveable { mutableStateOf<Set<String>>(emptySet()) }
    var seriesOpen by rememberSaveable { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.seriesStatus) {
        val result = (state.seriesStatus as? SeriesStatus.Saved)?.result ?: return@LaunchedEffect
        creatingIn?.let { collapsed = collapsed - it }
        notice = when {
            result.paused -> "Добавлено · ${result.created}. Группа на паузе"
            result.access != AlarmAccess.Ready -> "Сохранено · ${result.created}. Проверьте разрешения"
            else -> "Будильники созданы · ${result.created}"
        }
        seriesOpen = false
        onAction(HomeAction.ResetSeries)
    }
    if (seriesOpen) {
        SeriesEditor(state, creatingIn, close = {
            seriesOpen = false
            onAction(HomeAction.ResetSeries)
        }, create = {
            creatingIn = it.series.groupId
            onAction(HomeAction.CreateSeries(it))
        })
        return
    }
    groupEditor?.let { id ->
        val initial = if (id.isEmpty()) rememberSaveable { AlarmGroup("") }
            else state.groups.find { it.id == id } ?: return@let
        val close = { groupEditor = null }
        GroupEditor(initial, state, id.isNotEmpty(), close, {
            close()
            onAction(HomeAction.SaveGroup(it))
        }, {
            close()
            onAction(HomeAction.DeleteGroup(id))
        })
        return
    }
    val colors = MaterialTheme.colorScheme
    val zone = ZoneId.systemDefault()
    val next = state.next
    val empty = state.alarms.isEmpty() && state.groups.isEmpty() && state.probe == null
    val messages = remember { SnackbarHostState() }
    LaunchedEffect(notice) {
        val text = notice ?: return@LaunchedEffect
        messages.showSnackbar(text)
        notice = null
    }
    var pending by remember { mutableStateOf<Alarm?>(null) }
    var previous by remember { mutableStateOf<Alarm?>(null) }
    val currentAction by rememberUpdatedState(onAction)
    val expected = pending
    val saved = state.alarms.find { it.alarm.id == expected?.id }
    LaunchedEffect(expected, saved, state.access, editing) {
        if (expected == null || editing != null || state.access != AlarmAccess.Ready) return@LaunchedEffect
        val at = saved?.nextAt ?: return@LaunchedEffect
        if (saved.alarm != expected && (previous?.enabled != false || saved.alarm.copy(date = null) != expected.copy(date = null))) return@LaunchedEffect
        val time = at.atZone(zone).toLocalTime().withSecond(0).withNano(0)
        val answer = messages.showSnackbar("$time · ${nextDetail(state.now, at, zone)}", "Отменить",
            duration = SnackbarDuration.Short)
        pending = null
        if (answer == SnackbarResult.ActionPerformed) {
            currentAction(previous?.let { HomeAction.Save(it) } ?: HomeAction.Delete(expected.id))
        }
    }
    if (editing == null) Surface(Modifier.fillMaxSize(), color = colors.background) {
        BoxWithConstraints(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            val emptyHeight = (maxHeight - 114.dp).coerceAtLeast(0.dp) * .72f
            Column(Modifier.widthIn(max = JoverLayout.maxWidth).fillMaxSize()) {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(JoverLayout.page),
                ) {
                    item(key = "header") {
                        HomeHeader(title, state, onSettings, onDemo, onAction)
                        Spacer(Modifier.height(JoverLayout.gap))
                        if (state.blocked || !state.fullScreen) {
                            AccessWarning(if (state.blocked) state.access else AlarmAccess.Ready, onSettings)
                            Spacer(Modifier.height(JoverLayout.gap))
                        }
                    }
                    if (empty) {
                        item(key = "empty") { EmptyAlarms(Modifier.heightIn(min = emptyHeight)) }
                    } else if (!state.blocked) {
                        item(key = "next") {
                            val at = next?.nextAt
                            val edit = next?.alarm?.id?.takeUnless { it == AlarmEngine.PROBE }
                            NextAlarmCard(
                                heading = listOfNotNull(stringResource(R.string.next_alarm),
                                    state.groups.find { it.id == next?.alarm?.groupId }?.name).joinToString(" · "),
                                time = at?.atZone(zone)?.toLocalTime(),
                                detail = if (at == null) "Нет активных будильников"
                                    else nextDetail(state.now, at, zone),
                                onClick = edit?.let { id -> { editing = id } },
                            )
                            Spacer(Modifier.height(JoverLayout.gap))
                        }
                    }
                    state.probe?.let { event ->
                        item(key = "probe") {
                            ProbeCard(event, onAction)
                            Spacer(Modifier.height(JoverLayout.gap))
                        }
                    }
                    for (group in state.groups) {
                        item(key = "group:${group.id}") {
                            GroupCard(
                                group, state, group.id !in collapsed,
                                expand = {
                                    collapsed = if (group.id in collapsed) collapsed - group.id else collapsed + group.id
                                },
                                configure = { groupEditor = group.id },
                                toggle = { onAction(HomeAction.SaveGroup(GroupEdit(group.copy(enabled = it)))) },
                                add = { creatingIn = group.id; editing = "" },
                                addSeries = { creatingIn = group.id; seriesOpen = true },
                                edit = { editing = it },
                                toggleAlarm = { alarm, enabled ->
                                    if (enabled && !alarm.settings.audible) editing = alarm.id
                                    else {
                                        previous = alarm
                                        pending = alarm.copy(enabled = enabled).takeIf { enabled && group.enabled }
                                        onAction(HomeAction.Toggle(alarm.id, enabled))
                                    }
                                },
                            )
                            Spacer(Modifier.height(JoverLayout.gap))
                        }
                    }
                    if (state.ungrouped.isNotEmpty()) {
                        item(key = "ungrouped") {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text("Без группы", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                                Text(
                                    "${state.ungrouped.count { it.alarm.enabled }} из ${state.ungrouped.size}",
                                    color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    itemsIndexed(state.ungrouped, key = { _, plan -> "alarm:${plan.alarm.id}" }) { index, plan ->
                        val alarm = plan.alarm
                        val top = if (index == 0) 18.dp else 0.dp
                        val bottom = if (index == state.ungrouped.lastIndex) 18.dp else 0.dp
                        Surface(shape = RoundedCornerShape(top, top, bottom, bottom)) {
                            AlarmRow(
                                time = alarm.time,
                                days = when {
                                    plan.repeats.manual + plan.repeats.automatic > 0 ->
                                        "Повтор в ${plan.nextAt?.atZone(zone)?.format(DateTimeFormatter.ofPattern("HH:mm"))}"
                                    alarm.date != null -> alarm.date!!.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("ru")))
                                    else -> alarm.days.summary()
                                },
                                name = alarm.label,
                                checked = alarm.enabled,
                                onCheckedChange = {
                                    if (it && !alarm.settings.audible) editing = alarm.id
                                    else {
                                        previous = alarm
                                        pending = if (it) alarm.copy(enabled = true) else null
                                        onAction(HomeAction.Toggle(alarm.id, it))
                                    }
                                },
                                onClick = { editing = alarm.id },
                                divider = index != 0,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = JoverLayout.inset),
                            )
                        }
                    }
                }
                SnackbarHost(messages) { data ->
                    Snackbar(data, containerColor = colors.surfaceVariant,
                        contentColor = colors.onSurface, actionColor = colors.secondary)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(onClick = { groupEditor = "" }) { Text("＋  Создать группу") }
                    Box {
                        var menu by rememberSaveable { mutableStateOf(false) }
                        AddButton("Добавить будильник", onClick = { menu = true })
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem({ Text("Один будильник") }, onClick = {
                                menu = false
                                creatingIn = null
                                editing = ""
                            })
                            DropdownMenuItem({ Text("Серия будильников") }, onClick = {
                                menu = false
                                creatingIn = null
                                seriesOpen = true
                            })
                        }
                    }
                }
            }
        }
    }

    editing?.let { id ->
        LaunchedEffect(id) { pending = null }
        val alarm = if (id.isEmpty()) rememberSaveable {
            Alarm(LocalTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0))
                .join(state.groups.find { it.id == creatingIn })
        }
            else state.alarms.find { it.alarm.id == id }?.alarm ?: return@let
        AlarmEditor(
            title = if (id.isEmpty()) "Новый будильник" else "Будильник",
            alarm = alarm,
            groups = state.groups,
            plans = state.alarms,
            onClose = { editing = null },
            onSave = {
                editing = null
                previous = alarm.takeIf { id.isNotEmpty() }
                pending = it.takeIf { a -> a.enabled && state.groups.none { g -> g.id == a.groupId && !g.enabled } }
                onAction(HomeAction.Save(it))
            },
            onDelete = if (id.isEmpty()) null else ({
                editing = null
                onAction(HomeAction.Delete(id))
            }),
        )
    }
}

@Composable
private fun HomeHeader(
    title: String,
    state: HomeState,
    onSettings: (AlarmAccess) -> Unit,
    onDemo: (() -> Unit)?,
    onAction: (HomeAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
        Box {
            SettingsButton("Настройки") { expanded = true }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem({ Text("Настройки Android") }, onClick = {
                    expanded = false
                    onSettings(state.access)
                })
                if (state.probe == null) {
                    DropdownMenuItem({ Text(stringResource(R.string.schedule_test)) }, onClick = {
                        expanded = false
                        onAction(HomeAction.StartProbe)
                    })
                    if (onDemo != null) {
                        DropdownMenuItem({ Text(stringResource(R.string.demo)) }, onClick = {
                            expanded = false
                            onDemo()
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun AccessWarning(access: AlarmAccess, onSettings: (AlarmAccess) -> Unit) {
    val warning = when (access) {
        AlarmAccess.NotificationsDisabled -> R.string.notification_warning
        AlarmAccess.ExactAlarmsDisabled -> R.string.exact_warning
        AlarmAccess.Ready -> R.string.fullscreen_warning
    }
    Surface(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 4.dp)) {
            Text(stringResource(warning), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { onSettings(access) }) { Text(stringResource(R.string.settings)) }
        }
    }
}

@Composable
private fun EmptyAlarms(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(148.dp)) {
            val r = size.minDimension / 2
            repeat(60) { index ->
                rotate(index * 6f) {
                    val major = index % 5 == 0
                    drawCircle(
                        if (major) colors.onSurface else colors.outlineVariant,
                        r * if (major) .047f else .023f, Offset(r, r * .05f),
                    )
                }
            }
            rotate(-55f) { drawLine(colors.onSurface, center, Offset(r, r * .52f), r * .073f, StrokeCap.Round) }
            rotate(45f) { drawLine(colors.primary, center, Offset(r, r * .29f), r * .063f, StrokeCap.Round) }
            drawCircle(colors.primary, r * .075f)
        }
        Spacer(Modifier.height(28.dp))
        Text(stringResource(R.string.empty_alarms), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Нажмите «+», чтобы добавить первый",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private val seconds = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

@Composable
private fun ProbeCard(event: AlarmEvent, onAction: (HomeAction) -> Unit) {
    Surface(shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val time = Instant.ofEpochMilli(event.at).atZone(ZoneId.systemDefault()).format(seconds)
            Text(stringResource(R.string.scheduled_detail, time), style = MaterialTheme.typography.titleMedium)
            JoverButton(stringResource(R.string.alarm_cancel), onClick = { onAction(HomeAction.CancelProbe) })
            JoverButton(
                stringResource(R.string.alarm_move_later),
                onClick = { onAction(HomeAction.MoveProbe(event.at)) },
                secondary = true,
            )
        }
    }
}

@Composable
fun RingingScreen(ringing: AlarmState.Ringing, onSnooze: () -> Unit, onStop: () -> Unit) {
    val time = Instant.ofEpochMilli(ringing.at).atZone(ZoneId.systemDefault()).toLocalTime()
    RingingLayout(title = ringing.title, time = time) {
        if (ringing.canSnooze) JoverButton("Отложить на ${ringing.plan.alarm.settings.minutes} мин", onSnooze)
        JoverButton(stringResource(R.string.alarm_stop), onClick = onStop, secondary = ringing.canSnooze)
    }
}

@Preview
@Composable
private fun AlarmsPreview() {
    JoverTheme { AlarmsScreen("JoverAlarm", HomeState(emptyList(), AlarmAccess.Ready, true, Instant.now()), {}, {}) }
}
