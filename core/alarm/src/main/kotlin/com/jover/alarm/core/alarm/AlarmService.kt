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
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.core.schedule.AlarmEvent
import java.util.Date
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AlarmService : Service() {
    private val engine get() = (application as AlarmOwner).alarms
    private val handler = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private val commands = Mutex()
    private var waiting = emptyList<String>()
    private var handledId = 0
    private var current: AlarmState.Ringing? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var output: AlarmOutput? = null

    override fun onCreate() {
        super.onCreate()
        engine.ensureChannel()
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        // AlarmManager used getForegroundService. Even a stale or denied delivery must
        // enter the foreground before we can discard it. Defer the silent placeholder
        // and use a separate ID so it cannot suppress the real full-screen notification.
        if (intent.action == null && current == null) {
            val checking = Notification.Builder(this, AlarmEngine.CHANNEL)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle(getString(R.string.checking_alarm))
                .setOnlyAlertOnce(true)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
                .build()
            startForeground(CHECKING_ID, checking, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }
        val parts = intent.data?.pathSegments
        val at = parts?.getOrNull(1)?.toLongOrNull()
        val event = if (at != null) AlarmEvent(parts.first(), at) else null
        // Deliveries, timeout and user commands may arrive while Room is suspended.
        scope.launch {
            commands.withLock {
                handledId = startId
                if (event != null) handle(event, intent)
                if (current == null) stopSelf(startId)
            }
        }
        return START_REDELIVER_INTENT
    }

    private suspend fun handle(event: AlarmEvent, intent: Intent) {
        // Permission may have been revoked since AlarmManager accepted this appointment.
        if (intent.action == null && engine.access() != AlarmAccess.Ready) return
        if (intent.action == null && event.id != AlarmEngine.RECOVER) engine.begin(event)
        if (current == null) {
            playNext()
        } else if (intent.action == null) {
            waiting = engine.pending().filterNot { it.event == current?.event }.map { it.title }
            publish(checkNotNull(current))
        }
        val ring = current ?: return
        if (ring.event != event) return
        when (intent.action) {
            STOP -> advance()
            SNOOZE -> if (ring.canSnooze) advance(repeat = true)
            SKIP -> {
                val ids = intent.getStringArrayExtra("ids") ?: return
                val times = intent.getLongArrayExtra("times") ?: return
                if (ids.size != times.size) return
                val targets = ids.indices.mapTo(mutableSetOf()) { AlarmEvent(ids[it], times[it]) }
                if (engine.repository.skip(ring.plan, targets)) advance()
            }
        }
    }

    private suspend fun advance(repeat: Boolean? = null) {
        val previous = current ?: return
        current = null
        releaseOutput()
        if (repeat != null) engine.repository.repeat(previous.plan, repeat)
        else engine.repository.finish(previous.event)
        playNext()
    }

    private suspend fun playNext() {
        val pending = engine.pending()
        waiting = pending.drop(1).map { it.title }
        val next = pending.firstOrNull()
        if (next == null || engine.access() != AlarmAccess.Ready) {
            engine.present(null)
        } else {
            if (next.endsAt == null) engine.repository.started(next.event)
            startRinging(next)
        }
    }

    private fun publish(ring: AlarmState.Ringing) {
        val visible = ring.copy(waiting = waiting)
        engine.present(visible)
        startForeground(
            NOTIFICATION_ID,
            notification(visible),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
    }

    private fun startRinging(ring: AlarmState.Ringing) {
        current = ring
        publish(ring)
        val settings = ring.plan.playback
        val duration = ring.endsAt?.let { (it - System.currentTimeMillis()).coerceAtLeast(1L) }
            ?: (settings.seconds * 1000L)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JoverAlarm:ring")
            .apply { if (duration > 0) acquire(duration + 5000) else acquire() }
        output = AlarmOutput(this).also { it.start(settings) }
        if (duration > 0) handler.postDelayed({
            scope.launch {
                commands.withLock {
                    if (current?.event == ring.event) {
                        advance(repeat = false)
                        if (current == null) stopSelf(handledId)
                    }
                }
            }
        }, duration)
    }

    override fun onDestroy() {
        scope.cancel()
        releaseOutput()
        stopForeground(STOP_FOREGROUND_REMOVE)
        engine.present(null)
        super.onDestroy()
    }

    private fun releaseOutput() {
        handler.removeCallbacksAndMessages(null)
        output?.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
    }

    private fun notification(ring: AlarmState.Ringing): Notification {
        val event = ring.event
        val show = PendingIntent.getActivity(
            this, 0,
            Intent(this, engine.ringingScreen).setData(eventUri(event)),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, stop(this, event), PendingIntent.FLAG_IMMUTABLE,
        )
        val later = PendingIntent.getService(this, 0, snooze(this, event), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, AlarmEngine.CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentTitle(ring.title)
            .setOnlyAlertOnce(true)
            .setContentText(buildString {
                append(DateFormat.getTimeFormat(this@AlarmService).format(Date(event.at)))
                ring.waiting.firstOrNull()?.let { append(" · В очереди — $it") }
            })
            .setContentIntent(show)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (ring.canSnooze) addAction(Notification.Action.Builder(
                    null, "Отложить на ${ring.plan.alarm.settings.minutes} мин", later,
                ).build())
            }
            .addAction(Notification.Action.Builder(null, getString(R.string.alarm_stop), stop).build())
            .apply { if (engine.canShowFullScreen()) setFullScreenIntent(show, true) }
            .build()
    }

    companion object {
        private const val CHECKING_ID = 2
        private const val NOTIFICATION_ID = 1
        private const val SNOOZE = "com.jover.alarm.SNOOZE"
        internal fun snooze(context: Context, event: AlarmEvent) = intent(context, event).setAction(SNOOZE)
        private const val STOP = "com.jover.alarm.STOP"
        private const val SKIP = "com.jover.alarm.SKIP"
        internal fun stop(context: Context, event: AlarmEvent) = intent(context, event).setAction(STOP)

        internal fun skip(context: Context, ring: AlarmState.Ringing): Intent {
            val events = ring.schedule.targets.toList()
            return intent(context, ring.event).setAction(SKIP)
                .putExtra("ids", events.map { it.id }.toTypedArray())
                .putExtra("times", events.map { it.at }.toLongArray())
        }

        private fun eventUri(event: AlarmEvent) = Uri.Builder().scheme("joveralarm").authority("ring")
            .appendPath(event.id).appendPath(event.at.toString()).build()

        internal fun intent(context: Context, event: AlarmEvent): Intent =
            Intent(context, AlarmService::class.java).setData(eventUri(event))
    }
}
