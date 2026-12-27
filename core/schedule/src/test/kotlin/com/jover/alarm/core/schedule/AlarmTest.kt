package com.jover.alarm.core.schedule

import java.time.DayOfWeek.*
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset.UTC
import org.junit.Assert.*
import org.junit.Test

class AlarmTest {
    private val seven = Alarm(LocalTime.of(7, 0))

    @Test fun oneShotPicksOnlyFutureTime() {
        val now = Instant.parse("2026-12-27T07:00:00Z")
        assertEquals(now, seven.planAfter(now.minusMillis(1), UTC).nextAt)
        assertEquals(now.plusSeconds(86400), seven.planAfter(now, UTC).nextAt)
        assertNull(seven.copy(enabled = false).planAfter(now, UTC).event)
    }

    @Test fun sundayRollsOverToMondayAndSameDayCanBeAWeekAway() {
        val now = Instant.parse("2026-12-27T07:00:00Z")
        val weekdays = seven.copy(days = setOf(MONDAY, FRIDAY))
        assertEquals(Instant.parse("2026-12-28T07:00:00Z"), weekdays.planAfter(now, UTC).nextAt)
        val sunday = seven.copy(days = setOf(SUNDAY))
        assertEquals(Instant.parse("2027-01-03T07:00:00Z"), sunday.planAfter(now, UTC).nextAt)
    }

    @Test fun deliveryDisablesOneShotAndAdvancesRepeatingAlarm() {
        val now = Instant.parse("2026-12-28T06:00:00Z")
        val due = now.plusSeconds(3600)
        val single = seven.planAfter(now, UTC).afterDelivery(due, UTC)
        assertFalse(single.alarm.enabled)
        assertNull(single.event)
        val repeat = seven.copy(days = setOf(MONDAY, TUESDAY)).planAfter(now, UTC)
        assertEquals(Instant.parse("2026-12-29T07:00:00Z"), repeat.afterDelivery(due, UTC).nextAt)
    }

    @Test fun usesRequestedTimeZoneAndLocalWeekday() {
        val now = Instant.parse("2026-12-27T23:59:00Z")
        val next = seven.copy(days = setOf(MONDAY)).planAfter(now, ZoneId.of("Europe/Moscow"))
        assertEquals(Instant.parse("2026-12-28T04:00:00Z"), next.nextAt)
    }

    @Test fun springGapUsesFirstValidMinute() {
        val alarm = Alarm(LocalTime.of(2, 30))
        val next = alarm.planAfter(Instant.parse("2026-03-29T00:00:00Z"), ZoneId.of("Europe/Berlin"))
        assertEquals(Instant.parse("2026-03-29T01:00:00Z"), next.nextAt)
    }

    @Test fun autumnOverlapRingsOnce() {
        val alarm = Alarm(LocalTime.of(2, 30), setOf(SUNDAY))
        val zone = ZoneId.of("Europe/Berlin")
        val plan = alarm.planAfter(Instant.parse("2026-10-25T00:00:00Z"), zone)
        val first = Instant.parse("2026-10-25T00:30:00Z")
        assertEquals(first, plan.nextAt)
        assertEquals(Instant.parse("2026-11-01T01:30:00Z"), plan.afterDelivery(first, zone).nextAt)
    }
}
