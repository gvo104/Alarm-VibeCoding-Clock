package com.jover.alarm.core.schedule

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class AlarmAccess { Ready, NotificationsDisabled, ExactAlarmsDisabled }

interface AlarmScheduler {
    fun schedule(event: AlarmEvent): AlarmAccess
    fun cancel(event: AlarmEvent)
}

// One owner per database. Serialize edits with deliveries, including their AlarmManager calls.
class AlarmRepository private constructor(
    private val database: AlarmDatabase,
    private val scheduler: AlarmScheduler,
    private val clock: Clock,
    private val zone: () -> ZoneId,
) : AutoCloseable {
    private val dao = database.alarms()
    private val mutex = Mutex()

    val groups = dao.groups()
    suspend fun group(id: String) = dao.group(id)

    val plans = dao.observe().map { rows -> rows.map(AlarmRow::plan) }
    val nearest = plans.map { list -> list.mapNotNull { it.event }.minByOrNull { it.at } }

    suspend fun find(id: String): AlarmPlan? = dao.find(id)?.plan()

    suspend fun save(alarm: Alarm): AlarmAccess = change {
        val old = find(alarm.id)
        val group = alarm.groupId?.let { dao.group(it) ?: return@change AlarmAccess.Ready }
        replace(old, reconcile(old, alarm, group))
    }

    // Null means the displayed preview has become stale. Never create unreviewed dates.
    suspend fun createSeries(preview: SeriesPreview, excludeId: String? = null): SeriesResult? = change {
        val series = preview.series
        val group = series.groupId?.let { dao.group(it) ?: return@change null }
        val appointments = database.withTransaction {
            val candidates = dao.members(series.groupId).filterNot { it.id == excludeId }
            val now = clock.instant()
            val zone = zone()
            val actual = series.preview(candidates.map { it.plan() }, now, zone)
            if (actual != preview || actual.error != null) return@withTransaction null
            val plans = actual.missing.map { slot ->
                val alarm = Alarm(slot.time, slot.days, date = slot.date).join(group)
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
        val old = find(id) ?: return@change AlarmAccess.Ready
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
        val sameSchedule = old != null && old.alarm.time == alarm.time && old.alarm.date == alarm.date &&
            old.alarm.days == alarm.days && old.alarm.enabled == alarm.enabled
        var plan = if (old != null && sameSchedule) {
            old.copy(alarm = alarm, step = old.step.takeIf { group?.cascade == true && old.alarm.groupId == group.id })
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
            val old = find(id) ?: return@mapNotNull null
            if (old.alarm.groupId == group.id) return@mapNotNull null
            val joined = old.alarm.join(group, edit.keepOwn)
            old to reconcile(old, joined, group)
        }
        commitGroup(changes) { dao.saveGroup(group) }
    }

    private fun detach(old: AlarmPlan): AlarmPlan {
        val alarm = old.alarm.join(null).copy(enabled = old.nextAt != null)
        return reconcile(old, alarm, null)
    }

    suspend fun deleteGroup(id: String): AlarmAccess = change {
        val changes = dao.members(id).map { row -> row.plan().let { it to detach(it) } }
        commitGroup(changes) { dao.deleteGroup(id) }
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
        replace(find(id), AlarmPlan(alarm, instant))
    }

    suspend fun delete(id: String) = change {
        val old = find(id) ?: return@change
        dao.delete(id)
        old.event?.let(scheduler::cancel)
    }

    suspend fun consumeAlarm(event: AlarmEvent): Alarm? = consumePlan(event)?.alarm

    suspend fun repeat(plan: AlarmPlan, byUser: Boolean): AlarmAccess? = change {
        val s = plan.alarm.settings
        val counts = plan.repeats.advance(s, byUser) ?: return@change null
        val old = find(plan.alarm.id) ?: return@change null
        if (old.alarm.copy(enabled = true) != plan.alarm) return@change null
        if (plan.alarm.groupId?.let { dao.group(it)?.enabled } == false) return@change null
        val next = clock.instant().plusSeconds(s.minutes * 60L)
        // A scheduled occurrence has priority over a later repeat.
        if (old.nextAt != null && old.nextAt <= next) return@change null
        replace(old, AlarmPlan(plan.alarm, next, counts, step = plan.step))
    }

    suspend fun consumePlan(event: AlarmEvent): AlarmPlan? = change {
        val current = find(event.id) ?: return@change null
        val now = clock.instant()
        if (current.event != event || now.toEpochMilli() < event.at) return@change null
        val group = current.alarm.groupId?.let { dao.group(it) }
        if (group?.enabled == false) return@change null
        val remaining = current.afterDelivery(now, zone())
        var delivered = current
        database.withTransaction {
            if (group?.cascade == true && current.step == null && !current.isRepeat) {
                val members = dao.members(group.id).map { it.plan() }
                val steps = group.steps(members)
                val step = steps[event.id]
                if (step != null) {
                    delivered = current.copy(step = step)
                    for (member in members) {
                        val frozen = steps[member.alarm.id] ?: continue
                        if (frozen.firstAt == step.firstAt && member.alarm.id != event.id) {
                            dao.save(member.copy(step = frozen).row())
                        }
                    }
                }
            }
            dao.save(remaining.row())
        }
        sync(current, remaining)
        delivered.takeUnless { expired(event, now) }
    }

    // Do not advance an event that Android may already be delivering on a cold start.
    suspend fun restore(): AlarmAccess = change {
        val now = clock.instant()
        var access = AlarmAccess.Ready
        for (row in dao.expiredPaused(now.toEpochMilli())) {
            val plan = row.plan()
            val group = plan.alarm.groupId?.let { dao.group(it) }
            dao.save(reconcile(plan, plan.alarm, group).row())
        }
        for (row in dao.active()) {
            val plan = row.plan()
            val event = checkNotNull(plan.event)
            val result = when {
                expired(event, now) -> replace(plan, plan.afterDelivery(now, zone()))
                event.at > now.toEpochMilli() -> scheduler.schedule(event)
                else -> continue
            }
            if (result != AlarmAccess.Ready) access = result
        }
        access
    }

    private fun expired(event: AlarmEvent, now: Instant) =
        now.toEpochMilli() - event.at >= DELIVERY_WINDOW.toMillis()

    private suspend fun replace(old: AlarmPlan?, updated: AlarmPlan): AlarmAccess {
        dao.save(updated.row())
        return sync(old, updated)
    }

    private fun sync(old: AlarmPlan?, updated: AlarmPlan): AlarmAccess {
        val next = updated.event
        old?.event?.takeIf { it != next }?.let(scheduler::cancel)
        return next?.let(scheduler::schedule) ?: AlarmAccess.Ready
    }

    private suspend fun <T> change(action: suspend () -> T): T = mutex.withLock {
        // Once an edit starts, leaving the screen must not split the database and system updates.
        withContext(NonCancellable) { action() }
    }

    override fun close() = database.close()

    companion object {
        private val DELIVERY_WINDOW = Duration.ofMinutes(2)

        fun open(
            context: Context,
            scheduler: AlarmScheduler,
            name: String = "alarms.db",
            clock: Clock = Clock.systemUTC(),
            zone: () -> ZoneId = { ZoneId.systemDefault() },
        ) = AlarmRepository(
            Room.databaseBuilder(context.applicationContext, AlarmDatabase::class.java, name).build(),
            scheduler, clock, zone,
        )
    }
}
