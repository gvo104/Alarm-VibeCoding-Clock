package com.jover.alarm.core.schedule

import java.time.*
import java.time.DayOfWeek.*
import java.time.ZoneOffset.UTC
import org.junit.Assert.*
import org.junit.Test

class AlarmSeriesTest {
    private val now = Instant.parse("2026-12-31T12:00:00Z")
    private val eight = LocalTime.of(8, 0)
    private val weekdays = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)

    @Test fun previewDoesNotAllocateAlarms() {
        val series = AlarmSeries(eight, days = weekdays)
        val preview = series.preview(emptyList(), now, UTC)
        assertEquals(listOf(eight, eight.plusMinutes(5), eight.plusMinutes(10)), preview.rows.map { it.time })
        assertTrue(preview.rows.all { it.days == weekdays && it.date == null })
        assertEquals(preview, series.preview(emptyList(), now, UTC))
    }

    @Test fun weeklySeriesWrapsFromSundayAndShiftsAllDays() {
        val series = AlarmSeries(LocalTime.of(23, 50), intervalMinutes = 10, days = setOf(FRIDAY, SUNDAY))
        val rows = series.preview(emptyList(), now, UTC).rows
        assertEquals(LocalTime.MIDNIGHT, rows[1].time)
        assertEquals(setOf(FRIDAY, SUNDAY), rows[0].days)
        assertEquals(setOf(SATURDAY, MONDAY), rows[1].days)
        assertEquals(rows[1].days, rows[2].days)
    }

    @Test fun oneShotCrossesYearUsingFirstOccurrenceAsAnchor() {
        val series = AlarmSeries(LocalTime.of(23, 55))
        val preview = series.preview(emptyList(), now, UTC)
        assertEquals(LocalDate.of(2026, 12, 31), preview.rows.first().date)
        assertEquals(LocalDate.of(2027, 1, 1), preview.rows.last().date)
        val late = series.preview(emptyList(), now.plusSeconds(43199), UTC)
        assertEquals(LocalDate.of(2027, 1, 2), late.rows.last().date)
    }

    @Test fun matchOnlySameGroupAndScheduleIncludingDisabled() {
        val series = AlarmSeries(eight, days = weekdays, groupId = "work")
        val existing = Alarm(eight, weekdays, enabled = false, groupId = "work")
        val plans = listOf(existing, existing.copy(groupId = null), existing.copy(days = setOf(FRIDAY)))
            .map { it.planAfter(now, UTC) }
        val preview = series.preview(plans, now, UTC)
        assertEquals(listOf(existing), preview.rows.first().existing)
        assertEquals(2, preview.missing.size)
    }

    @Test fun explicitDateDiffersFromUndatedOneShot() {
        val alarm = Alarm(eight)
        val plans = listOf(alarm.planAfter(now, UTC), alarm.copy(enabled = false).planAfter(now, UTC))
        val series = AlarmSeries(eight)
        assertEquals(2, series.preview(plans, now, UTC).rows.first().existing.size)
        val later = series.copy(date = LocalDate.of(2027, 1, 8))
        assertEquals(3, later.preview(plans, now, UTC).missing.size)
    }

    @Test fun pastDateAndRepeatedClockTimesAreRejected() {
        val past = AlarmSeries(eight, date = LocalDate.of(2026, 12, 31))
        assertEquals(SeriesError.PAST, past.preview(emptyList(), now, UTC).error)
        val day = AlarmSeries(eight, intervalMinutes = 720)
        assertEquals(SeriesError.TOO_LONG, day.preview(emptyList(), now, UTC).error)
        assertEquals(2, day.copy(count = 2, intervalMinutes = 1439).preview(emptyList(), now, UTC).missing.size)
        assertThrows(IllegalArgumentException::class.java) { AlarmSeries(eight, count = 1) }
        assertThrows(IllegalArgumentException::class.java) { AlarmSeries(eight, intervalMinutes = 0) }
    }
}
