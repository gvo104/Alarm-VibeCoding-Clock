package com.jover.alarm.core.schedule

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class Alarm(
    val time: LocalTime,
    val days: Set<DayOfWeek> = emptySet(),
    val label: String = "",
    val enabled: Boolean = true,
    val id: String = UUID.randomUUID().toString(),
    val date: LocalDate? = null,
    val settings: RingSettings = RingSettings(),
    val groupId: String? = null,
    val personal: Set<Field> = emptySet(),
) : java.io.Serializable {
    init {
        require(days.isEmpty() || date == null)
        require(id.isNotBlank())
        require(time.nano % 1_000_000 == 0) { "AlarmManager uses millisecond precision" }
    }
}

data class AlarmEvent(val id: String, val at: Long)

fun Alarm.hasSameSchedule(other: Alarm) =
    time == other.time && date == other.date && days == other.days && enabled == other.enabled

// A one-shot keeps its original instant until an explicit edit or reactivation.
data class AlarmPlan(
    val alarm: Alarm,
    val nextAt: Instant?,
    val repeats: RepeatCount = RepeatCount(),
    val pausedAt: Instant? = null,
    val step: CascadeStep? = null,
    val skipped: SkippedOccurrence? = null,
    val lastDay: Long? = null,
) {
    init {
        require(alarm.enabled == (nextAt != null || pausedAt != null))
        require(nextAt == null || pausedAt == null)
    }
    val isRepeat get() = repeats != RepeatCount()
    val playback get() = step?.applyTo(alarm.settings) ?: alarm.settings
    val event get() = nextAt?.let { AlarmEvent(alarm.id, it.toEpochMilli()) }
}

// Called when enabling or rescheduling, never just to display a saved one-shot.
fun Alarm.planAfter(now: Instant, zone: ZoneId): AlarmPlan {
    if (!enabled) return AlarmPlan(this, null)
    val today = now.atZone(zone).toLocalDate()
    val start = date?.takeIf { it >= today } ?: today
    for (offset in 0L..7L) {
        val date = start.plusDays(offset)
        if (days.isNotEmpty() && date.dayOfWeek !in days) continue
        val at = onDate(date, zone)
        if (at > now) return AlarmPlan(if (this.date == null) this else copy(date = date), at)
    }
    error("No future occurrence for $time on $days")
}

internal fun Alarm.onDate(date: LocalDate, zone: ZoneId): Instant {
    val local = date.atTime(time)
    val transition = zone.rules.getTransition(local)
    // First valid minute in a gap, earlier offset only in an overlap.
    return if (transition?.isGap == true) transition.instant else local.atZone(zone).toInstant()
}

internal fun AlarmPlan.afterDelivery(now: Instant, zone: ZoneId): AlarmPlan =
    if (alarm.days.isEmpty()) AlarmPlan(alarm.copy(enabled = false), null)
    else alarm.planAfter(now, zone)
