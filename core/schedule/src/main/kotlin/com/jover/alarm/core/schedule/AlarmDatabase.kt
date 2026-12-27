package com.jover.alarm.core.schedule

import androidx.room.AutoMigration
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import org.json.JSONObject
import androidx.room.Dao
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
) {
    fun plan() = AlarmPlan(
        alarm = Alarm(
            id = id,
            label = label,
            time = LocalTime.ofNanoOfDay(millisOfDay * 1_000_000L),
            days = DayOfWeek.entries.filterTo(mutableSetOf()) { weekdays and it.bit != 0 },
            enabled = enabled,
            date = day?.let(java.time.LocalDate::ofEpochDay),
            settings = settings ?: RingSettings(),
        ),
        repeats = RepeatCount(manual ?: 0, automatic ?: 0),
        nextAt = nextAt?.let(Instant::ofEpochMilli),
    )
}

// ISO week, Monday is the low bit. Zero means one-shot.
private val DayOfWeek.bit get() = 1 shl (value - 1)

internal fun AlarmPlan.row() = AlarmRow(
    id = alarm.id,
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

@Dao
internal interface AlarmDao {
    @Query("SELECT * FROM alarms ORDER BY millisOfDay, id")
    fun observe(): Flow<List<AlarmRow>>

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun find(id: String): AlarmRow?

    @Query("SELECT * FROM alarms WHERE nextAt IS NOT NULL ORDER BY nextAt, id")
    suspend fun active(): List<AlarmRow>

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
            .put("limit", limit).put("auto", auto).toString()
    }

    @TypeConverter
    fun decode(value: String): RingSettings = with(JSONObject(value)) {
        RingSettings(
            getString("tone"), getString("name"), Vibration.valueOf(getString("vibration")),
            getInt("seconds"), getBoolean("fade"), getInt("start"), getInt("ramp"),
            getBoolean("snooze"), getInt("minutes"), getInt("limit"), getInt("auto"),
        )
    }
}

@TypeConverters(SettingsConverter::class)
@Database(entities = [AlarmRow::class], version = 2, autoMigrations = [AutoMigration(from = 1, to = 2)])
internal abstract class AlarmDatabase : RoomDatabase() {
    abstract fun alarms(): AlarmDao
}
