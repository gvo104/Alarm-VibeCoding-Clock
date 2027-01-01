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
        .groupBy { it.nextAt!! }.values.toList()
    val gap = Duration.ofMinutes(gapMinutes.toLong())
    var start = 0
    while (start < pending.size) {
        var end = start + 1
        while (end < pending.size && Duration.between(pending[end - 1].first().nextAt, pending[end].first().nextAt) <= gap) end++
        if (end - start > 1) {
            val first = pending[start].first().nextAt!!.toEpochMilli()
            for (i in start until end) {
                val position = CascadeStep(first, i - start, end - start, firstSeconds)
                for (member in pending[i]) result[member.alarm.id] = position
            }
        }
        start = end
    }
    return result
}
