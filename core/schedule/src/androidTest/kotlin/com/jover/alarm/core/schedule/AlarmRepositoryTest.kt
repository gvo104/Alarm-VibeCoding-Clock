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

    private suspend fun AlarmRepository.deliver(alarm: Alarm) = consumePlan(find(alarm.id)!!.event!!)!!
    private suspend fun AlarmRepository.following(ring: AlarmPlan) =
        ring.ringSchedule(plans.first(), ring.nextAt!!, UTC)

    @Test fun mondaySkipSurvivesPauseAndRestoresOnlyFutureEvents() = runBlocking {
        val morning = Instant.parse("2026-12-28T07:00:00Z")
        val work = AlarmGroup("Работа")
        val study = AlarmGroup("Учёба")
        val weekdays = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)
        val first = seven.copy(days = weekdays).join(work)
        val off = Alarm(LocalTime.of(7, 10), setOf(MONDAY), enabled = false).join(work)
        val last = Alarm(LocalTime.of(7, 20), weekdays).join(work)
        val other = Alarm(LocalTime.of(7, 15), setOf(MONDAY, WEDNESDAY)).join(study)
        val single = Alarm(LocalTime.of(9, 30))
        open(morning.minusSeconds(600)).use { repo ->
            for (g in listOf(work, study)) repo.saveGroup(GroupEdit(g))
            for (a in listOf(first, off, last, other, single)) repo.save(a)
        }
        open(morning).use { repo ->
            val ring = repo.deliver(first)
            val info = repo.following(ring)
            assertEquals(1, info.count)
            assertEquals(morning.plusSeconds(1200), info.next)
            repo.setEnabled(off.id, true)
            assertEquals(2, repo.following(ring).count)
            assertFalse(repo.skip(ring, info.targets))
            repo.setEnabled(off.id, false)
            assertTrue(repo.skip(ring, info.targets))
            assertEquals(morning.plusSeconds(900), repo.nearest.first()!!.at.let(Instant::ofEpochMilli))
            assertEquals(morning.plusSeconds(86400 + 1200), repo.find(last.id)!!.nextAt)
            assertTrue(repo.find(last.id)!!.alarm.enabled)
            assertEquals(morning.plusSeconds(86400), repo.find(first.id)!!.nextAt)
            repo.saveGroup(GroupEdit(work.copy(enabled = false)))
            repo.saveGroup(GroupEdit(work))
            assertEquals(4, scheduled.size)
        }
        open(morning.plusSeconds(300)).use { repo ->
            repo.restore()
            assertEquals(morning.plusSeconds(86400 + 1200), repo.find(last.id)!!.nextAt)
            repo.undoSkip(work.id, morning.toEpochMilli())
            assertEquals(morning.plusSeconds(1200), repo.find(last.id)!!.nextAt)
            assertEquals(morning.plusSeconds(86400), repo.find(first.id)!!.nextAt)
            assertFalse(repo.find(off.id)!!.alarm.enabled)
            assertTrue(repo.find(single.id)!!.event in scheduled)
        }
    }

    @Test fun nightSkipCrossesMidnightWithoutTouchingBreakfast() = runBlocking {
        val airport = AlarmGroup("Аэропорт", cascade = true)
        val night = listOf("23:30", "00:00", "00:30", "01:00", "08:00").map { Alarm(LocalTime.parse(it)).join(airport) }
        val start = Instant.parse("2026-12-27T23:30:00Z")
        open(start.minusSeconds(300)).use { repo ->
            repo.saveGroup(GroupEdit(airport))
            night.forEach { repo.save(it) }
        }
        open(start).use { repo ->
            val ring = repo.deliver(night.first())
            val info = repo.following(ring)
            assertEquals(3, info.count)
            assertTrue(repo.skip(ring, info.targets))
            assertEquals(night.last().id, scheduled.single().id)
            assertFalse(repo.find(night[1].id)!!.alarm.enabled)
        }
        open(start.plusSeconds(2100)).use { repo ->
            repo.restore()
            assertEquals(night.last().id, scheduled.single().id)
            repo.undoSkip(airport.id, start.toEpochMilli())
            assertEquals(night.drop(2).map { it.id }.toSet(), scheduled.map { it.id }.toSet())
            assertEquals(2, repo.find(night[2].id)!!.step!!.index)
            assertFalse(repo.find(night[1].id)!!.alarm.enabled)
        }
    }

    @Test fun lastStepNeverFallsBackToDayAndNoonSkipsOnlyToday() = runBlocking {
        val g = AlarmGroup("Работа", cascade = true)
        val alarms = listOf("07:00", "07:20", "12:00", "18:00", "18:15", "00:05").map { Alarm(LocalTime.parse(it)).join(g) }
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(g))
            alarms.forEach { repo.save(it) }
        }
        open(sunday.plusSeconds(3600)).use { repo ->
            val ring = repo.deliver(alarms[0])
            assertEquals(setOf(repo.find(alarms[1].id)!!.event), repo.following(ring).targets)
        }
        open(sunday.plusSeconds(4800)).use { repo ->
            val ring = repo.deliver(alarms[1])
            assertNotNull(ring.step)
            assertEquals(0, repo.following(ring).count)
        }
        open(sunday.plusSeconds(21600)).use { repo ->
            val ring = repo.deliver(alarms[2])
            assertNull(ring.step)
            val info = repo.following(ring)
            assertEquals(2, info.count)
            assertTrue(repo.skip(ring, info.targets))
            assertEquals(alarms.last().id, scheduled.single().id)
        }
    }

    @Test fun scheduledAlarmWinsEvenIfRepeatCallbackArrivesFirst() = runBlocking {
        val group = AlarmGroup("Работа")
        val study = AlarmGroup("Учёба")
        val first = seven.join(group)
        val planned = Alarm(LocalTime.of(7, 10), settings = RingSettings(vibration = Vibration.OFF)).join(group, true)
        val other = Alarm(planned.time).join(study)
        val later = Alarm(LocalTime.of(7, 20)).join(group)
        open(sunday).use { repo ->
            for (g in listOf(group, study)) repo.saveGroup(GroupEdit(g))
            for (a in listOf(first, planned, other, later)) repo.save(a)
        }
        open(sunday.plusSeconds(3604)).use { repo -> repo.repeat(repo.deliver(first), true) }
        open(sunday.plusSeconds(4204)).use { repo ->
            val pending = repo.find(planned.id)!!.event!!
            val repeat = repo.find(first.id)!!.event!!
            val ring = repo.consumePlan(repeat)!!
            assertEquals(planned.id, ring.alarm.id)
            assertEquals(Vibration.OFF, ring.playback.vibration)
            assertNull(repo.consumePlan(pending))
            assertNull(repo.consumePlan(repeat))
            assertEquals(other, repo.deliver(other).alarm)
            assertEquals(later.id, scheduled.single().id)
        }
    }

    @Test fun undoEditRestoresExactRepeatAndRejectsLateOrStaleUndo() = runBlocking {
        val group = AlarmGroup("Работа", cascade = true, settings = RingSettings(limit = 1))
        val first = seven.join(group)
        val later = Alarm(LocalTime.of(7, 20)).join(group)
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(group))
            repo.save(first)
            repo.save(later)
        }
        val now = sunday.plusSeconds(3607)
        val (before, saved) = open(now).use { repo ->
            repo.repeat(repo.deliver(first), true)
            val repeat = repo.find(first.id)!!
            assertNotNull(repeat.step)
            assertFalse(repeat.repeats.canSnooze(repeat.alarm.settings))
            repo.save(first.copy(label = "Новая подпись"))
            assertEquals(repeat.nextAt, repo.find(first.id)!!.nextAt)
            val changed = first.copy(time = LocalTime.of(8, 0))
            repo.save(changed)
            val edited = repo.find(first.id)!!
            assertEquals(UndoResult.Applied(AlarmAccess.Ready), repo.undoEdit(edited, repeat))
            assertEquals(repeat, repo.find(first.id))
            assertTrue(repeat.event in scheduled)
            assertFalse(edited.event in scheduled)
            repo.save(changed)
            repo.save(changed.copy(label = "Другая правка"))
            assertEquals(UndoResult.Stale, repo.undoEdit(edited, repeat))
            assertEquals("Другая правка", repo.find(first.id)!!.alarm.label)
            repo.save(changed)
            repeat to edited
        }
        open(before.nextAt!!).use { repo ->
            assertEquals(UndoResult.Stale, repo.undoEdit(saved, before))
            assertEquals(saved, repo.find(first.id))
            assertTrue(saved.event in scheduled)
            assertFalse(before.event in scheduled)
        }
    }

    @Test fun undoSkipRejectsEntireBatchIfOneAlarmWouldBeSilent() = runBlocking {
        val work = AlarmGroup("Работа")
        val first = seven.join(work)
        val other = Alarm(LocalTime.of(7, 10)).join(work)
        val last = Alarm(LocalTime.of(7, 20)).join(work).copy(
            personal = setOf(Field.VIBRATION), settings = RingSettings(vibration = Vibration.OFF),
        )
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(work))
            for (alarm in listOf(first, other, last)) repo.save(alarm)
        }
        open(sunday.plusSeconds(3600)).use { repo ->
            val ring = repo.deliver(first)
            val batch = ring.event!!.at
            assertTrue(repo.skip(ring, repo.following(ring).targets))
            val quiet = work.copy(settings = RingSettings(tone = "silent"))
            repo.saveGroup(GroupEdit(quiet))
            val skipped = repo.plans.first()
            val conflict = UndoResult.Silent(last.id, last.time)
            assertEquals(conflict, repo.undoSkip(work.id, batch))
            assertEquals(skipped, repo.plans.first())
            assertTrue(scheduled.isEmpty())
            repo.saveGroup(GroupEdit(quiet.copy(enabled = false)))
            assertEquals(conflict, repo.undoSkip(work.id, batch))
            assertTrue(repo.plans.first().none { it.alarm.enabled })
            repo.saveGroup(GroupEdit(work.copy(enabled = false)))
            assertEquals(UndoResult.Applied(AlarmAccess.Ready), repo.undoSkip(work.id, batch))
            assertTrue(scheduled.isEmpty())
            assertNotNull(repo.find(last.id)!!.pausedAt)
            repo.saveGroup(GroupEdit(work))
            assertEquals(setOf(other.id, last.id), scheduled.map { it.id }.toSet())
            assertTrue(repo.find(last.id)!!.alarm.settings.audible)
        }
    }

    @Test fun daySkipAndUndoIncludePendingRepeat() = runBlocking {
        val work = AlarmGroup("Работа")
        val first = seven.join(work)
        val second = Alarm(LocalTime.of(7, 5)).join(work)
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(work))
            repo.save(first)
            repo.save(second)
        }
        open(sunday.plusSeconds(3600)).use { repo -> repo.repeat(repo.deliver(first), true) }
        open(sunday.plusSeconds(3900)).use { repo ->
            val ring = repo.deliver(second)
            assertTrue(repo.skip(ring, repo.following(ring).targets))
            assertTrue(scheduled.isEmpty())
            repo.undoSkip(work.id, ring.event!!.at)
            assertEquals(first.id, scheduled.single().id)
            assertEquals(RepeatCount(manual = 1), repo.find(first.id)!!.repeats)
        }
    }

    @Test fun lockedMirrorOmitsPrivateFieldsAndMergesOnlyScheduleChanges() = runBlocking {
        val device = context.createDeviceProtectedStorageContext()
        val group = AlarmGroup("Личное")
        val own = seven.copy(settings = RingSettings(tone = "file:///private", toneName = "Песня"))
            .join(group, keepOwn = true)
        val state = ScheduleState(zone = "UTC", wall = sunday.toEpochMilli(), elapsed = 1200, boot = 1)
        var unlocked = true
        try {
            AlarmStorage(context, file, true) { unlocked }.use { store ->
                store.prepare()
                val primary = store.database.alarms()
                primary.saveGroup(group)
                primary.save(own.planAfter(sunday, UTC).row())
                primary.save(Alarm(LocalTime.NOON, enabled = false).planAfter(sunday, UTC).row())
                store.checkpoint(state)
                unlocked = false
                store.prepare()
                val boot = store.database.alarms()
                assertTrue(device.getDatabasePath(file).exists())
                val row = boot.all().single()
                assertEquals("", row.label)
                assertEquals("", boot.groups().first().single().name)
                assertEquals("default", row.settings!!.tone)
                assertEquals("", row.settings!!.toneName)
                boot.save(row.copy(nextAt = null, enabled = false))
                store.checkpoint(state)
            }
            AlarmStorage(context, file, true) { true }.use { store ->
                store.prepare()
                val rows = store.database.alarms().all()
                assertEquals(2, rows.size)
                assertEquals(own.copy(enabled = false), rows.single { it.id == own.id }.plan().alarm)
            }
        } finally {
            device.deleteDatabase(file)
        }
        Unit
    }

    @Test fun activeAndWaitingSurviveReopenWithRemainingDuration() = runBlocking {
        val other = Alarm(seven.time, label = "Второй")
        val at = sunday.plusSeconds(3600)
        open(sunday).use { repo ->
            repo.save(seven)
            repo.save(other)
        }
        open(at).use { repo ->
            val event = repo.find(seven.id)!!.event!!
            repo.consumePlan(event, enqueue = true)
            repo.started(event)
            repo.consumePlan(repo.find(other.id)!!.event!!, enqueue = true)
        }
        open(at.plusSeconds(20)).use { repo ->
            val queue = repo.pending()
            assertEquals(listOf(seven, other), queue.map { it.plan.alarm })
            assertEquals(at.plusSeconds(120).toEpochMilli(), queue.first().endsAt)
            assertNull(queue.last().endsAt)
            repo.finish(queue.first().plan.event!!)
        }
        open(at.plusSeconds(35)).use { repo ->
            val next = repo.pending().single()
            assertEquals(other, next.plan.alarm)
            repo.repeat(next.plan, true)
            assertTrue(repo.pending().isEmpty())
            assertTrue(repo.find(other.id)!!.isRepeat)
        }
    }

    @Test fun recoveryDropsExpiredPlaybackAndPausedGroup() = runBlocking {
        val group = AlarmGroup("Работа")
        val other = Alarm(seven.time).join(group)
        val at = sunday.plusSeconds(3600)
        open(sunday).use { repo ->
            repo.saveGroup(GroupEdit(group))
            repo.save(seven)
            repo.save(other)
        }
        open(at).use { repo ->
            for (alarm in listOf(seven, other)) {
                val event = repo.find(alarm.id)!!.event!!
                repo.consumePlan(event, enqueue = true)
                if (alarm == seven) repo.started(event)
            }
        }
        open(at.plusSeconds(121)).use { repo ->
            assertEquals(other, repo.pending().single().plan.alarm)
            repo.saveGroup(GroupEdit(group.copy(enabled = false)))
            repo.saveGroup(GroupEdit(group))
            assertTrue(repo.pending().isEmpty())
        }
    }

    @Test fun restoreImmediatelyAfterBootKeepsEventKeyAndDoesNotDuplicate() = runBlocking {
        open(sunday).use { it.save(seven) }
        val original = scheduled.single()
        scheduled.clear()
        open(sunday.plusSeconds(3620)).use { repo ->
            repo.restore(resubmitDue = true)
            repo.restore(resubmitDue = true)
            assertEquals(original, scheduled.single())
            assertNotNull(repo.consumePlan(original))
            repo.restore(resubmitDue = true)
            assertTrue(scheduled.isEmpty())
        }
    }

    @Test fun switchZonePreservesDateAndRetiresOldIntent() = runBlocking {
        open(sunday).use { it.save(seven) }
        val original = scheduled.single()
        AlarmRepository.open(context, scheduler, file, Clock.fixed(sunday, UTC), { java.time.ZoneId.of("America/New_York") }).use { repo ->
            repo.restore()
            assertEquals(sunday.plusSeconds(6 * 3600).toEpochMilli(), scheduled.single().at)
            assertFalse(original in scheduled)
            repo.restore()
            assertEquals(1, scheduled.size)
        }
    }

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

    @Test fun seriesAppliesOverridesOnlyToNewAlarms() = runBlocking {
        val group = AlarmGroup("Работа", settings = RingSettings(seconds = 30))
        val settings = RingSettings(tone = "silent", vibration = Vibration.DOUBLE, minutes = 3)
        val fields = setOf(Field.TONE, Field.VIBRATION, Field.MINUTES)
        val series = AlarmSeries(seven.time, settings = settings, personal = fields)
        open(sunday).use { repo ->
            val invalid = series.copy(settings = settings.copy(vibration = Vibration.OFF))
            assertNull(repo.createSeries(invalid.preview(emptyList(), sunday, UTC)))
            assertTrue(repo.plans.first().isEmpty())
            repo.createSeries(series.preview(emptyList(), sunday, UTC))
            val standalone = repo.plans.first()
            assertEquals(3, standalone.size)
            assertTrue(standalone.all { it.alarm.settings == settings && it.alarm.personal.isEmpty() })
            repo.saveGroup(GroupEdit(group))
            repo.createSeries(series.copy(groupId = group.id).preview(standalone, sunday, UTC))
            repo.saveGroup(GroupEdit(group.copy(settings = RingSettings(seconds = 60, minutes = 10))))
            val grouped = repo.plans.first().map { it.alarm }.filter { it.groupId == group.id }
            assertEquals(3, grouped.size)
            assertTrue(grouped.all { it.settings == settings.copy(seconds = 60) && it.personal == fields })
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
