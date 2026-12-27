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

internal class AlarmOutput(private val context: Context) {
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

    fun start() {
        // Keep vibration independent of the selected system ringtone.
        vibrator.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500, 900), 0),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Log.w(TAG, "Alarm audio focus denied")
            return
        }
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            tone = RingtoneManager.getRingtone(context, uri)
            tone?.apply {
                audioAttributes = attributes
                isLooping = true
                play()
            } ?: Log.w(TAG, "No system alarm tone available")
        } catch (error: RuntimeException) {
            Log.e(TAG, "Cannot play the system alarm tone", error)
        }
    }

    fun stop() {
        vibrator.cancel()
        tone?.stop()
        audio.abandonAudioFocusRequest(focus)
    }

    private companion object {
        const val TAG = "JoverAlarm"
    }
}
