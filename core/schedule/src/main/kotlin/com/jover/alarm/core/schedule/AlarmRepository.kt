package com.jover.alarm.core.schedule

import android.content.Context
import android.os.SystemClock
import androidx.room.withTransaction
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class PendingRing(val plan: AlarmPlan, val endsAt: Long?)

sealed interface UndoResult {
    data class Applied(val access: AlarmAccess) : UndoResult
    sealed interface Problem : UndoResult
    data object Stale : Problem
    data class Silent(val id: String, val time: LocalTime) : Problem
}

enum class AlarmAccess { Ready, NotificationsDisabled, ExactAlarmsDisabled }

interface AlarmScheduler {
    fun schedule(event: AlarmEvent): AlarmAccess
    fun cancel(event: AlarmEvent)
}

// One owner per database. Serialize edits with deliveries, including their AlarmManager calls.
class AlarmRepository private constructor(
    private val storage: AlarmStorage,
    private val scheduler: AlarmScheduler,
    private val clock: Clock,
    private val zone: () -> ZoneId,
) : AutoCloseable {
    private val database get() = storage.database
    private val dao get() = database.alarms()
    private val mutex = Mutex()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun <T> observe(query: (AlarmDao) -> Flow<T>) = flow {
        mutex.withLock { storage.prepare() }
        emitAll(storage.current.filterNotNull().flatMapLatest { query(it.alarms()) })
    }

    val groups = observe { it.groups() }
    suspend fun group(id: String) = mutex.withLock { storage.prepare(); dao.group(id) }

    val plans = observe { it.observe() }.map { rows -> rows.map(AlarmRow::plan) }
    val nearest = plans.map { list -> list.mapNotNull { it.event }.minByOrNull { it.at } }

    suspend fun find(id: String): AlarmPlan? = mutex.withLock { storage.prepare(); lookup(id) }
    private suspend fun lookup(id: String): AlarmPlan? = dao.find(id)?.plan()

    suspend fun save(alarm: Alarm): AlarmAccess = change {
        val old = lookup(alarm.id)
        val group = alarm.groupId?.let { dao.group(it) ?: return@change AlarmAccess.Ready }
        replace(old, reconcile(old, alarm, group))
    }

    // The snackbar belongs to one exact edit. Never recreate an expired or superseded event.
    suspend fun undoEdit(saved: AlarmPlan, previous: AlarmPlan?): UndoResult = change {
        val now = clock.instant()
        val id = saved.alarm.id
        if (saved.nextAt == null || saved.nextAt <= now || lookup(id) != saved) return@change UndoResult.Stale
        if (previous == null) {
            remove(saved)
            return@change UndoResult.Applied(AlarmAccess.Ready)
        }
        val alarm = previous.alarm
        val at = previous.nextAt ?: previous.pausedAt
        if (alarm.id != id || (at != null && at <= now)) return@change UndoResult.Stale
        val group = alarm.groupId?.let { dao.group(it) ?: return@change UndoResult.Stale }
        if (alarm.enabled && (!alarm.settings.audible || (group?.enabled == false) != (previous.pausedAt != null))) {
            return@change UndoResult.Stale
        }
        if (group != null && alarm.settings.inherit(group.settings, alarm.personal) != alarm.settings) {
            return@change UndoResult.Stale
        }
        UndoResult.Applied(replace(saved, reconcile(previous, alarm, group, now)))
    }

    // Null means the displayed preview has become stale. Never create unreviewed dates.
    suspend fun createSeries(preview: SeriesPreview, excludeId: String? = null): SeriesResult? = change {
        val series = preview.series
        val group = series.groupId?.let { dao.group(it) ?: return@change null }
        val settings = series.ringSettings(group)
        if (!settings.audible) return@change null
        val appointments = database.withTransaction {
            val candidates = dao.members(series.groupId).filterNot { it.id == excludeId }
            val now = clock.instant()
            val zone = zone()
            val actual = series.preview(candidates.map { it.plan() }, now, zone)
            if (actual != preview || actual.error != null) return@withTransaction null
            val plans = actual.missing.map { slot ->
                val alarm = Alarm(slot.time, slot.days, date = slot.date, groupId = group?.id,
                    settings = settings, personal = if (group == null) emptySet() else series.personal)
                reconcile(null, alarm, group, now, zone)
            }
            if (plans.isNotEmpty()) dao.insertSeries(plans.map { it.row() })
            plans
        } ?: return@change null
        var result = AlarmAccess.Ready
        for (plan in appointments) {
            val access = sync(null, plan)
            if (access != AlarmAccess.Ready) result = access
        }
        SeriesResult(appointments.size, result, group?.enabled == false)
    }

    suspend fun setEnabled(id: String, enabled: Boolean): AlarmAccess = change {
        val old = lookup(id) ?: return@change AlarmAccess.Ready
        if (old.alarm.enabled == enabled) return@change AlarmAccess.Ready
        val group = old.alarm.groupId?.let { dao.group(it) }
        replace(old, reconcile(old, old.alarm.copy(enabled = enabled), group))
    }

    // Keep an exact paused instant so resuming cannot silently move an expired one-shot to tomorrow.
    private fun reconcile(
        old: AlarmPlan?, draft: Alarm, group: AlarmGroup?,
        now: Instant = clock.instant(), zone: ZoneId = this.zone(),
    ): AlarmPlan {
        val alarm = if (group == null) draft else draft.copy(
            settings = draft.settings.inherit(group.settings, draft.personal),
        )
        require(!alarm.enabled || alarm.settings.audible)
        var plan = if (old != null && old.alarm.hasSameSchedule(alarm)) {
            old.copy(
                alarm = alarm,
                step = old.step.takeIf { group?.cascade == true && old.alarm.groupId == group.id },
                skipped = old.skipped?.takeIf {
                    group != null && old.alarm.groupId == group.id && it.at > now.toEpochMilli() &&
                        (group.enabled || it.repeats == RepeatCount())
                },
            )
        } else alarm.planAfter(now, zone)
        if (!alarm.enabled) return plan
        if (group?.enabled == false && plan.isRepeat) {
            plan = plan.afterDelivery(now, zone)
            if (!plan.alarm.enabled) return plan
        }
        val held = plan.pausedAt
        if (held != null && held <= now) {
            plan = plan.afterDelivery(now, zone)
            if (!plan.alarm.enabled) return plan
        }
        return when {
            group?.enabled == false -> plan.copy(pausedAt = plan.nextAt ?: plan.pausedAt, nextAt = null, step = null)
            plan.pausedAt != null -> plan.copy(nextAt = plan.pausedAt, pausedAt = null)
            else -> plan
        }
    }

    suspend fun saveGroup(edit: GroupEdit): AlarmAccess = change {
        val group = edit.group
        require(group.name.isNotBlank() && group.settings.audible)
        val members = dao.members(group.id).map { it.plan() }
        val changes = members.map { old ->
            if (old.alarm.id in edit.removals) old to detach(old)
            else old to reconcile(old, old.alarm, group)
        } + edit.additions.mapNotNull { id ->
            val old = lookup(id) ?: return@mapNotNull null
            if (old.alarm.groupId == group.id) return@mapNotNull null
            val joined = old.alarm.join(group, edit.keepOwn)
            old to reconcile(old, joined, group)
        }
        commitGroup(changes) {
            dao.saveGroup(group)
            if (!group.enabled) dao.discardGroup(group.id)
        }
    }

    private fun detach(old: AlarmPlan): AlarmPlan {
        val alarm = old.alarm.join(null).copy(enabled = old.nextAt != null)
        return reconcile(old, alarm, null)
    }

    suspend fun deleteGroup(id: String): AlarmAccess = change {
        val changes = dao.members(id).map { row -> row.plan().let { it to detach(it) } }
        commitGroup(changes) { dao.discardGroup(id); dao.deleteGroup(id) }
    }

    private suspend fun commitGroup(
        changes: List<Pair<AlarmPlan, AlarmPlan>>,
        write: suspend () -> Unit,
    ): AlarmAccess {
        database.withTransaction {
            write()
            for ((_, plan) in changes) dao.save(plan.row())
        }
        var result = AlarmAccess.Ready
        for ((old, plan) in changes) {
            val access = sync(old, plan)
            if (access != AlarmAccess.Ready) result = access
        }
        return result
    }

    // Relative probes must retain the exact instant even during the second occurrence of a local hour.
    suspend fun saveOnce(id: String, at: Long): AlarmAccess = change {
        require(at > clock.millis())
        val instant = Instant.ofEpochMilli(at)
        val alarm = Alarm(id = id, time = instant.atZone(zone()).toLocalTime())
        replace(lookup(id), AlarmPlan(alarm, instant))
    }

    suspend fun delete(id: String) = change {
        val old = lookup(id) ?: return@change
        remove(old)
    }

    private suspend fun remove(old: AlarmPlan) {
        val id = old.alarm.id
        database.withTransaction { dao.delete(id); dao.discard(id) }
        old.event?.let(scheduler::cancel)
    }

    suspend fun consumeAlarm(event: AlarmEvent): Alarm? = consumePlan(event)?.alarm

    suspend fun repeat(plan: AlarmPlan, byUser: Boolean): AlarmAccess? = change {
        val event = checkNotNull(plan.event)
        val old = lookup(event.id)
        val next = old?.let { repeatPlan(it, plan, byUser) }
        database.withTransaction {
            dao.complete(event.id, event.at)
            if (next != null) dao.save(next.row())
        }
        next?.let { sync(old, it) }
    }

    private suspend fun repeatPlan(old: AlarmPlan, plan: AlarmPlan, byUser: Boolean): AlarmPlan? {
        // Unlock may have restored a private label and melody since the alarm started.
        if (!old.alarm.enabled && old.alarm.days.isNotEmpty()) return null
        val alarm = old.alarm.copy(enabled = true)
        val s = alarm.settings
        val counts = plan.repeats.advance(s, byUser) ?: return null
        if (alarm.time != plan.alarm.time || alarm.days != plan.alarm.days || alarm.date != plan.alarm.date ||
            alarm.groupId != plan.alarm.groupId) return null
        if (alarm.groupId?.let { dao.group(it)?.enabled } == false) return null
        val next = clock.instant().plusSeconds(s.minutes * 60L)
        // A scheduled occurrence has priority over a later repeat.
        if (old.nextAt != null && old.nextAt <= next) return null
        return AlarmPlan(alarm, next, counts, step = plan.step, lastDay = old.lastDay)
    }

    suspend fun consumePlan(event: AlarmEvent, enqueue: Boolean = false): AlarmPlan? = change {
        val current = lookup(event.id) ?: return@change null
        val now = clock.instant()
        if (current.event != event || now.toEpochMilli() < event.at) return@change null
        val group = current.alarm.groupId?.let { dao.group(it) }
        if (group?.enabled == false) return@change null
        if (expired(event, now)) {
            replace(current, current.afterDelivery(now, zone()))
            return@change null
        }
        val members = if (group == null) listOf(current) else dao.members(group.id).map { it.plan() }
        val batch = members.coincidences().first { current in it }
        val lead = batch.minWith(compareBy({ it.isRepeat }, { it.alarm.id }))
        val steps = group?.steps(members).orEmpty()
        val step = steps[lead.alarm.id]
        val changes = batch.map { plan ->
            val day = if (plan.isRepeat) plan.lastDay else plan.nextAt!!.atZone(zone()).toLocalDate().toEpochDay()
            plan to plan.afterDelivery(now, zone()).copy(lastDay = day)
        }
        commitGroup(changes) {
            if (enqueue) dao.enqueue(Delivery(lead.alarm.id, lead.event!!.at, lead.alarm.groupId, lead.repeats, step))
            if (step != null) {
                for (member in members) {
                    val frozen = steps[member.alarm.id] ?: continue
                    if (frozen.firstAt == step.firstAt && member !in batch && member.step == null) {
                        dao.save(member.copy(step = frozen).row())
                    }
                }
            }
        }
        lead.copy(step = step)
    }

    suspend fun started(event: AlarmEvent) = change {
        dao.start(event.id, event.at, clock.millis())
    }

    suspend fun finish(event: AlarmEvent) = change {
        dao.complete(event.id, event.at)
    }

    suspend fun pending(): List<PendingRing> = inStore {
        val now = clock.millis()
        val entries = dao.deliveries()
        val active = entries.mapNotNull { item ->
            val alarm = lookup(item.id)?.alarm
            val invalid = alarm == null || alarm.groupId != item.groupId ||
                (!alarm.enabled && alarm.days.isNotEmpty()) ||
                item.groupId?.let { dao.group(it)?.enabled != true } == true
            val seconds = alarm?.settings?.seconds ?: 0
            val end = item.startedAt?.takeIf { seconds > 0 }?.plus(seconds * 1000L)
            if (alarm == null || invalid || item.at > now || now - item.at >= MAX_RECOVERY.toMillis() ||
                (end != null && end <= now)) {
                dao.complete(item.id, item.at)
                return@mapNotNull null
            }
            val plan = AlarmPlan(alarm.copy(enabled = true), Instant.ofEpochMilli(item.at),
                item.repeats, step = item.step)
            PendingRing(plan, end)
        }
        if (entries.size != active.size) storage.checkpoint(snapshot())
        active
    }

    // Reject a stale hold rather than skipping a different set of alarms.
    suspend fun skip(ring: AlarmPlan, expected: Set<AlarmEvent>): Boolean = change {
        val group = ring.alarm.groupId?.let { dao.group(it) } ?: return@change false
        if (!group.enabled || expected.isEmpty()) return@change false
        val now = clock.instant()
        val zone = zone()
        val members = dao.members(group.id).map { it.plan() }
        if (ring.ringSchedule(members, now, zone).targets != expected) return@change false
        val endOfDay = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1)
        val changes = members.filter { it.event in expected }.map { plan ->
            val at = checkNotNull(plan.nextAt)
            val skipped = SkippedOccurrence(ring.event!!.at, at.toEpochMilli(), plan.repeats, plan.step)
            val through = if (ring.step == null) endOfDay else at
            plan to plan.afterDelivery(through, zone).copy(skipped = skipped)
        }
        commitGroup(changes) { dao.complete(ring.alarm.id, ring.event!!.at) }
        true
    }

    suspend fun undoSkip(groupId: String, batch: Long): UndoResult = change {
        val group = dao.group(groupId) ?: return@change UndoResult.Stale
        val now = clock.instant()
        // Validate the entire batch before writing any rows or scheduling any events.
        val changes = dao.members(groupId).mapNotNull { row ->
            val old = row.plan()
            val skip = old.skipped?.takeIf { it.batch == batch && it.at > now.toEpochMilli() }
                ?: return@mapNotNull null
            val at = Instant.ofEpochMilli(skip.at)
            val alarm = old.alarm
            val settings = alarm.settings.inherit(group.settings, alarm.personal)
            if (!settings.audible) return@change UndoResult.Silent(alarm.id, alarm.time)
            val restored = AlarmPlan(alarm.copy(enabled = true, settings = settings), at, skip.repeats,
                step = skip.step, lastDay = old.lastDay)
            old to reconcile(restored, restored.alarm, group, now)
        }
        if (changes.isEmpty()) return@change UndoResult.Stale
        UndoResult.Applied(commitGroup(changes) {})
    }

    suspend fun restore(
        clockChanged: Boolean = false,
        resubmitDue: Boolean = false,
        relativeId: String? = null,
    ): AlarmAccess = change {
        val now = clock.instant()
        val previous = dao.state()
        val current = snapshot()
        val adjustment = ClockChange(previous, current, clockChanged)
        val changes = dao.all().map { row ->
            val old = row.plan()
            val plan = adjustment.update(old, row.id == relativeId)
            val next = when {
                plan.pausedAt != null && plan.pausedAt <= now ->
                    reconcile(plan, plan.alarm, plan.alarm.groupId?.let { dao.group(it) })
                plan.event?.let { expired(it, now) } == true -> plan.afterDelivery(now, zone())
                else -> plan
            }
            old to next
        }
        database.withTransaction {
            for ((old, plan) in changes) if (plan != old) dao.save(plan.row())
            dao.saveState(current.copy(lockedChanges = storage.locked))
        }
        var access = AlarmAccess.Ready
        for ((old, plan) in changes) {
            old.event?.takeIf { it != plan.event }?.let(scheduler::cancel)
            val next = plan.event ?: continue
            // A normal foreground refresh can race a delivery already on its way.
            if (next.at <= now.toEpochMilli() && !resubmitDue && next == old.event) continue
            val result = scheduler.schedule(next)
            if (result != AlarmAccess.Ready) access = result
        }
        access
    }

    private fun snapshot() = ScheduleState(zone = zone().id, wall = clock.millis(),
        elapsed = SystemClock.elapsedRealtime(), boot = storage.bootNumber)

    private fun expired(event: AlarmEvent, now: Instant) =
        now.toEpochMilli() - event.at >= DELIVERY_WINDOW.toMillis()

    private suspend fun replace(old: AlarmPlan?, updated: AlarmPlan): AlarmAccess {
        database.withTransaction {
            dao.save(updated.row())
            if (!updated.alarm.enabled) dao.discard(updated.alarm.id)
        }
        return sync(old, updated)
    }

    private fun sync(old: AlarmPlan?, updated: AlarmPlan): AlarmAccess {
        val next = updated.event
        old?.event?.takeIf { it != next }?.let(scheduler::cancel)
        return next?.let(scheduler::schedule) ?: AlarmAccess.Ready
    }

    private suspend fun <T> change(action: suspend () -> T): T = inStore {
        val result = action()
        storage.checkpoint(snapshot())
        result
    }

    private suspend fun <T> inStore(action: suspend () -> T): T = mutex.withLock {
        // Once an edit starts, leaving the screen must not split the database and system updates.
        withContext(NonCancellable) {
            storage.prepare()
            action()
        }
    }

    override fun close() = storage.close()

    companion object {
        private val MAX_RECOVERY = Duration.ofMinutes(30)
        private val DELIVERY_WINDOW = Duration.ofMinutes(2)

        fun open(
            context: Context,
            scheduler: AlarmScheduler,
            name: String = "alarms.db",
            clock: Clock = Clock.systemUTC(),
            zone: () -> ZoneId = { ZoneId.systemDefault() },
            directBoot: Boolean = false,
        ) = AlarmRepository(
            AlarmStorage(context.applicationContext, name, directBoot),
            scheduler, clock, zone,
        )
    }
}
