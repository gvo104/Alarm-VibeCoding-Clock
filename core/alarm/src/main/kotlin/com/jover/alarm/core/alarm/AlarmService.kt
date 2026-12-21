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
import java.util.Date

class AlarmService : Service() {
    private val engine get() = (application as AlarmOwner).alarms
    private val handler = Handler(Looper.getMainLooper())
    private var activeAt: Long? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var output: AlarmOutput? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        val at = intent.data?.lastPathSegment?.toLongOrNull()
        if (intent.action == STOP) {
            if (activeAt == null || activeAt == at) stopSelf()
            return START_NOT_STICKY
        }
        // An old or duplicate delivery must never interrupt a newer alarm.
        if (activeAt != null) return START_NOT_STICKY
        if (at == null || !engine.begin(at)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        activeAt = at
        startForeground(
            NOTIFICATION_ID,
            notification(at),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JoverAlarm:ring")
            .apply { acquire(AlarmEngine.RING_DURATION_MS + 5_000) }
        handler.postDelayed({ stopSelf() }, AlarmEngine.RING_DURATION_MS)
        output = AlarmOutput(this).also { it.start() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        output?.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        activeAt?.let(engine::finish)
        super.onDestroy()
    }

    private fun notification(at: Long): Notification {
        val show = PendingIntent.getActivity(
            this, 0,
            Intent(this, engine.ringingScreen).setData(eventUri(at)),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, intent(this, at).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, AlarmEngine.CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentTitle(getString(R.string.alarm_notification))
            .setContentText(DateFormat.getTimeFormat(this).format(Date(at)))
            .setContentIntent(show)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, getString(R.string.alarm_stop), stop).build())
            .apply { if (engine.canShowFullScreen()) setFullScreenIntent(show, true) }
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val STOP = "com.jover.alarm.STOP"
        private fun eventUri(at: Long) = Uri.parse("joveralarm://ring/$at")

        internal fun intent(context: Context, at: Long): Intent =
            Intent(context, AlarmService::class.java).setData(eventUri(at))
    }
}
