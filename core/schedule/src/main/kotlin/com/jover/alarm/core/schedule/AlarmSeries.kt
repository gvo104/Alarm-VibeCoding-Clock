package com.jover.alarm.core.schedule

import java.io.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

// A series exists only in the editor. Each saved alarm gets its own ID and schedule.
data class AlarmSeries(
    val start: LocalTime,
    val count: Int = 3,
    val intervalMinutes: Int = 5,
    val days: Set<DayOfWeek> = emptySet(),
    val date: LocalDate? = null,
    val groupId: String? = null,
    val settings: RingSettings = RingSettings(),
    val personal: Set<Field> = emptySet(),
) : Serializable {
    init {
        require(count in COUNTS && intervalMinutes in INTERVALS)
        require(start.second == 0 && start.nano == 0)
        require(days.isEmpty() || date == null)
    }

    fun ringSettings(group: AlarmGroup?): RingSettings =
        settings.inherit(group?.settings ?: RingSettings(), personal)

    fun preview(plans: List<AlarmPlan>, now: Instant, zone: ZoneId): SeriesPreview {
        val firstDate = if (days.isEmpty()) {
            Alarm(start, id = "preview", date = date).planAfter(now, zone).nextAt!!.atZone(zone).toLocalDate()
        } else null
        if (date != null && date != firstDate) return SeriesPreview(this, emptyList(), SeriesError.PAST)
        if ((count - 1) * intervalMinutes >= MINUTES_PER_DAY) {
            return SeriesPreview(this, emptyList(), SeriesError.TOO_LONG)
        }
        val candidates = plans.filter { it.alarm.groupId == groupId }.groupBy { it.alarm.time }
        val rows = List(count) { index ->
            val total = start.toSecondOfDay() / 60 + index * intervalMinutes
            val offset = (total / MINUTES_PER_DAY).toLong()
            val time = LocalTime.ofSecondOfDay((total % MINUTES_PER_DAY) * 60L)
            val actualDays = days.mapTo(mutableSetOf()) { it.plus(offset) }
            val actualDate = firstDate?.plusDays(offset)
            val matches = candidates[time].orEmpty().filter { plan ->
                plan.alarm.days == actualDays && (actualDate == null || plan.oneShotDate(now, zone) == actualDate)
            }
            SeriesSlot(time, actualDays, actualDate, matches.map { it.alarm })
        }
        return SeriesPreview(this, rows)
    }

    companion object {
        val COUNTS = 2..30
        val INTERVALS = 1..1439
        private const val MINUTES_PER_DAY = 1440
    }
}

// Older one-shots may have only an appointment. An undated disabled alarm
// represents its next possible date if switched on, not every future date.
private fun AlarmPlan.oneShotDate(now: Instant, zone: ZoneId): LocalDate =
    alarm.date ?: (nextAt ?: pausedAt ?: alarm.copy(enabled = true).planAfter(now, zone).nextAt!!)
        .atZone(zone).toLocalDate()

enum class SeriesError { PAST, TOO_LONG }

data class SeriesSlot(
    val time: LocalTime,
    val days: Set<DayOfWeek>,
    val date: LocalDate?,
    val existing: List<Alarm>,
)

data class SeriesPreview(
    val series: AlarmSeries,
    val rows: List<SeriesSlot>,
    val error: SeriesError? = null,
) {
    val missing = rows.filter { it.existing.isEmpty() }
}

data class SeriesResult(val created: Int, val access: AlarmAccess, val paused: Boolean)
