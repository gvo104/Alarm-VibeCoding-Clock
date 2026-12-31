package com.jover.alarm.core.schedule

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "alarm_groups")
data class AlarmGroup(
    val name: String,
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val enabled: Boolean = true,
    val settings: RingSettings = RingSettings(),
    val cascade: Boolean = false,
    val gapMinutes: Int = 80,
    val firstSeconds: Int = 30,
) : java.io.Serializable

// Persist names, not ordinals. Equal values can still be explicit personal choices.
enum class Field {
    TONE, VIBRATION, DURATION, FADE, START, RAMP, SNOOZE, MINUTES, LIMIT, AUTO, AUTO_LIMIT
}

fun RingSettings.inherit(common: RingSettings, own: Set<Field>) = copy(
    tone = if (Field.TONE in own) tone else common.tone,
    toneName = if (Field.TONE in own) toneName else common.toneName,
    vibration = if (Field.VIBRATION in own) vibration else common.vibration,
    seconds = if (Field.DURATION in own) seconds else common.seconds,
    fade = if (Field.FADE in own) fade else common.fade,
    startPercent = if (Field.START in own) startPercent else common.startPercent,
    fadeSeconds = if (Field.RAMP in own) fadeSeconds else common.fadeSeconds,
    snooze = if (Field.SNOOZE in own) snooze else common.snooze,
    minutes = if (Field.MINUTES in own) minutes else common.minutes,
    limit = if (Field.LIMIT in own) limit else common.limit,
    autoEnabled = if (Field.AUTO in own) autoEnabled else common.autoEnabled,
    auto = if (Field.AUTO_LIMIT in own) auto else common.auto,
)

fun Alarm.join(group: AlarmGroup?, keepOwn: Boolean = false): Alarm = copy(
    groupId = group?.id,
    personal = if (group != null && keepOwn) Field.entries.toSet() else emptySet(),
    settings = if (keepOwn || group == null) settings else group.settings,
)

fun Alarm.independentCopy() = copy(id = UUID.randomUUID().toString(), enabled = false)

data class GroupEdit(
    val group: AlarmGroup,
    val additions: Set<String> = emptySet(),
    val keepOwn: Boolean = false,
    val removals: Set<String> = emptySet(),
)
