package com.jover.alarm.core.alarm

import com.jover.alarm.core.schedule.AlarmPlan
import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.core.schedule.AlarmEvent
import com.jover.alarm.core.schedule.AlarmRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface AlarmOwner {
    val alarms: AlarmEngine
}

sealed interface AlarmState {
    data object Idle : AlarmState
    data class Scheduled(val at: Long) : AlarmState
    data class Ringing(val at: Long, val title: String, val plan: AlarmPlan) : AlarmState {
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

    // The probe controls are independent of the regular alarms displayed on the home screen.
    val state = combine(repository.plans, ringing) { plans, active ->
        val probe = plans.firstOrNull { it.alarm.id == PROBE }?.event
        active ?: probe?.let { AlarmState.Scheduled(it.at) } ?: AlarmState.Idle
    }.stateIn(scope, SharingStarted.Eagerly, AlarmState.Idle)

    init {
        val channel = NotificationChannel(CHANNEL, app.getString(R.string.alarm_channel), NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(null, null)
        channel.enableVibration(false)
        notifications.createNotificationChannel(channel)
        repository.groups.onEach { groups ->
            val active = ringing.value ?: return@onEach
            if (groups.any { it.id == active.plan.alarm.groupId && !it.enabled }) stop(active.at)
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

    fun stop(at: Long) {
        if (ringing.value?.at == at) app.stopService(Intent(app, AlarmService::class.java))
    }

    fun snooze(at: Long) {
        val current = ringing.value ?: return
        if (at == current.at && current.canSnooze) {
            app.startService(AlarmService.snooze(app, current.plan.event!!))
        }
    }

    internal suspend fun begin(event: AlarmEvent): AlarmState.Ringing? = probeEdits.withLock {
        val plan = repository.consumePlan(event) ?: return null
        val alarm = plan.alarm
        val group = alarm.groupId?.let { repository.group(it) }
        val title = if (alarm.id == PROBE) app.getString(R.string.alarm_notification)
        else listOfNotNull(group?.name, alarm.label.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { app.getString(R.string.alarm_default) }
        AlarmState.Ringing(event.at, title, plan).also { ringing.value = it }
    }

    internal fun finish(at: Long) {
        ringing.update { current -> current?.takeUnless { it.at == at } }
    }

    companion object {
        internal const val CHANNEL = "alarms"
        const val PROBE = "probe"
        private const val TEST_DELAY_MS = 120_000L
    }
}
