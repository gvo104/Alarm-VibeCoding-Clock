package com.jover.alarm.core.schedule

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

// Local alarms follow the calendar. A snooze is a duration, even if the wall clock changes.
internal class ClockChange(
    previous: ScheduleState?,
    current: ScheduleState,
    adjustTime: Boolean,
) {
    private val now = Instant.ofEpochMilli(current.wall)
    private val zone = ZoneId.of(current.zone)
    private val oldZone = previous?.let { ZoneId.of(it.zone) } ?: zone
    private val shift = if (adjustTime && previous != null && previous.boot == current.boot) {
        (current.wall - previous.wall - (current.elapsed - previous.elapsed)).takeIf { abs(it) >= 1500 } ?: 0L
    } else 0L

    fun update(plan: AlarmPlan, relative: Boolean): AlarmPlan {
        if (oldZone == zone && shift == 0L) return plan
        val alarm = plan.alarm
        fun moved(at: Instant, repeat: Boolean) = when {
            repeat || relative -> at.plusMillis(shift)
            oldZone == zone -> at
            else -> alarm.onDate(at.atZone(oldZone).toLocalDate(), zone)
        }
        val skip = plan.skipped?.let {
            it.copy(at = moved(Instant.ofEpochMilli(it.at), it.repeats != RepeatCount()).toEpochMilli())
        }
        val original = plan.nextAt ?: plan.pausedAt ?: return plan.copy(skipped = skip)
        var at = moved(original, plan.isRepeat)
        if (!relative && !plan.isRepeat && alarm.days.isNotEmpty() && at > now) {
            var next = alarm.planAfter(now, zone).nextAt!!
            while (next < at && (next.atZone(zone).toLocalDate().toEpochDay() == plan.lastDay ||
                    skip?.at == next.toEpochMilli())) {
                next = alarm.planAfter(next, zone).nextAt!!
            }
            at = minOf(next, at)
        }
        return plan.copy(
            nextAt = if (plan.nextAt != null) at else null,
            pausedAt = if (plan.pausedAt != null) at else null,
            skipped = skip,
        )
    }
}
