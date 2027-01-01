package com.jover.alarm.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.LocalTime

@Composable
fun RingingLayout(
    title: String,
    time: LocalTime,
    modifier: Modifier = Modifier,
    label: String? = null,
    detail: String? = null,
    actions: @Composable ColumnScope.() -> Unit,
) {
    val type = MaterialTheme.typography
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
            val compact = maxHeight < 640.dp
            Column(
                Modifier.widthIn(max = JoverLayout.maxWidth).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                    .padding(horizontal = 18.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                RingingBell(Modifier.size(if (compact) 90.dp else 168.dp))
                Column(
                    Modifier.padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(title, style = type.headlineLarge, textAlign = TextAlign.Center)
                    DotClock(time, Modifier.widthIn(max = 300.dp))
                    if (label != null) Text(label, style = type.headlineLarge, textAlign = TextAlign.Center)
                    if (detail != null) Text(detail, style = type.bodyLarge, textAlign = TextAlign.Center)
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = actions,
                )
            }
        }
    }
}

@Composable
private fun RingingBell(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        val unit = size.minDimension / 168f
        scale(unit, pivot = Offset.Zero) {
            val origin = Offset(84f, 84f)
            for ((radius, count) in listOf(53f to 22, 81f to 32)) {
                repeat(count) { index ->
                    rotate(index * 360f / count, pivot = origin) {
                        drawCircle(colors.outlineVariant, 2.8f, Offset(84f, 84f - radius))
                    }
                }
            }
            val bell = Path().apply {
                moveTo(63f, 98f)
                cubicTo(69f, 91f, 69f, 89f, 69f, 78f)
                cubicTo(69f, 57f, 99f, 57f, 99f, 78f)
                cubicTo(99f, 89f, 99f, 91f, 105f, 98f)
                close()
            }
            drawPath(bell, colors.primary, style = Stroke(5f, join = StrokeJoin.Round))
            drawArc(colors.primary, 0f, 180f, true, Offset(77f, 98f), Size(14f, 14f))
        }
    }
}

@Composable
fun HoldToSkip(
    label: String,
    hint: String,
    onComplete: () -> Unit,
    onAccessibleClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var progress by remember(label) { mutableFloatStateOf(0f) }
    val complete by rememberUpdatedState(onComplete)
    Column(
        modifier.fillMaxWidth().heightIn(min = JoverLayout.touch)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick { onAccessibleClick(); true }
            }
            .pointerInput(label) {
                detectTapGestures(onPress = {
                    coroutineScope {
                        val filling = launch {
                            // A safety hold must take a full second even with system animations disabled.
                            val start = withFrameNanos { it }
                            while (progress < 1f) {
                                progress = withFrameNanos { ((it - start) / 1_000_000_000f).coerceIn(0f, 1f) }
                            }
                            complete()
                        }
                        try {
                            tryAwaitRelease()
                        } finally {
                            filling.cancel()
                            progress = 0f
                        }
                    }
                })
            }
            .drawBehind {
                drawRoundRect(
                    colors.primary.copy(alpha = .24f),
                    size = Size(size.width * progress, size.height),
                    cornerRadius = CornerRadius(size.height / 2),
                )
            }
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(Modifier.size(28.dp, 20.dp)) {
                repeat(2) { index ->
                    val x = size.width * (.06f + .46f * index)
                    val triangle = Path().apply {
                        moveTo(x, 0f)
                        lineTo(x + size.width * .42f, center.y)
                        lineTo(x, size.height)
                        close()
                    }
                    drawPath(triangle, colors.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            Text(label, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        }
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}
