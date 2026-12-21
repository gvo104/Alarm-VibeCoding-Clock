package com.jover.alarm.feature.alarms

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jover.alarm.core.designsystem.JoverTheme

@Composable
fun AlarmsScreen(title: String) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Column(
            modifier = Modifier.safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp,
            )
            Spacer(Modifier.height(24.dp))
            Surface(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
            ) {
                Column(Modifier.padding(24.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Canvas(Modifier.size(12.dp)) { drawCircle(colors.primary) }
                        Text(stringResource(R.string.next_alarm), style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(20.dp))
                    EmptyTime()
                    Spacer(Modifier.height(20.dp))
                    Text(stringResource(R.string.empty_alarms), color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun EmptyTime() {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.widthIn(max = 260.dp).fillMaxWidth().height(64.dp)) {
        val step = minOf(size.width / 25, size.height / 7)
        val radius = step * 0.39f
        for (start in listOf(0, 6, 14, 20)) {
            repeat(5) { column ->
                drawCircle(color, radius, Offset((start + column + 0.5f) * step, center.y))
            }
        }
        drawCircle(color, radius, Offset(12.5f * step, center.y - 1.5f * step))
        drawCircle(color, radius, Offset(12.5f * step, center.y + 1.5f * step))
    }
}

@Preview
@Composable
private fun AlarmsPreview() {
    JoverTheme { AlarmsScreen(title = "JoverAlarm") }
}
