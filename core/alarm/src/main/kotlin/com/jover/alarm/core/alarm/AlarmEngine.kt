package com.jover.alarm.core.alarm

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
    data class Ringing(val at: Long) : AlarmState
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

    // The temporary probe screen shows only its own row. The next home screen can observe all plans.
    val state = combine(repository.plans, ringing) { plans, active ->
        val probe = plans.firstOrNull { it.alarm.id == PROBE }?.event
        active ?: probe?.let { AlarmState.Scheduled(it.at) } ?: AlarmState.Idle
    }.stateIn(scope, SharingStarted.Eagerly, AlarmState.Idle)

    init {
        val channel = NotificationChannel(CHANNEL, app.getString(R.string.alarm_channel), NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(null, null)
        channel.enableVibration(false)
        notifications.createNotificationChannel(channel)
    }

    fun canShowFullScreen(): Boolean =
        Build.VERSION.SDK_INT < 34 || notifications.canUseFullScreenIntent()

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
        if (ringing.value == AlarmState.Ringing(at)) app.stopService(Intent(app, AlarmService::class.java))
    }

    internal suspend fun begin(event: AlarmEvent): Boolean = probeEdits.withLock {
        if (!repository.consume(event)) return false
        ringing.value = AlarmState.Ringing(event.at)
        true
    }

    internal fun finish(at: Long) {
        ringing.compareAndSet(AlarmState.Ringing(at), null)
    }

    internal companion object {
        const val CHANNEL = "alarms"
        const val PROBE = "probe"
        const val TEST_DELAY_MS = 120_000L
        const val RING_DURATION_MS = 120_000L
    }
}
