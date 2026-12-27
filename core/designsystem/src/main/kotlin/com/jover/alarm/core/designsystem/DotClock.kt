package com.jover.alarm.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// Each row is a five-bit mask, most significant dot on the left.
private val digits = arrayOf(
    intArrayOf(14, 17, 17, 17, 17, 14),
    intArrayOf(4, 12, 4, 4, 4, 14),
    intArrayOf(14, 17, 2, 4, 8, 31),
    intArrayOf(30, 1, 14, 1, 1, 30),
    intArrayOf(2, 6, 10, 18, 31, 2),
    intArrayOf(31, 16, 30, 1, 17, 14),
    intArrayOf(14, 16, 30, 17, 17, 14),
    intArrayOf(31, 1, 2, 4, 8, 8),
    intArrayOf(14, 17, 14, 17, 17, 14),
    intArrayOf(14, 17, 17, 15, 1, 14),
)
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

@Composable
fun DotClock(time: LocalTime, modifier: Modifier = Modifier) {
    val label = clockFormat.format(time)
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier.fillMaxWidth().aspectRatio(25f / 6f).semantics { contentDescription = label },
    ) {
        val pitch = size.width / 25f
        label.forEachIndexed { index, char ->
            val start = when (index) {
                0 -> 0
                1 -> 6
                3 -> 14
                4 -> 20
                else -> {
                    drawCircle(color, pitch * .46f, Offset(center.x, pitch * 1.8f))
                    drawCircle(color, pitch * .46f, Offset(center.x, pitch * 4.2f))
                    return@forEachIndexed
                }
            }
            digits[char.digitToInt()].forEachIndexed { row, bits ->
                repeat(5) { column ->
                    if ((bits and (16 shr column)) != 0) {
                        drawCircle(
                            color, pitch * .403f,
                            Offset((start + column + .5f) * pitch, (row + .5f) * pitch),
                        )
                    }
                }
            }
        }
    }
}
