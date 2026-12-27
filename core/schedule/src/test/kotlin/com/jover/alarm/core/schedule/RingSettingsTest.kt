package com.jover.alarm.core.schedule

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class RingSettingsTest {
    @Test fun dateBeyondWeekAndExpiredDate() {
        val now = Instant.parse("2026-12-27T07:30:00Z")
        val alarm = Alarm(LocalTime.of(7, 30), date = LocalDate.parse("2027-01-10"))
        assertEquals(now.plusSeconds(14 * 86400L), alarm.planAfter(now, ZoneOffset.UTC).nextAt)
        val old = alarm.copy(date = alarm.date!!.minusMonths(1))
        assertEquals(now.plusSeconds(86400), old.planAfter(now, ZoneOffset.UTC).nextAt)
        assertEquals(now, old.planAfter(now.minusSeconds(1), ZoneOffset.UTC).nextAt)
    }

    @Test fun mixedLimitsAndFade() {
        val s = RingSettings(limit = 3, auto = 2, seconds = 15)
        assertEquals(7500L, s.rampMillis)
        val counts = listOf(true, false, true, false, true).fold(RepeatCount()) { c, manual ->
            c.advance(s, manual)!!
        }
        assertNull(counts.advance(s, true))
        assertNull(counts.advance(s, false))
        assertNull(RepeatCount().advance(s.copy(seconds = 0), false))
        assertNotNull(RepeatCount().advance(s.copy(snooze = false), false))
    }
}
