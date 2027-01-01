package com.jover.alarm.core.schedule

import androidx.room.Embedded
import java.time.Instant
import java.time.ZoneId

// A skip advances the live appointment immediately. Only this occurrence can be restored.
data class SkippedOccurrence(
    val batch: Long,
    val at: Long,
    @Embedded val repeats: RepeatCount,
    @Embedded(prefix = "step_") val step: CascadeStep?,
)

data class RingSchedule(
    val next: Instant? = null,
    val targets: Set<AlarmEvent> = emptySet(),
    val count: Int = 0,
)

// Only scheduled alarms and their repeats within the same displayed minute coalesce.
// Two ordinary appointments with different seconds remain independent.
internal fun List<AlarmPlan>.coincidences(): List<List<AlarmPlan>> =
    filter { it.nextAt != null }.sortedBy { it.nextAt }
        .groupBy { it.nextAt!!.epochSecond / 60 }.values.flatMap { minute ->
            val scheduled = minute.firstOrNull { !it.isRepeat }?.nextAt
            minute.groupBy {
                if (scheduled != null && it.isRepeat && it.nextAt!! >= scheduled) scheduled else it.nextAt
            }.values
        }

fun AlarmPlan.ringSchedule(plans: List<AlarmPlan>, now: Instant, zone: ZoneId): RingSchedule {
    val future = plans.filter { it.alarm.groupId == alarm.groupId && it.nextAt?.isAfter(now) == true }
    val next = future.minOfOrNull { it.nextAt!! }
    if (alarm.groupId == null) return RingSchedule(next)
    val today = now.atZone(zone).toLocalDate()
    val eligible = when {
        step != null -> future.filter { it.step?.firstAt == step.firstAt }
        nextAt!!.atZone(zone).toLocalDate() != today -> emptyList()
        else -> future.filter { it.nextAt!!.atZone(zone).toLocalDate() == today }
    }
    return RingSchedule(
        eligible.minOfOrNull { it.nextAt!! } ?: next,
        eligible.mapTo(mutableSetOf()) { it.event!! },
        eligible.coincidences().size,
    )
}
