package com.jover.alarm.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun SettingsButton(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        val color = MaterialTheme.colorScheme.onSurface
        Canvas(Modifier.size(28.dp).semantics { contentDescription = description }) {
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
}
