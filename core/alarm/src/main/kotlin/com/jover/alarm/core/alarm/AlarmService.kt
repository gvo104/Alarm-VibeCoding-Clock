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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AlarmService : Service() {
    private val engine get() = (application as AlarmOwner).alarms
    private val handler = Handler(Looper.getMainLooper())
    private val scope = MainScope()
    private val commands = Mutex()
    private val queue = ArrayDeque<AlarmState.Ringing>()
    private var handledId = 0
    private var current: AlarmState.Ringing? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var output: AlarmOutput? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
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
        return START_NOT_STICKY
    }

    private suspend fun handle(event: AlarmEvent, intent: Intent) {
        val ring = current
        if (intent.action == null) {
            val arrival = engine.begin(event) ?: return
            if (ring == null) startRinging(arrival)
            else {
                queue.addLast(arrival)
                publish(ring)
            }
            return
        }
        if (ring == null || ring.event != event) return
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
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            val alarm = engine.repository.find(next.event.id)?.alarm ?: continue
            if (alarm.groupId != next.plan.alarm.groupId || (!alarm.enabled && alarm.days.isNotEmpty())) continue
            if (alarm.groupId?.let { engine.repository.group(it)?.enabled != true } == true) continue
            startRinging(next)
            return
        }
        engine.present(null)
    }

    private fun publish(ring: AlarmState.Ringing) {
        val visible = ring.copy(waiting = queue.map { it.title })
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
        val duration = settings.seconds * 1000L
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
