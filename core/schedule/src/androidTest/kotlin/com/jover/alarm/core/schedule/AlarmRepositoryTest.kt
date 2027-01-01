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

    @Test fun groupPauseExceptionsCopyAndRemoval() = runBlocking {
        val work = AlarmGroup("Работа")
        val study = AlarmGroup("Учёба")
        val first = seven.join(work)
        val off = Alarm(LocalTime.of(7, 10), enabled = false)
        val last = Alarm(LocalTime.of(7, 20)).join(work).copy(personal = setOf(Field.TONE))
        open(sunday).use { repo ->
            repo.save(off)
            repo.saveGroup(GroupEdit(work, additions = setOf(off.id)))
            repo.saveGroup(GroupEdit(study))
            repo.save(first)
            repo.save(last)
            repo.saveGroup(GroupEdit(work.copy(enabled = false)))
            assertTrue(scheduled.isEmpty())
            assertTrue(repo.find(first.id)!!.alarm.enabled)
            assertFalse(repo.find(off.id)!!.alarm.enabled)
        }
        open(sunday).use { repo ->
            val newSettings = RingSettings(tone = "birds", seconds = 180)
            repo.saveGroup(GroupEdit(work.copy(settings = newSettings)))
            assertEquals(setOf(first.id, last.id), scheduled.map { it.id }.toSet())
            assertEquals(newSettings, repo.find(first.id)!!.alarm.settings)
            assertEquals(newSettings, repo.find(off.id)!!.alarm.settings)
            val personal = repo.find(last.id)!!.alarm
            assertEquals("default", personal.settings.tone)
            assertEquals(180, personal.settings.seconds)
            val copy = personal.independentCopy().join(study, keepOwn = true)
            repo.save(copy)
            assertFalse(repo.find(copy.id)!!.alarm.enabled)
            assertEquals(study.id, repo.find(copy.id)!!.alarm.groupId)
            repo.save(personal.copy(personal = emptySet()))
            assertEquals(newSettings, repo.find(last.id)!!.alarm.settings)
            repo.deleteGroup(work.id)
            assertNull(repo.find(first.id)!!.alarm.groupId)
            assertEquals(newSettings, repo.find(first.id)!!.alarm.settings)
            assertEquals(personal.settings, repo.find(copy.id)!!.alarm.settings)
        }
    }

    @Test fun pausedOneShotExpiresWhileWeeklyResumes() = runBlocking {
        val group = AlarmGroup("Работа", enabled = false)
        val weekly = Alarm(seven.time, setOf(SUNDAY)).join(group)
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(group))
            repo.save(seven.join(group))
            repo.save(weekly)
            assertTrue(scheduled.isEmpty())
        }
        open(sunday.plusSeconds(7200)).use { repo ->
            repo.saveGroup(GroupEdit(group.copy(enabled = true)))
            assertFalse(repo.find(seven.id)!!.alarm.enabled)
            assertEquals(weekly.id, scheduled.single().id)
        }
    }

    @Test fun frozenCascadeSurvivesReopenAndRepeat() = runBlocking {
        val group = AlarmGroup("Аэропорт", cascade = true)
        val first = seven.join(group)
        val middle = Alarm(LocalTime.of(7, 20)).join(group)
        val last = Alarm(LocalTime.of(7, 40)).join(group)
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(group))
            for (alarm in listOf(first, middle, last)) repo.save(alarm)
        }
        open(sunday.plusSeconds(3600)).use { repo ->
            val ring = repo.consumePlan(repo.find(first.id)!!.event!!)!!
            assertEquals(0, ring.step!!.index)
            repo.repeat(ring, true)
            assertEquals(ring.playback, repo.find(first.id)!!.playback)
        }
        open(sunday.plusSeconds(4800)).use { repo ->
            val ring = repo.consumePlan(repo.find(middle.id)!!.event!!)!!
            assertEquals(1, ring.step!!.index)
            assertEquals(60, ring.playback.startPercent)
            assertFalse(repo.find(last.id)!!.playback.fade)
            repo.saveGroup(GroupEdit(group.copy(cascade = false)))
            assertEquals(last.settings, repo.find(last.id)!!.playback)
        }
    }

    @Test fun pauseCancelsSnoozeWithoutRevivingIt() = runBlocking {
        val group = AlarmGroup("Работа")
        val weekly = seven.copy(days = setOf(SUNDAY)).join(group)
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(group))
            repo.save(weekly)
        }
        open(sunday.plusSeconds(3600)).use { repo ->
            val event = scheduled.single()
            scheduled.remove(event)
            val ring = repo.consumePlan(event)!!
            repo.repeat(ring, true)
            val snooze = scheduled.single()
            assertEquals(sunday.plusSeconds(4200).toEpochMilli(), snooze.at)
            repo.saveGroup(GroupEdit(group.copy(enabled = false)))
            assertTrue(scheduled.isEmpty())
            repo.saveGroup(GroupEdit(group))
            assertEquals(sunday.plusSeconds(7 * 86400L + 3600).toEpochMilli(), scheduled.single().at)
            assertFalse(repo.find(weekly.id)!!.isRepeat)
        }
    }

    @Test fun upgradeFromSecondSchemaPreservesSettingsAndCounts() = runBlocking {
        val at = sunday.plusSeconds(3600).toEpochMilli()
        val settings = """{"tone":"default","name":"","vibration":"DOUBLE","seconds":30,"fade":false,
            "start":20,"ramp":20,"snooze":true,"minutes":3,"limit":5,"auto":2}"""
        context.openOrCreateDatabase(file, 0, null).use {
            it.execSQL("CREATE TABLE alarms (id TEXT NOT NULL PRIMARY KEY, label TEXT NOT NULL, millisOfDay INTEGER NOT NULL, weekdays INTEGER NOT NULL, enabled INTEGER NOT NULL, nextAt INTEGER, day INTEGER, settings TEXT, manual INTEGER, automatic INTEGER)")
            it.execSQL("INSERT INTO alarms VALUES ('old','Early',25200000,0,1,?,NULL,?,1,1)", arrayOf(at, settings))
            it.version = 2
        }
        open(sunday).use {
            val plan = it.find("old")!!
            assertNull(plan.alarm.groupId)
            assertEquals(RepeatCount(1, 1), plan.repeats)
            assertEquals(Vibration.DOUBLE, plan.alarm.settings.vibration)
            assertTrue(plan.alarm.settings.autoEnabled)
            assertEquals(at, plan.event!!.at)
            assertTrue(it.groups.first().isEmpty())
        }
    }

    @Test fun seriesIsAtomicAndEachAlarmIsIndependent() = runBlocking {
        val group = AlarmGroup("Работа", settings = RingSettings(seconds = 30), cascade = true)
        val series = AlarmSeries(seven.time, days = setOf(MONDAY, FRIDAY), groupId = group.id)
        val preview = series.preview(emptyList(), sunday, UTC)
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(group))
            val results = List(2) { async { repo.createSeries(preview) } }.awaitAll()
            assertEquals(1, results.count { it?.created == 3 })
            assertEquals(3, scheduled.size)
            val plans = repo.plans.first()
            assertEquals(3, plans.map { it.alarm.id }.distinct().size)
            assertTrue(plans.all { it.alarm.settings == group.settings && it.alarm.personal.isEmpty() })
            assertEquals(3, group.steps(plans).size)
            repo.save(plans[1].alarm.copy(days = setOf(MONDAY)))
            repo.setEnabled(plans[0].alarm.id, false)
            assertEquals(plans[2], repo.find(plans[2].alarm.id))
            assertEquals(2, scheduled.size)
        }
    }

    @Test fun pausedSeriesSkipsDuplicatesAndKeepsPersonalValues() = runBlocking {
        val group = AlarmGroup("Ночь", enabled = false)
        val existing = seven.copy(enabled = false, settings = RingSettings(minutes = 15)).join(group, true)
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(group))
            repo.save(existing)
            val series = AlarmSeries(seven.time, groupId = group.id)
            val preview = series.preview(repo.plans.first(), sunday, UTC)
            assertEquals(SeriesResult(2, AlarmAccess.Ready, true), repo.createSeries(preview))
            assertTrue(scheduled.isEmpty())
            assertEquals(existing, repo.find(existing.id)!!.alarm)
            assertTrue(series.preview(repo.plans.first(), sunday, UTC).missing.isEmpty())
        }
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(group.copy(enabled = true)))
            assertEquals(2, scheduled.size)
            assertEquals(existing, repo.find(existing.id)!!.alarm)
        }
    }

    @Test fun stalePreviewCannotRollToTomorrowOrRecreateRemovedGroup() = runBlocking {
        val series = AlarmSeries(seven.time)
        open(sunday.plusSeconds(3600)).use { repo ->
            assertNull(repo.createSeries(series.preview(emptyList(), sunday, UTC)))
            val absent = series.copy(groupId = "absent")
            assertNull(repo.createSeries(absent.preview(emptyList(), sunday, UTC)))
            assertTrue(repo.plans.first().isEmpty())
            assertTrue(scheduled.isEmpty())
        }
    }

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
