package com.jover.alarm.core.schedule

import androidx.test.platform.app.InstrumentationRegistry
import java.time.Clock
import java.time.DayOfWeek.*
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset.UTC
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AlarmRepositoryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "schedule-test.db"
    private val sunday = Instant.parse("2026-12-27T06:00:00Z")
    private val seven = Alarm(LocalTime.of(7, 0), label = "Подъём")
    private val scheduled = mutableSetOf<AlarmEvent>()
    private var access = AlarmAccess.Ready
    private val scheduler = object : AlarmScheduler {
        override fun schedule(event: AlarmEvent): AlarmAccess {
            if (access == AlarmAccess.Ready) scheduled.add(event)
            return access
        }

        override fun cancel(event: AlarmEvent) {
            scheduled.remove(event)
        }
    }

    private fun open(now: Instant) = AlarmRepository.open(
        context, scheduler, file, Clock.fixed(now, UTC), { UTC },
    )

    @Test fun delayedRepeatSurvivesReopen() = runBlocking {
        val original = seven.copy(settings = RingSettings(minutes = 3, limit = 1, auto = 1))
        open(sunday).use { it.save(original) }
        open(sunday.plusSeconds(3600)).use { repo ->
            val first = repo.consumePlan(scheduled.single())!!
            assertEquals(AlarmAccess.Ready, repo.repeat(first, true))
        }
        open(sunday.plusSeconds(3780)).use { repo ->
            val plan = repo.find(original.id)!!
            assertEquals(original, plan.alarm)
            assertEquals(sunday.plusSeconds(3780), plan.nextAt)
            assertFalse(plan.repeats.canSnooze(original.settings))
            assertEquals(plan, repo.consumePlan(plan.event!!))
            assertEquals(AlarmAccess.Ready, repo.repeat(plan, false))
            assertEquals(RepeatCount(1, 1), repo.find(original.id)!!.repeats)
        }
    }

    @Test fun upgradeFromFirstSchema() = runBlocking {
        context.openOrCreateDatabase(file, 0, null).use {
            it.execSQL("CREATE TABLE alarms (id TEXT NOT NULL PRIMARY KEY, label TEXT NOT NULL, millisOfDay INTEGER NOT NULL, weekdays INTEGER NOT NULL, enabled INTEGER NOT NULL, nextAt INTEGER)")
            it.execSQL("INSERT INTO alarms VALUES ('old','Early',25200000,0,1,${sunday.plusSeconds(3600).toEpochMilli()})")
            it.version = 1
        }
        open(sunday).use {
            val plan = it.find("old")!!
            assertEquals(RingSettings(), plan.alarm.settings)
            assertEquals(sunday.plusSeconds(3600), plan.nextAt)
        }
    }

    @After fun cleanup() {
        context.deleteDatabase(file)
    }

    @Test fun reopenRestoresIndependentChoicesAndNearestEvent() = runBlocking {
        val repeating = seven.copy(days = setOf(SUNDAY, MONDAY))
        val earlier = Alarm(LocalTime.of(6, 30))
        open(sunday).use { repo ->
            repo.save(repeating)
            repo.save(earlier)
            assertEquals(earlier.id, repo.nearest.first()?.id)
            repo.setEnabled(earlier.id, false)
        }
        scheduled.clear()
        open(sunday.plusSeconds(5)).use { repo ->
            repo.restore()
            assertEquals(repeating, repo.find(seven.id)?.alarm)
            assertEquals(earlier.copy(enabled = false), repo.find(earlier.id)?.alarm)
            assertEquals(2, repo.plans.first().size)
            assertEquals(repo.nearest.first(), scheduled.single())
        }
    }

    @Test fun editAndDeleteCancelOnlyTheirOwnEvent() = runBlocking {
        val other = Alarm(seven.time)
        open(sunday).use { repo ->
            repo.save(other)
            repo.save(seven)
            val old = repo.find(seven.id)!!.event!!
            repo.save(seven.copy(time = LocalTime.of(7, 20)))
            assertFalse(old in scheduled)
            assertEquals(2, scheduled.size)
            assertTrue(repo.find(seven.id)!!.event in scheduled)
        }
        open(sunday.plusSeconds(3600)).use { repo ->
            assertNull(repo.consumeAlarm(AlarmEvent(seven.id, sunday.plusSeconds(3600).toEpochMilli())))
            repo.delete(seven.id)
            assertNull(repo.find(seven.id))
            assertEquals(other.id, scheduled.single().id)
        }
    }

    @Test fun deliveryAcceptedOnceEvenWithTwoCallbacks() = runBlocking {
        open(sunday).use { repo ->
            repo.save(seven)
            assertNull(repo.consumeAlarm(scheduled.single()))
        }
        val event = scheduled.single()
        open(sunday.plusSeconds(3600)).use { repo ->
            val results = List(2) { async { repo.consumeAlarm(event) } }.awaitAll()
            assertEquals(listOf(seven), results.filterNotNull())
            assertFalse(repo.find(seven.id)!!.alarm.enabled)
            assertNull(repo.nearest.first())
            assertTrue(scheduled.isEmpty())
            repo.setEnabled(seven.id, true)
            assertEquals(sunday.plusSeconds(90000), repo.find(seven.id)?.nextAt)
        }
    }

    @Test fun repeatSchedulesNextWeekdayAndRejectsDuplicate() = runBlocking {
        open(sunday).use { it.save(seven.copy(days = setOf(MONDAY, SUNDAY))) }
        val event = scheduled.single()
        open(sunday.plusSeconds(3601)).use { repo ->
            assertEquals(seven.label, repo.consumeAlarm(event)?.label)
            assertNull(repo.consumeAlarm(event))
            assertEquals(sunday.plusSeconds(90000).toEpochMilli(), scheduled.single().at)
        }
    }

    @Test fun missedOneShotDoesNotMoveToTomorrow() = runBlocking {
        open(sunday).use { it.save(seven) }
        open(sunday.plusSeconds(4000)).use { repo ->
            repo.restore()
            assertNull(repo.nearest.first())
            assertFalse(repo.find(seven.id)!!.alarm.enabled)
            assertTrue(scheduled.isEmpty())
        }
    }

    @Test fun permissionFailurePreservesSelectionForRestore() = runBlocking {
        open(sunday).use { repo ->
            access = AlarmAccess.ExactAlarmsDisabled
            assertEquals(access, repo.save(seven))
            assertTrue(scheduled.isEmpty())
            assertTrue(repo.find(seven.id)!!.alarm.enabled)
            access = AlarmAccess.Ready
            assertEquals(access, repo.restore())
            assertEquals(repo.nearest.first(), scheduled.single())
        }
    }
}
