package com.jover.alarm.core.schedule

import androidx.room.AutoMigration
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import org.json.JSONObject
import androidx.room.Embedded
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "alarms")
internal data class AlarmRow(
    @PrimaryKey val id: String,
    val label: String,
    val millisOfDay: Int,
    val weekdays: Int,
    val enabled: Boolean,
    val nextAt: Long?,
    val day: Long?,
    val settings: RingSettings?,
    val manual: Int?,
    val automatic: Int?,
    val groupId: String?,
    val personal: String?,
    val pausedAt: Long?,
    val lastDay: Long?,
    @Embedded(prefix = "step_") val step: CascadeStep?,
    @Embedded(prefix = "skip_") val skipped: SkippedOccurrence?,
) {
    fun plan() = AlarmPlan(
        alarm = Alarm(
            id = id,
            label = label,
            time = LocalTime.ofNanoOfDay(millisOfDay * 1_000_000L),
            days = DayOfWeek.entries.filterTo(mutableSetOf()) { weekdays and it.bit != 0 },
            enabled = enabled,
            groupId = groupId,
            personal = personal?.split(',')?.map(Field::valueOf)?.toSet().orEmpty(),
            date = day?.let(java.time.LocalDate::ofEpochDay),
            settings = settings ?: RingSettings(),
        ),
        pausedAt = pausedAt?.let(Instant::ofEpochMilli),
        step = step,
        lastDay = lastDay,
        skipped = skipped,
        repeats = RepeatCount(manual ?: 0, automatic ?: 0),
        nextAt = nextAt?.let(Instant::ofEpochMilli),
    )
}

// ISO week, Monday is the low bit. Zero means one-shot.
private val DayOfWeek.bit get() = 1 shl (value - 1)

internal fun AlarmPlan.row() = AlarmRow(
    id = alarm.id,
    groupId = alarm.groupId,
    personal = alarm.personal.takeIf { it.isNotEmpty() }?.joinToString(",") { it.name },
    pausedAt = pausedAt?.toEpochMilli(),
    step = step,
    lastDay = lastDay,
    skipped = skipped,
    day = alarm.date?.toEpochDay(),
    settings = alarm.settings,
    manual = repeats.manual,
    automatic = repeats.automatic,
    label = alarm.label,
    millisOfDay = (alarm.time.toNanoOfDay() / 1_000_000).toInt(),
    weekdays = alarm.days.fold(0) { bits, day -> bits or day.bit },
    enabled = alarm.enabled,
    nextAt = nextAt?.toEpochMilli(),
)

@Entity(tableName = "deliveries", primaryKeys = ["id", "at"])
internal data class Delivery(
    val id: String,
    val at: Long,
    val groupId: String?,
    @Embedded val repeats: RepeatCount,
    @Embedded(prefix = "step_") val step: CascadeStep?,
    val startedAt: Long? = null,
)

@Entity(tableName = "schedule_state")
internal data class ScheduleState(
    @PrimaryKey val id: Int = 1,
    val zone: String,
    val wall: Long,
    val elapsed: Long,
    val boot: Int,
    val lockedChanges: Boolean = false,
)

@Dao
internal interface AlarmDao {
    @Query("SELECT * FROM schedule_state WHERE id = 1")
    suspend fun state(): ScheduleState?

    @Upsert
    suspend fun saveState(state: ScheduleState)

    @Query("SELECT * FROM deliveries ORDER BY rowid")
    suspend fun deliveries(): List<Delivery>

    @Insert
    suspend fun enqueue(delivery: Delivery)

    @Query("UPDATE deliveries SET startedAt = :now WHERE id = :id AND at = :at AND startedAt IS NULL")
    suspend fun start(id: String, at: Long, now: Long)

    @Query("DELETE FROM deliveries WHERE id = :id AND at = :at")
    suspend fun complete(id: String, at: Long)

    @Query("DELETE FROM deliveries WHERE id = :id")
    suspend fun discard(id: String)

    @Query("DELETE FROM deliveries WHERE groupId = :id")
    suspend fun discardGroup(id: String)

    @Query("DELETE FROM deliveries")
    suspend fun clearQueue()

    @Query("DELETE FROM alarms")
    suspend fun clearPlans()

    @Query("DELETE FROM alarm_groups")
    suspend fun clearGroups()

    @Query("SELECT * FROM alarm_groups")
    suspend fun allGroups(): List<AlarmGroup>

    @Query("SELECT * FROM alarms")
    suspend fun all(): List<AlarmRow>

    @Query("SELECT * FROM alarm_groups ORDER BY rowid")
    fun groups(): Flow<List<AlarmGroup>>

    @Query("SELECT * FROM alarm_groups WHERE id = :id")
    suspend fun group(id: String): AlarmGroup?

    @Query("SELECT * FROM alarms WHERE groupId IS :id ORDER BY millisOfDay, id")
    suspend fun members(id: String?): List<AlarmRow>

    @Upsert
    suspend fun saveGroup(group: AlarmGroup)

    @Query("DELETE FROM alarm_groups WHERE id = :id")
    suspend fun deleteGroup(id: String)

    @Query("SELECT * FROM alarms ORDER BY millisOfDay, id")
    fun observe(): Flow<List<AlarmRow>>

    @Insert
    suspend fun insertSeries(rows: List<AlarmRow>)

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun find(id: String): AlarmRow?

    @Upsert
    suspend fun save(row: AlarmRow)

    @Query("DELETE FROM alarms WHERE id = :id")
    suspend fun delete(id: String)
}

internal class SettingsConverter {
    @TypeConverter
    fun encode(s: RingSettings): String = with(s) {
        JSONObject().put("tone", tone).put("name", toneName).put("vibration", vibration.name)
            .put("seconds", seconds).put("fade", fade).put("start", startPercent)
            .put("ramp", fadeSeconds).put("snooze", snooze).put("minutes", minutes)
            .put("limit", limit).put("auto", auto).put("autoEnabled", autoEnabled).toString()
    }

    @TypeConverter
    fun decode(value: String): RingSettings = with(JSONObject(value)) {
        RingSettings(
            getString("tone"), getString("name"), Vibration.valueOf(getString("vibration")),
            getInt("seconds"), getBoolean("fade"), getInt("start"), getInt("ramp"),
            getBoolean("snooze"), getInt("minutes"), getInt("limit"), getInt("auto"),
            optBoolean("autoEnabled", getInt("auto") > 0),
        )
    }
}

@TypeConverters(SettingsConverter::class)
@Database(
    entities = [AlarmRow::class, AlarmGroup::class, Delivery::class, ScheduleState::class],
    version = 5,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5)],
)
internal abstract class AlarmDatabase : RoomDatabase() {
    abstract fun alarms(): AlarmDao
}
