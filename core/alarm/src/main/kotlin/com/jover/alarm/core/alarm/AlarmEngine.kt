package com.jover.alarm.core.alarm

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.core.schedule.AlarmEvent
import com.jover.alarm.core.schedule.AlarmPlan
import com.jover.alarm.core.schedule.AlarmRepository
import com.jover.alarm.core.schedule.RingSchedule
import com.jover.alarm.core.schedule.ringSchedule
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface AlarmOwner {
    val alarms: AlarmEngine
}

sealed interface AlarmState {
    data object Idle : AlarmState
    data class Scheduled(val at: Long) : AlarmState
    data class Ringing(
        val plan: AlarmPlan,
        val title: String,
        val group: String?,
        val schedule: RingSchedule = RingSchedule(),
        val waiting: List<String> = emptyList(),
    ) : AlarmState {
        val event = checkNotNull(plan.event)
        val at get() = event.at
        val canSnooze get() = plan.alarm.id != AlarmEngine.PROBE && plan.repeats.canSnooze(plan.alarm.settings)
    }
}

class AlarmEngine(
    private val app: Application,
    home: Class<out Activity>,
    internal val ringingScreen: Class<out Activity>,
) {
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val scheduler = AndroidAlarmScheduler(app, home)
    val repository = AlarmRepository.open(app, scheduler)
    private val probeEdits = Mutex()
    private val ringing = MutableStateFlow<AlarmState.Ringing?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // A long-running alarm may cross midnight without a database change.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val clock = ringing.transformLatest { active ->
        emit(Unit)
        while (active != null) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            emit(Unit)
        }
    }

    // The probe controls are independent of the regular alarms displayed on the home screen.
    val state = combine(repository.plans, ringing, clock) { plans, active, _ ->
        val probe = plans.firstOrNull { it.alarm.id == PROBE }?.event
        active?.copy(schedule = active.plan.ringSchedule(plans, Instant.now(), ZoneId.systemDefault()))
            ?: probe?.let { AlarmState.Scheduled(it.at) } ?: AlarmState.Idle
    }.stateIn(scope, SharingStarted.Eagerly, AlarmState.Idle)

    init {
        val channel = NotificationChannel(CHANNEL, app.getString(R.string.alarm_channel), NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(null, null)
        channel.enableVibration(false)
        notifications.createNotificationChannel(channel)
        repository.groups.onEach { groups ->
            val active = ringing.value ?: return@onEach
            val id = active.plan.alarm.groupId ?: return@onEach
            if (groups.none { it.id == id && it.enabled }) stop(active.event)
        }.launchIn(scope)
    }

    fun canShowFullScreen(): Boolean =
        Build.VERSION.SDK_INT < 34 || notifications.canUseFullScreenIntent()

    fun access() = scheduler.access()

    suspend fun schedule(): AlarmAccess = probeEdits.withLock {
        if (ringing.value != null || repository.find(PROBE)?.event != null) return AlarmAccess.Ready
        val access = scheduler.access()
        if (access != AlarmAccess.Ready) return access
        repository.saveOnce(PROBE, System.currentTimeMillis() + TEST_DELAY_MS)
    }

    suspend fun moveLater(at: Long): AlarmAccess = probeEdits.withLock {
        if (at <= System.currentTimeMillis() || repository.find(PROBE)?.event?.at != at) return AlarmAccess.Ready
        repository.saveOnce(PROBE, at + 60_000L)
    }

    suspend fun cancel() = probeEdits.withLock { repository.delete(PROBE) }

    fun stop(event: AlarmEvent) {
        if (ringing.value?.event == event) app.startService(AlarmService.stop(app, event))
    }

    fun snooze(event: AlarmEvent) {
        val current = ringing.value ?: return
        if (current.event == event && current.canSnooze) app.startService(AlarmService.snooze(app, event))
    }

    fun skip(ring: AlarmState.Ringing) {
        if (ring.event == ringing.value?.event && ring.schedule.targets.isNotEmpty()) {
            app.startService(AlarmService.skip(app, ring))
        }
    }

    internal suspend fun begin(event: AlarmEvent): AlarmState.Ringing? = probeEdits.withLock {
        val plan = repository.consumePlan(event) ?: return null
        val alarm = plan.alarm
        val group = alarm.groupId?.let { repository.group(it) }
        val title = if (alarm.id == PROBE) app.getString(R.string.alarm_notification)
        else listOfNotNull(group?.name, alarm.label.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { app.getString(R.string.alarm_default) }
        AlarmState.Ringing(plan, title, group?.name)
    }

    internal fun present(ring: AlarmState.Ringing?) {
        ringing.value = ring
    }

    companion object {
        internal const val CHANNEL = "alarms"
        const val PROBE = "probe"
        private const val TEST_DELAY_MS = 120_000L
    }
}
