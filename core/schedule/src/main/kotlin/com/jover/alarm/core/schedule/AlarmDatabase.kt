package com.jover.alarm.core.schedule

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
) {
    fun plan() = AlarmPlan(
        alarm = Alarm(
            id = id,
            label = label,
            time = LocalTime.ofNanoOfDay(millisOfDay * 1_000_000L),
            days = DayOfWeek.entries.filterTo(mutableSetOf()) { weekdays and it.bit != 0 },
            enabled = enabled,
        ),
        nextAt = nextAt?.let(Instant::ofEpochMilli),
    )
}

// ISO week, Monday is the low bit. Zero means one-shot.
private val DayOfWeek.bit get() = 1 shl (value - 1)

internal fun AlarmPlan.row() = AlarmRow(
    id = alarm.id,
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

@Database(entities = [AlarmRow::class], version = 1)
internal abstract class AlarmDatabase : RoomDatabase() {
    abstract fun alarms(): AlarmDao
}
