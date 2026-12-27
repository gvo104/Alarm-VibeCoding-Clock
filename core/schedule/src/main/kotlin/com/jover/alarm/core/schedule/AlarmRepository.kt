package com.jover.alarm.core.schedule

import android.content.Context
import androidx.room.Room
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

    val plans = dao.observe().map { rows -> rows.map(AlarmRow::plan) }
    val nearest = plans.map { list -> list.mapNotNull { it.event }.minByOrNull { it.at } }

    suspend fun find(id: String): AlarmPlan? = dao.find(id)?.plan()

    suspend fun save(alarm: Alarm): AlarmAccess = change {
        val old = find(alarm.id)
        val updated = if (old != null && old.alarm.copy(label = alarm.label, settings = alarm.settings) == alarm) {
            old.copy(alarm = alarm)
        } else {
            alarm.planAfter(clock.instant(), zone())
        }
        replace(old, updated)
    }

    suspend fun setEnabled(id: String, enabled: Boolean): AlarmAccess = change {
        val old = checkNotNull(find(id))
        if (old.alarm.enabled == enabled) return@change AlarmAccess.Ready
        replace(old, old.alarm.copy(enabled = enabled).planAfter(clock.instant(), zone()))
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
        val next = clock.instant().plusSeconds(s.minutes * 60L)
        // A scheduled occurrence has priority over a later repeat.
        if (old.nextAt != null && old.nextAt <= next) return@change null
        replace(old, AlarmPlan(plan.alarm, next, counts))
    }

    suspend fun consumePlan(event: AlarmEvent): AlarmPlan? = change {
        val current = find(event.id) ?: return@change null
        val now = clock.instant()
        if (current.event != event || now.toEpochMilli() < event.at) return@change null
        replace(current, current.afterDelivery(now, zone()))
        current.takeUnless { expired(event, now) }
    }

    // Do not advance an event that Android may already be delivering on a cold start.
    suspend fun restore(): AlarmAccess = change {
        val now = clock.instant()
        var access = AlarmAccess.Ready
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
