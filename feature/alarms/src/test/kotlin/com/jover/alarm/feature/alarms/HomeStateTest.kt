package com.jover.alarm.feature.alarms

import com.jover.alarm.core.alarm.AlarmEngine
import com.jover.alarm.core.schedule.*
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset.UTC
import org.junit.Assert.*
import org.junit.Test

class HomeStateTest {
    private val now = Instant.parse("2026-12-27T06:00:20Z")
    private val seven = Alarm(LocalTime.of(7, 0)).planAfter(now, UTC)
    private val later = Alarm(LocalTime.of(8, 0)).planAfter(now, UTC)

    @Test fun oneShotLabelsMatchWithAndWithoutExplicitDate() {
        val today = now.atZone(UTC).toLocalDate()
        for (day in 0L..1L) {
            val time = if (day == 0L) LocalTime.NOON else LocalTime.MIDNIGHT
            val alarm = Alarm(time)
            assertEquals("Один раз", alarm.planAfter(now, UTC).scheduleLabel(now, UTC))
            assertEquals("Один раз", alarm.copy(date = today.plusDays(day)).planAfter(now, UTC).scheduleLabel(now, UTC))
        }
        val future = seven.alarm.copy(date = today.plusDays(2)).planAfter(now, UTC)
        assertTrue(future.scheduleLabel(now, UTC).startsWith("Один раз · 29"))
    }

    @Test fun nearestUsesDatesAndIgnoresOldOrDisabledRows() {
        val tomorrow = Alarm(LocalTime.of(5, 0)).planAfter(now, UTC)
        val off = Alarm(LocalTime.of(6, 30), enabled = false).planAfter(now, UTC)
        val state = HomeState(listOf(tomorrow, off, seven, later), AlarmAccess.Ready, true, now)
        assertEquals(seven, state.next)
        assertEquals(later, state.copy(now = seven.nextAt!!).next)
        assertEquals(tomorrow, state.copy(now = later.nextAt!!).next)
    }

    @Test fun blockedAccessHidesTimeButKeepsChoices() {
        for (access in listOf(AlarmAccess.ExactAlarmsDisabled, AlarmAccess.NotificationsDisabled)) {
            val state = HomeState(listOf(seven), access, true, now)
            assertTrue(state.blocked)
            assertNull(state.next)
            assertEquals(listOf(seven), state.alarms)
        }
    }

    @Test fun probeParticipatesInNearestOnlyWhileScheduled() {
        val probe = seven.alarm.copy(id = AlarmEngine.PROBE)
        val state = HomeState(listOf(probe.planAfter(now, UTC), later), AlarmAccess.Ready, true, now)
        assertEquals(listOf(later), state.alarms)
        assertEquals(state.probe, state.next?.event)
        val finished = state.copy(plans = listOf(probe.copy(enabled = false).planAfter(now, UTC)))
        assertNull(finished.probe)
        assertTrue(finished.alarms.isEmpty())
    }

    @Test fun twoMinuteProbeRefreshesAtItsActualSecond() {
        val at = now.plusSeconds(120)
        val probe = AlarmPlan(seven.alarm.copy(id = AlarmEngine.PROBE), at)
        val plans = listOf(seven, probe)
        val wallMinute = now.plusSeconds(40)
        assertEquals("Сегодня · через 2 мин", nextDetail(now, at, UTC))
        assertEquals(40_000L, nextRefreshMillis(now.toEpochMilli(), plans))
        assertEquals(20_000L, nextRefreshMillis(wallMinute.toEpochMilli(), plans))
        assertEquals("Сегодня · через 1 мин", nextDetail(now.plusSeconds(60), at, UTC))
        assertEquals(40_000L, nextRefreshMillis(at.toEpochMilli(), plans))
    }

    @Test fun countdownRoundsUpAndUsesLocalDate() {
        assertEquals("Сегодня · через 1 ч", nextDetail(now, seven.nextAt!!, UTC))
        assertEquals("Сегодня · через 1 мин", nextDetail(now, now.plusSeconds(5), UTC))
        val evening = Instant.parse("2026-12-27T23:59:30Z")
        assertEquals("Завтра · через 2 мин", nextDetail(evening, evening.plusSeconds(90), UTC))
    }
}
