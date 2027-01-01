package com.jover.alarm.core.schedule

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class CascadeTest {
    private val group = AlarmGroup("Аэропорт", cascade = true)
    private val now = Instant.parse("2026-12-27T23:00:00Z")
    private fun at(time: String, days: Set<DayOfWeek> = emptySet()) =
        Alarm(LocalTime.parse(time), days).join(group).planAfter(now, ZoneOffset.UTC)

    @Test fun acrossMidnightAndShorterGap() {
        val night = listOf(at("23:30", setOf(DayOfWeek.SUNDAY)), at("00:00", setOf(DayOfWeek.MONDAY)),
            at("00:30"), at("01:00"))
        val steps = group.steps(night.reversed())
        assertEquals(listOf(0, 1, 2, 3), night.map { steps[it.alarm.id]!!.index })
        val ramps = night.map { steps[it.alarm.id]!!.applyTo(RingSettings(fade = false)).rampMillis }
        assertEquals(listOf(30000L, 20000L, 10000L, 0L), ramps)
        val fewer = night - night[1]
        assertEquals(3, group.steps(fewer).size)
        assertEquals(2, group.copy(gapMinutes = 59).steps(fewer).size)
    }

    @Test fun adjacentGapsAndDisabledOrRepeatedEvents() {
        val events = listOf(at("07:00"), at("08:20"), at("09:40"), at("11:01"))
        assertEquals(3, group.steps(events).size)
        assertEquals(4, group.copy(gapMinutes = 81).steps(events).size)
        assertTrue(group.copy(gapMinutes = 60).steps(events).isEmpty())
        val bridge = events[1]
        assertTrue(group.steps(events - bridge + bridge.copy(repeats = RepeatCount(1))).isEmpty())
        assertTrue(group.steps(events - bridge + AlarmPlan(bridge.alarm.copy(enabled = false), null)).isEmpty())
        assertTrue(group.copy(id = "other").steps(events).isEmpty())
    }

    @Test fun equalPersonalChoiceAndIndependentAutoLimit() {
        val common = RingSettings(auto = 3, startPercent = 40, minutes = 15)
        val own = RingSettings(auto = 2, autoEnabled = false)
        val settings = own.inherit(common, setOf(Field.AUTO_LIMIT, Field.MINUTES))
        assertTrue(settings.autoEnabled)
        assertEquals(2, settings.auto)
        assertEquals(40, settings.startPercent)
        assertEquals(10, settings.minutes)
    }
}
