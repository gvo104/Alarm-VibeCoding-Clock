package com.jover.alarm.core.alarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.format.DateFormat
import com.jover.alarm.core.schedule.AlarmEvent
import java.util.Date
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AlarmService : Service() {
    private val engine get() = (application as AlarmOwner).alarms
    private val handler = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private var active: AlarmEvent? = null
    private var current: AlarmState.Ringing? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var output: AlarmOutput? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        val parts = intent.data?.pathSegments
        val at = parts?.getOrNull(1)?.toLongOrNull()
        val event = if (at != null) AlarmEvent(parts.first(), at) else null
        if (intent.action == SNOOZE) {
            if (active == null) stopSelf() else if (active == event) repeatAlarm(true)
            return START_NOT_STICKY
        }
        if (intent.action == STOP) {
            if (active == null || active == event) stopSelf()
            return START_NOT_STICKY
        }
        scope.launch {
            val ringing = event?.let { engine.begin(it) }
            if (event != null && ringing != null) {
                startRinging(event, ringing)
            } else if (active == null) {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun repeatAlarm(manual: Boolean) {
        val ring = current ?: return
        current = null
        releaseOutput()
        scope.launch {
            engine.repository.repeat(ring.plan, manual)
            if (current == null) stopSelf()
        }
    }

    private fun startRinging(event: AlarmEvent, ring: AlarmState.Ringing) {
        if (active != null) releaseOutput()
        active = event
        current = ring
        val settings = ring.plan.alarm.settings
        val duration = settings.seconds * 1000L
        startForeground(
            NOTIFICATION_ID,
            notification(event, ring.title),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JoverAlarm:ring")
            .apply { if (duration > 0) acquire(duration + 5000) else acquire() }
        output = AlarmOutput(this).also { it.start(settings) }
        if (duration > 0) handler.postDelayed({ repeatAlarm(false) }, duration)
    }

    override fun onDestroy() {
        scope.cancel()
        releaseOutput()
        stopForeground(STOP_FOREGROUND_REMOVE)
        active?.let { engine.finish(it.at) }
        super.onDestroy()
    }

    private fun releaseOutput() {
        handler.removeCallbacksAndMessages(null)
        output?.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
    }

    private fun notification(event: AlarmEvent, title: String): Notification {
        val show = PendingIntent.getActivity(
            this, 0,
            Intent(this, engine.ringingScreen).setData(eventUri(event)),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, intent(this, event).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val later = PendingIntent.getService(this, 0, snooze(this, event), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, AlarmEngine.CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentTitle(title)
            .setContentText(DateFormat.getTimeFormat(this).format(Date(event.at)))
            .setContentIntent(show)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (current?.canSnooze == true) addAction(Notification.Action.Builder(null, "Отложить", later).build())
            }
            .addAction(Notification.Action.Builder(null, getString(R.string.alarm_stop), stop).build())
            .apply { if (engine.canShowFullScreen()) setFullScreenIntent(show, true) }
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val SNOOZE = "com.jover.alarm.SNOOZE"
        internal fun snooze(context: Context, event: AlarmEvent) = intent(context, event).setAction(SNOOZE)
        private const val STOP = "com.jover.alarm.STOP"
        private fun eventUri(event: AlarmEvent) = Uri.Builder().scheme("joveralarm").authority("ring")
            .appendPath(event.id).appendPath(event.at.toString()).build()

        internal fun intent(context: Context, event: AlarmEvent): Intent =
            Intent(context, AlarmService::class.java).setData(eventUri(event))
    }
}
