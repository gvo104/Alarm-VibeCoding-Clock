package com.jover.alarm.feature.alarms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.jover.alarm.core.designsystem.*
import com.jover.alarm.core.schedule.*
import java.time.LocalTime

@Composable
internal fun TimeWheels(time: LocalTime, compact: Boolean = false, change: (LocalTime) -> Unit) {
    var entering by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.widthIn(max = 268.dp).fillMaxWidth().testTag("time").clickable { entering = true },
        contentAlignment = Alignment.Center) {
        DotClock(time)
        val radius = if (compact) 1 else 2
        Row {
            Wheel(time.hour, 24, radius, Modifier.weight(1f)) { change(time.withHour(it)) }
            Wheel(time.minute, 60, radius, Modifier.weight(1f)) { change(time.withMinute(it)) }
        }
    }
    if (entering) {
        var digits by rememberSaveable { mutableStateOf("") }
        val parsed = if (digits.length == 4) runCatching {
            LocalTime.of(digits.take(2).toInt(), digits.takeLast(2).toInt())
        }.getOrNull() else null
        val focus = remember { FocusRequester() }
        val close = { entering = false }
        AlertDialog(onDismissRequest = close, title = { Text("Введите время") }, text = {
            OutlinedTextField(digits, { if (it.length <= 4 && it.all(Char::isDigit)) digits = it },
                Modifier.focusRequester(focus), singleLine = true, label = { Text("ЧЧММ") },
                isError = digits.length == 4 && parsed == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            LaunchedEffect(Unit) { focus.requestFocus() }
        }, confirmButton = {
            TextButton(onClick = { parsed?.let(change); close() }, enabled = parsed != null) {
                Text(parsed?.toString() ?: "Готово")
            }
        }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
    }
}

@Composable
private fun Wheel(value: Int, count: Int, radius: Int, modifier: Modifier, change: (Int) -> Unit) {
    val step = with(LocalDensity.current) { 32.dp.toPx() }
    val view = LocalView.current
    var remainder by remember { mutableFloatStateOf(0f) }
    var cursor by remember { mutableIntStateOf(value) }
    val drag = rememberDraggableState { delta ->
        remainder -= delta
        val steps = (remainder / step).toInt()
        if (steps != 0) {
            remainder -= steps * step
            cursor = Math.floorMod(cursor + steps, count)
            change(cursor)
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    Column(modifier.draggable(drag, Orientation.Vertical, onDragStarted = { cursor = value; remainder = 0f }),
        horizontalAlignment = Alignment.CenterHorizontally) {
        for (i in -radius..radius) {
            if (i == 0) Spacer(Modifier.height(76.dp))
            else Text(Math.floorMod(value + i, count).toString().padStart(2, '0'),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.height(30.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (i * i == 1) .48f else .18f))
        }
    }
}
