package com.jover.alarm.core.schedule

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class RingScheduleTest {
    private val group = AlarmGroup("Работа", cascade = true)
    private val now = Instant.parse("2026-12-27T07:00:00Z")
    private fun at(time: String) = Alarm(LocalTime.parse(time)).join(group).planAfter(now.minusSeconds(1), ZoneOffset.UTC)

    @Test fun duplicatesShareOneStepAndCountAsOneRing() {
        val members = listOf(at("07:00"), at("07:20"), at("07:20"))
        val steps = group.steps(members)
        val frozen = members.map { it.copy(step = steps[it.alarm.id]) }
        assertEquals(2, frozen.first().step!!.size)
        assertEquals(frozen[1].step, frozen[2].step)
        val info = frozen.first().ringSchedule(frozen, now, ZoneOffset.UTC)
        assertEquals(1, info.count)
        assertEquals(2, info.targets.size)
    }

    @Test fun noGroupNeverOffersSkip() {
        val single = at("07:00").let { it.copy(alarm = it.alarm.join(null)) }
        val later = at("07:10").let { it.copy(alarm = it.alarm.join(null)) }
        assertTrue(single.ringSchedule(listOf(later), now, ZoneOffset.UTC).targets.isEmpty())
    }

    @Test fun repeatWithinScheduledMinuteDoesNotAddToCounter() {
        val repeat = at("07:10:17").copy(repeats = RepeatCount(1))
        val info = at("07:00").ringSchedule(listOf(at("07:10"), repeat, at("07:11")), now, ZoneOffset.UTC)
        assertEquals(2, info.count)
        assertEquals(3, info.targets.size)
    }
}
