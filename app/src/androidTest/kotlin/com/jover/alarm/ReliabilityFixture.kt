package com.jover.alarm

import androidx.test.platform.app.InstrumentationRegistry
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.schedule.*
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Opt-in only. Leave appointments for external checks that outlive instrumentation (reboot, Doze).
class ReliabilityFixture {
    @Test fun prepare() {
        val args = InstrumentationRegistry.getArguments()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.packageName == "com.jover.alarm.uitest" && args.containsKey("scenario"))
        val repo = (context.applicationContext as AlarmOwner).alarms.repository
        val scenario = args.getString("scenario")
        val at = args.getString("at")!!.toLong()
        val zone = ZoneId.systemDefault()
        val seconds = if (scenario == "queue") 90 else 12
        val settings = RingSettings(seconds = seconds, fadeSeconds = 4,
            tone = if (args.getString("audio") == "true") "default" else "silent")
        val first = AlarmGroup("Работа", settings = settings)
        val second = AlarmGroup("Учёба", settings = settings)
        fun alarm(offset: Long, label: String) = Instant.ofEpochSecond(at + offset).atZone(zone).let {
            Alarm(it.toLocalTime(), date = it.toLocalDate(), label = label, settings = settings)
        }
        runBlocking {
            repo.saveGroup(GroupEdit(first))
            assertEquals(AlarmAccess.Ready, repo.save(alarm(0, "Первый").join(first)))
            when (scenario) {
                "boot" -> {
                    repo.save(alarm(75, "После разблокировки").join(first))
                    repo.save(alarm(30, "Выключен").copy(enabled = false))
                }
                "queue" -> {
                    repo.saveGroup(GroupEdit(second))
                    repo.save(alarm(0, "Второй").join(second))
                }
                "skip" -> {
                    repo.save(alarm(600, "Второй").join(first))
                    repo.save(alarm(1200, "Третий").join(first))
                }
                "clock" -> repo.save(alarm(180, "Ежедневно").copy(date = null, days = java.time.DayOfWeek.entries.toSet()))
                "single" -> Unit
                else -> error("Unknown scenario")
            }
        }
    }
}
