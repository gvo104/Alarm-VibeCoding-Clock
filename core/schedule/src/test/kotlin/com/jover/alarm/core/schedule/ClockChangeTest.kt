package com.jover.alarm.core.schedule

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ClockChangeTest {
    private val now = Instant.parse("2027-01-03T03:00:00Z")
    private val moscow = ZoneId.of("Europe/Moscow")
    private val old = ScheduleState(zone = moscow.id, wall = now.toEpochMilli(), elapsed = 120000, boot = 5)
    private val local = Alarm(LocalTime.of(7, 0), date = LocalDate.of(2027, 1, 3)).planAfter(now, moscow)
    private val daily = Alarm(LocalTime.of(7, 0), DayOfWeek.entries.toSet())

    @Test fun travelKeepsWallTimeAndNotSnoozeWallTime() {
        val change = ClockChange(old, old.copy(zone = "Europe/Berlin"), false)
        val berlin = Instant.parse("2027-01-03T06:00:00Z")
        assertEquals(berlin, change.update(local, false).nextAt)
        assertEquals(berlin, change.update(local.copy(nextAt = null, pausedAt = local.nextAt), false).pausedAt)
        assertEquals(local.nextAt, change.update(local.copy(repeats = RepeatCount(1)), false).nextAt)
        assertEquals(local, change.update(local, true))
    }

    @Test fun manualChangeUsesElapsedTimeOnlyWithinSameBoot() {
        val adjusted = old.copy(wall = old.wall + 3620000, elapsed = old.elapsed + 20000)
        val snoozed = local.copy(repeats = RepeatCount(0, 1))
        assertEquals(local.nextAt!!.plusSeconds(3600), ClockChange(old, adjusted, true).update(snoozed, false).nextAt)
        assertEquals(local, ClockChange(old, adjusted, true).update(local, false))
        assertEquals(snoozed, ClockChange(old, adjusted.copy(boot = 6), true).update(snoozed, false))
    }

    @Test fun movingBackDoesNotReplayDeliveredOrSkippedDay() {
        val before = old.copy(wall = old.wall + 7200000)
        val change = ClockChange(before, old, true)
        val tomorrow = daily.planAfter(now.plusSeconds(7200), moscow)
        val day = LocalDate.of(2027, 1, 3).toEpochDay()
        assertEquals(tomorrow.nextAt, change.update(tomorrow.copy(lastDay = day), false).nextAt)
        val skip = SkippedOccurrence(0, local.event!!.at, RepeatCount(), null)
        assertEquals(tomorrow.nextAt, change.update(tomorrow.copy(skipped = skip), false).nextAt)
    }

    @Test fun weekdayAndGapAreRecomputedUsingNewZone() {
        val change = ClockChange(old, old.copy(zone = "Europe/Berlin"), false)
        val gap = Alarm(LocalTime.of(2, 30), date = LocalDate.of(2027, 3, 28)).planAfter(now, moscow)
        assertEquals(Instant.parse("2027-03-28T01:00:00Z"), change.update(gap, false).nextAt)
        val weekly = daily.copy(days = setOf(DayOfWeek.MONDAY)).planAfter(now, moscow)
        assertEquals(Instant.parse("2027-01-04T06:00:00Z"), change.update(weekly, false).nextAt)
    }
}
