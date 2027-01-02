package com.jover.alarm.core.alarm

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.core.schedule.AlarmEvent
import com.jover.alarm.core.schedule.AlarmScheduler

internal class AndroidAlarmScheduler(
    private val app: Application,
    private val home: Class<out Activity>,
) : AlarmScheduler {
    private val manager = app.getSystemService(AlarmManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)

    fun access(): AlarmAccess = when {
        !manager.canScheduleExactAlarms() -> AlarmAccess.ExactAlarmsDisabled
        !notifications.areNotificationsEnabled() ||
            notifications.getNotificationChannel(AlarmEngine.CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE ->
            AlarmAccess.NotificationsDisabled
        else -> AlarmAccess.Ready
    }

    override fun schedule(event: AlarmEvent): AlarmAccess {
        val access = access()
        if (access != AlarmAccess.Ready) {
            cancel(event)
            return access
        }
        val show = PendingIntent.getActivity(app, 0, Intent(app, home), PendingIntent.FLAG_IMMUTABLE)
        val operation = PendingIntent.getForegroundService(
            app, 0, AlarmService.intent(app, event), PendingIntent.FLAG_IMMUTABLE,
        )
        return try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(maxOf(event.at, System.currentTimeMillis() + 100), show), operation)
            AlarmAccess.Ready
        } catch (_: SecurityException) {
            operation.cancel()
            AlarmAccess.ExactAlarmsDisabled
        }
    }

    override fun cancel(event: AlarmEvent) {
        val pending = PendingIntent.getForegroundService(
            app, 0, AlarmService.intent(app, event), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
        ) ?: return
        manager.cancel(pending)
        pending.cancel()
    }
}
