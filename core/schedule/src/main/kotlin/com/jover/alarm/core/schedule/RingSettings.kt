package com.jover.alarm.core.schedule

enum class Vibration(val pattern: LongArray) {
    OFF(longArrayOf()),
    STANDARD(longArrayOf(0, 500, 300, 500, 900)),
    SHORT(longArrayOf(0, 140, 850)),
    DOUBLE(longArrayOf(0, 160, 140, 160, 800)),
    LONG(longArrayOf(0, 1200, 700)),
    PULSE(longArrayOf(0, 120, 100, 220, 100, 400, 600)),
}

data class RingSettings(
    val tone: String = "default",
    val toneName: String = "",
    val vibration: Vibration = Vibration.STANDARD,
    val seconds: Int = 120, // Zero waits for a manual action.
    val fade: Boolean = true,
    val startPercent: Int = 20,
    val fadeSeconds: Int = 20,
    val snooze: Boolean = true,
    val minutes: Int = 10,
    val limit: Int = 0, // Unlimited
    val auto: Int = 0,
    val autoEnabled: Boolean = auto > 0,
) : java.io.Serializable {
    val audible get() = tone != "silent" || vibration != Vibration.OFF
    val rampMillis get() = when {
        !fade -> 0L
        seconds == 0 -> fadeSeconds * 1000L
        else -> minOf(fadeSeconds * 1000L, seconds * 500L)
    }
}

data class RepeatCount(val manual: Int = 0, val automatic: Int = 0) : java.io.Serializable {
    fun canSnooze(s: RingSettings) = s.snooze && (s.limit == 0 || manual < s.limit)

    fun advance(s: RingSettings, byUser: Boolean): RepeatCount? = when {
        byUser && canSnooze(s) -> copy(manual = manual + 1)
        !byUser && s.seconds > 0 && s.autoEnabled && automatic < s.auto.coerceAtLeast(1) -> copy(automatic = automatic + 1)
        else -> null
    }
}
