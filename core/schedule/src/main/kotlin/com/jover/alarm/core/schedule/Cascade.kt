package com.jover.alarm.core.schedule

import java.time.Duration
import kotlin.math.roundToInt

// Stored on the remaining occurrences when the first member fires.
data class CascadeStep(val firstAt: Long, val index: Int, val size: Int, val firstSeconds: Int) {
    val progress get() = index.toFloat() / (size - 1)

    fun applyTo(settings: RingSettings): RingSettings = settings.copy(
        fade = index < size - 1,
        startPercent = (20 + 80 * progress).roundToInt(),
        fadeSeconds = (firstSeconds * (1 - progress)).roundToInt().coerceAtLeast(1),
    )
}

fun AlarmGroup.steps(plans: List<AlarmPlan>): Map<String, CascadeStep> {
    if (!enabled || !cascade) return emptyMap()
    val members = plans.filter { it.alarm.groupId == id && it.nextAt != null }
    val result = mutableMapOf<String, CascadeStep>()
    for (plan in members) plan.step?.let { result[plan.alarm.id] = it }
    val pending = members.filter { it.step == null && !it.isRepeat }.sortedBy { it.nextAt }
    val gap = Duration.ofMinutes(gapMinutes.toLong())
    var start = 0
    while (start < pending.size) {
        var end = start + 1
        while (end < pending.size && Duration.between(pending[end - 1].nextAt, pending[end].nextAt) <= gap) end++
        if (end - start > 1) {
            val first = pending[start].nextAt!!.toEpochMilli()
            for (i in start until end) {
                result[pending[i].alarm.id] = CascadeStep(first, i - start, end - start, firstSeconds)
            }
        }
        start = end
    }
    return result
}
