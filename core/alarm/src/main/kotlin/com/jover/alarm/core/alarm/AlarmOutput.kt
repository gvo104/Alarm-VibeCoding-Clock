package com.jover.alarm.core.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log

import com.jover.alarm.core.schedule.*

class AlarmOutput(private val context: Context) {
    private val vibrator = context.getSystemService(VibratorManager::class.java).defaultVibrator
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .build()
    private var tone: Ringtone? = null

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var vibrating = false

    fun start(settings: RingSettings, preview: Boolean = false) {
        stop()
        if (settings.vibration != Vibration.OFF) {
            vibrating = true
            vibrator.vibrate(
                VibrationEffect.createWaveform(settings.vibration.pattern, if (preview) -1 else 0),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
            )
        }
        if (settings.tone == "silent") return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Log.w(TAG, "Alarm audio focus denied")
            return
        }
        val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val selected = if (settings.tone == "default") fallback else android.net.Uri.parse(settings.tone)
        val ramp = if (preview) 0L else settings.rampMillis
        val initial = if (ramp == 0L) 1f else settings.startPercent / 100f
        for (uri in listOf(selected, fallback, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)).distinct()) {
            try {
                val player = RingtoneManager.getRingtone(context, uri) ?: continue
                tone = player
                player.audioAttributes = attributes
                player.isLooping = !preview
                player.volume = initial
                player.play()
                if (!player.isPlaying) {
                    player.stop()
                    continue
                }
                if (ramp > 0) {
                    val start = android.os.SystemClock.elapsedRealtime()
                    fun step() {
                        val fraction = ((android.os.SystemClock.elapsedRealtime() - start).toFloat() / ramp).coerceAtMost(1f)
                        player.volume = initial + (1f - initial) * fraction
                        if (fraction < 1f) handler.postDelayed({ step() }, 100)
                    }
                    step()
                }
                if (preview) handler.postDelayed({ stop() }, 8000)
                return
            } catch (error: RuntimeException) {
                Log.w(TAG, "Cannot play selected alarm", error)
                tone?.stop()
            }
        }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        if (vibrating) vibrator.cancel()
        vibrating = false
        tone?.stop()
        tone = null
        audio.abandonAudioFocusRequest(focus)
    }

    private companion object {
        const val TAG = "JoverAlarm"
    }
}
