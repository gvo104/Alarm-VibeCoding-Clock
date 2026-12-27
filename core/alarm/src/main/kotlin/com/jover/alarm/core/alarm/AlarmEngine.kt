package com.jover.alarm.core.alarm

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

interface AlarmOwner {
    val alarms: AlarmEngine
}

sealed interface AlarmState {
    data object Idle : AlarmState
    data class Scheduled(val at: Long) : AlarmState
    data class Ringing(val at: Long) : AlarmState
}

enum class AlarmAccess { Ready, NotificationsDisabled, ExactAlarmsDisabled }

// A single test alarm. UI actions and service callbacks run on the main thread.
class AlarmEngine(
    private val app: Application,
    private val home: Class<out Activity>,
    internal val ringingScreen: Class<out Activity>,
) {
    private val manager = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val prefs = app.getSharedPreferences("alarm_probe", Context.MODE_PRIVATE)
    private val boot = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private val current = MutableStateFlow(restore())
    val state = current.asStateFlow()

    init {
        val channel = NotificationChannel(CHANNEL, app.getString(R.string.alarm_channel), NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(null, null)
        channel.enableVibration(false)
        notifications.createNotificationChannel(channel)
    }

    fun canShowFullScreen(): Boolean =
        Build.VERSION.SDK_INT < 34 || notifications.canUseFullScreenIntent()

    fun schedule(): AlarmAccess {
        if (current.value != AlarmState.Idle) return AlarmAccess.Ready
        if (!manager.canScheduleExactAlarms()) return AlarmAccess.ExactAlarmsDisabled
        if (!notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE
        ) return AlarmAccess.NotificationsDisabled
        val at = System.currentTimeMillis() + TEST_DELAY_MS
        val show = PendingIntent.getActivity(app, 0, Intent(app, home), PendingIntent.FLAG_IMMUTABLE)
        val operation = operation(at)
        try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), operation)
        } catch (_: SecurityException) {
            operation.cancel()
            return AlarmAccess.ExactAlarmsDisabled
        }
        // Keep only the pending event across process death. Never revive a ringing service.
        prefs.edit().putLong("at", at).putInt("boot", boot).apply()
        current.value = AlarmState.Scheduled(at)
        return AlarmAccess.Ready
    }

    fun cancel() {
        val scheduled = current.value as? AlarmState.Scheduled ?: return
        val pending = operation(scheduled.at)
        manager.cancel(pending)
        pending.cancel()
        clear()
    }

    fun stop(at: Long) {
        if (current.value != AlarmState.Ringing(at)) return
        app.stopService(Intent(app, AlarmService::class.java))
    }

    internal fun begin(at: Long): Boolean {
        if (current.value != AlarmState.Scheduled(at)) return false
        prefs.edit().clear().apply()
        current.value = AlarmState.Ringing(at)
        return true
    }

    internal fun finish(at: Long) {
        if (current.value == AlarmState.Ringing(at)) clear()
    }

    private fun clear() {
        prefs.edit().clear().apply()
        current.value = AlarmState.Idle
    }

    private fun restore(): AlarmState {
        val at = prefs.getLong("at", 0)
        if (at == 0L || prefs.getInt("boot", -2) != boot) return AlarmState.Idle
        if (System.currentTimeMillis() - at > RING_DURATION_MS) return AlarmState.Idle
        // A force-stop may have removed the system event while leaving preferences intact.
        if (at > System.currentTimeMillis() && PendingIntent.getForegroundService(
                app, 0, AlarmService.intent(app, at),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ) == null
        ) return AlarmState.Idle
        return AlarmState.Scheduled(at)
    }

    private fun operation(at: Long): PendingIntent = PendingIntent.getForegroundService(
        app, 0, AlarmService.intent(app, at), PendingIntent.FLAG_IMMUTABLE,
    )

    internal companion object {
        const val CHANNEL = "alarms"
        const val TEST_DELAY_MS = 120_000L
        const val RING_DURATION_MS = 120_000L
    }
}
