package com.jover.alarm.core.schedule

import android.content.Context
import android.os.UserManager
import android.provider.Settings
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.flow.MutableStateFlow

// Only accessed under the repository mutex. Never open credential storage during Direct Boot.
internal class AlarmStorage(
    private val context: Context,
    private val name: String,
    mirror: Boolean,
    private val unlocked: () -> Boolean = { context.getSystemService(UserManager::class.java).isUserUnlocked },
) : AutoCloseable {
    private fun open(location: Context) =
        Room.databaseBuilder(location, AlarmDatabase::class.java, name).build()

    private val main = lazy { open(context) }
    private val boot = if (mirror) open(context.createDeviceProtectedStorageContext()) else null
    val current = MutableStateFlow<AlarmDatabase?>(null)
    val database get() = checkNotNull(current.value)
    val locked get() = boot != null && current.value === boot
    val bootNumber = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    suspend fun prepare() {
        if (boot != null && !unlocked()) {
            current.value = boot
            return
        }
        if (current.value === main.value) return
        if (boot != null) {
            val state = boot.alarms().state()
            if (state?.lockedChanges == true) {
                merge(state, boot.alarms())
                boot.alarms().saveState(state.copy(lockedChanges = false))
            }
        }
        current.value = main.value
    }

    // Only the scheduling fields can change before unlock. Retain all personal values.
    private suspend fun merge(state: ScheduleState, source: AlarmDao) {
        val records = source.all()
        val queue = source.deliveries()
        val dao = main.value.alarms()
        main.value.withTransaction {
            for (record in records) {
                val original = dao.find(record.id) ?: continue
                dao.save(record.copy(label = original.label, settings = original.settings, personal = original.personal))
            }
            dao.clearQueue()
            for (entry in queue) dao.enqueue(entry)
            dao.saveState(state.copy(lockedChanges = false))
        }
    }

    suspend fun checkpoint(state: ScheduleState) {
        val dao = database.alarms()
        dao.saveState(state.copy(lockedChanges = locked))
        if (boot == null || locked) return
        val queue = dao.deliveries()
        val ids = queue.mapTo(mutableSetOf()) { it.id }
        val plans = dao.all().filter { it.nextAt != null || it.id in ids }
        val groupIds = plans.mapNotNullTo(mutableSetOf()) { it.groupId }
        val groups = dao.allGroups().filter { it.id in groupIds }
        val copy = boot.alarms()
        boot.withTransaction {
            copy.clearPlans()
            copy.clearGroups()
            copy.clearQueue()
            for (group in groups) copy.saveGroup(group.copy(name = "", settings = RingSettings()))
            for (row in plans) {
                val s = row.settings ?: RingSettings()
                val tone = if (s.tone == "silent") "silent" else "default"
                copy.save(row.copy(label = "", personal = null, settings = s.copy(tone = tone, toneName = "")))
            }
            for (entry in queue) copy.enqueue(entry)
            copy.saveState(state)
        }
    }

    override fun close() {
        if (main.isInitialized()) main.value.close()
        boot?.close()
    }
}
