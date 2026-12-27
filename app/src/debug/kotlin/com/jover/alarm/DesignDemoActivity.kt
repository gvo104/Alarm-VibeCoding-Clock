package com.jover.alarm

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import com.jover.alarm.core.designsystem.*
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale

internal fun MainActivity.demoAction(): (() -> Unit)? = {
    startActivity(Intent(this, DesignDemoActivity::class.java))
}

class DesignDemoActivity : ComponentActivity() {
    private val sample by viewModels<SampleSchedule>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
        )
        setContent { JoverTheme { DesignDemo(sample, onExit = ::finish) } }
    }
}

internal val weekdays = DayOfWeek.entries.take(5).toSet()

internal data class SampleAlarm(
    val time: LocalTime,
    val days: Set<DayOfWeek> = weekdays,
    val checked: Boolean = true,
)

internal data class SampleGroup(
    val name: String,
    val alarms: List<SampleAlarm>,
    val enabled: Boolean,
    val expanded: Boolean,
)

private fun initialGroups() = listOf(
    SampleGroup(
        "Работа",
        listOf(
            SampleAlarm(LocalTime.of(7, 0)),
            SampleAlarm(LocalTime.of(7, 10), setOf(DayOfWeek.MONDAY), false),
            SampleAlarm(LocalTime.of(7, 20)),
        ),
        enabled = true, expanded = true,
    ),
    SampleGroup(
        "Учёба", listOf(SampleAlarm(LocalTime.of(8, 30)), SampleAlarm(LocalTime.of(8, 45))),
        enabled = false, expanded = false,
    ),
)

// The preview always starts on a Sunday evening. Nothing here schedules a system event.
internal class SampleSchedule : ViewModel() {
    var groups by mutableStateOf(initialGroups())
    var preview by mutableStateOf<Pair<SampleGroup, SampleAlarm>?>(null)
    var editing by mutableStateOf<Pair<Int, Int>?>(null)

    fun update(index: Int, group: SampleGroup) {
        groups = groups.toMutableList().apply { set(index, group) }
    }
}

private fun Set<DayOfWeek>.summary(): String = when {
    isEmpty() -> "Один раз"
    this == weekdays -> "Пн–Пт"
    size == 7 -> "Ежедневно"
    else -> sorted().joinToString(", ") {
        it.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("ru")).trimEnd('.').replaceFirstChar(Char::titlecase)
    }
}

@Composable
private fun DesignDemo(sample: SampleSchedule, onExit: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it) }
        message = null
    }
    sample.preview?.let { (group, alarm) ->
        BackHandler { sample.preview = null }
        SampleRinging(group, alarm) {
            sample.preview = null
            message = it
        }
        return
    }
    val groups = sample.groups
    val next = groups.filter { it.enabled }.flatMap { group ->
        group.alarms.filter { it.checked }.map { group to it }
    }.minWithOrNull(compareBy({ it.second.days.minOrNull()?.value ?: 1 }, { it.second.time }))

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = JoverLayout.maxWidth).fillMaxSize()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(horizontal = JoverLayout.page).padding(top = 12.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(JoverLayout.gap),
                ) {
                    DemoHeader(
                        onRing = {
                            val example = initialGroups().first()
                            sample.preview = next ?: (example to example.alarms.first())
                        },
                        onReset = { sample.groups = initialGroups() },
                        onExit = onExit,
                    )
                    val day = next?.second?.days?.minOrNull() ?: DayOfWeek.MONDAY
                    val whenLabel = if (day == DayOfWeek.MONDAY) "Завтра" else setOf(day).summary()
                    NextAlarmCard(
                        heading = "Ближайший звонок",
                        time = next?.second?.time,
                        detail = if (next == null) "Нет активных будильников" else "$whenLabel · ${next.first.name}",
                        onClick = next?.let { { sample.preview = it } },
                    )
                    groups.forEachIndexed { index, group ->
                        val count = group.alarms.count { it.checked }
                        AlarmGroupCard(
                            title = group.name,
                            status = when {
                                !group.expanded -> null
                                !group.enabled -> "Группа выключена"
                                else -> "Выбрано $count из ${group.alarms.size}"
                            },
                            enabled = group.enabled,
                            expanded = group.expanded,
                            onEnabledChange = { sample.update(index, group.copy(enabled = it)) },
                            onExpand = { sample.update(index, group.copy(expanded = !group.expanded)) },
                        ) {
                            group.alarms.forEachIndexed { row, alarm ->
                                AlarmRow(
                                    time = alarm.time,
                                    days = alarm.days.summary(),
                                    checked = alarm.checked,
                                    paused = !group.enabled,
                                    onCheckedChange = { checked ->
                                        val rows = group.alarms.toMutableList()
                                        rows[row] = alarm.copy(checked = checked)
                                        sample.update(index, group.copy(alarms = rows))
                                    },
                                    onClick = { sample.editing = index to row },
                                )
                            }
                        }
                    }
                }
                AddButton(
                    "Добавить в группу Работа",
                    onClick = { sample.editing = 0 to groups.first().alarms.size },
                    modifier = Modifier.align(Alignment.End).padding(end = 20.dp, top = 8.dp, bottom = 20.dp),
                )
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 102.dp))
        }
    }

    sample.editing?.let { (index, row) ->
        val group = groups[index]
        SampleEditor(
            group.name,
            group.alarms.getOrNull(row),
            onClose = { sample.editing = null },
        ) { alarm ->
            val rows = group.alarms.toMutableList()
            if (row == rows.size) rows.add(alarm) else rows[row] = alarm
            sample.update(index, group.copy(alarms = rows.sortedBy { it.time }, expanded = true))
            sample.editing = null
        }
    }
}

@Composable
private fun DemoHeader(onRing: () -> Unit, onReset: () -> Unit, onExit: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("JoverAlarm", style = MaterialTheme.typography.headlineLarge)
            Text(
                "ДЕМО", Modifier.align(Alignment.CenterVertically),
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                val color = MaterialTheme.colorScheme.onSurface
                Canvas(Modifier.size(28.dp).semantics { contentDescription = "Настройки демо" }) {
                    val radius = size.minDimension / 2
                    val stroke = radius * .2f
                    drawCircle(color, radius * .72f, style = Stroke(stroke))
                    drawCircle(color, radius * .25f, style = Stroke(stroke))
                    repeat(10) { tooth ->
                        rotate(tooth * 36f) {
                            drawLine(color, Offset(center.x, 0f), Offset(center.x, radius * .25f), stroke * 1.25f)
                        }
                    }
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem({ Text("Экран звонка") }, onClick = { menu = false; onRing() })
                DropdownMenuItem({ Text("Сбросить пример") }, onClick = { menu = false; onReset() })
                DropdownMenuItem({ Text("Выйти из демо") }, onClick = { menu = false; onExit() })
            }
        }
    }
}
