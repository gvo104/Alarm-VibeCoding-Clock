package com.jover.alarm

import android.Manifest
import android.app.NotificationManager
import android.media.AudioManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.schedule.*
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

// Explicit opt-in only. Exercise the service with real AlarmManager deliveries.
class RingingTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun groupedDeliveryAndNotificationActions() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("groupDelivery") == "true")
        val app = compose.activity.application
        val engine = (app as AlarmOwner).alarms
        val repo = engine.repository
        val notifications = app.getSystemService(NotificationManager::class.java)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val settings = RingSettings(tone = "silent", vibration = Vibration.SHORT, seconds = 30)
        val work = AlarmGroup("Работа", settings = settings, cascade = true)
        val study = AlarmGroup("Учёба", settings = settings)
        val start = ZonedDateTime.now().plusSeconds(8).withNano(0)
        fun alarm(group: AlarmGroup, offset: Long) = start.plusSeconds(offset).let {
            Alarm(it.toLocalTime(), date = it.toLocalDate()).join(group)
        }
        val first = alarm(work, 0)
        val duplicate = alarm(work, 0)
        val second = alarm(study, 0)
        val last = alarm(work, 120)
        val entries = listOf(first, duplicate, second, last)
        fun ringing() = engine.state.value as? AlarmState.Ringing
        fun actions() = notifications.activeNotifications.single { it.id == 1 }.notification.actions
        try {
            runBlocking {
                repo.saveGroup(GroupEdit(work))
                repo.saveGroup(GroupEdit(study))
                entries.forEach { assertEquals(AlarmAccess.Ready, repo.save(it)) }
            }
            compose.waitUntil(20000) { ringing()?.waiting?.size == 1 }
            val active = ringing()!!
            val pending = active.waiting.single()
            assertEquals(setOf("Работа", "Учёба"), setOf(active.group, pending))
            fun checkWork() {
                assertEquals(1, ringing()!!.schedule.count)
                assertEquals(2, ringing()!!.plan.step!!.size)
                compose.onNodeWithText("Пропустить ещё 1 звонок каскада").performTouchInput { click() }
                assertEquals("Работа", ringing()!!.group)
            }
            if (active.group == work.name) checkWork()
            val stop = actions().single { it.title == "Остановить" }.actionIntent
            stop.send()
            compose.waitUntil(6000) { ringing()?.group == pending }
            val next = ringing()!!
            assertEquals(active.at, next.at)
            stop.send() // Previous notification must not stop the next ring at the same instant.
            if (pending == work.name) checkWork()
            compose.waitUntil(5000) { notifications.activeNotifications.any {
                it.notification.extras.getCharSequence("android.title")?.toString() == pending
            } }
            assertEquals(next.event, ringing()!!.event)
            actions().single { it.title.toString().startsWith("Отложить") }.actionIntent.send()
            compose.waitUntil(6000) { ringing() == null }
            runBlocking {
                assertTrue(repo.find(next.event.id)!!.isRepeat)
                for (alarm in entries.dropLast(1).filterNot { it.id == next.event.id }) {
                    assertFalse(repo.find(alarm.id)!!.alarm.enabled)
                }
                assertNotNull(repo.find(last.id)!!.event)
            }
        } finally {
            ringing()?.let { engine.stop(it.event) }
            runBlocking {
                entries.forEach { repo.delete(it.id) }
                repo.deleteGroup(work.id)
                repo.deleteGroup(study.id)
            }
        }
    }

    @Test fun cascadeDelivery() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("cascadeAudio") == "true")
        val app = compose.activity.application
        val engine = (app as AlarmOwner).alarms
        val repo = engine.repository
        val audio = app.getSystemService(AudioManager::class.java)
        val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val group = AlarmGroup("Каскад", settings = RingSettings(seconds = 6, fade = false),
            cascade = true, firstSeconds = 5)
        val start = ZonedDateTime.now().plusSeconds(10).withNano(0)
        val alarms = List(3) { index ->
            val at = start.plusSeconds(12L * index)
            Alarm(at.toLocalTime(), label = "Проба ${index + 1}", date = at.toLocalDate()).join(group)
        }
        try {
            runBlocking {
                repo.saveGroup(GroupEdit(group))
                alarms.forEach { assertEquals(AlarmAccess.Ready, repo.save(it)) }
            }
            for ((index, alarm) in alarms.withIndex()) {
                compose.waitUntil(20000) { engine.state.value is AlarmState.Ringing }
                val ring = engine.state.value as AlarmState.Ringing
                assertEquals(alarm.id, ring.plan.alarm.id)
                assertEquals(index, ring.plan.step!!.index)
                assertEquals(20 + 40 * index, ring.plan.playback.startPercent)
                assertEquals(index < 2, ring.plan.playback.fade)
                compose.waitUntil(4000) {
                    audio.activePlaybackConfigurations.any { it.audioAttributes.usage == android.media.AudioAttributes.USAGE_ALARM }
                }
                assertEquals(volume, audio.getStreamVolume(AudioManager.STREAM_ALARM))
                compose.waitUntil(9000) { engine.state.value !is AlarmState.Ringing }
            }
        } finally {
            (engine.state.value as? AlarmState.Ringing)?.let { engine.stop(it.event) }
            runBlocking {
                alarms.forEach { repo.delete(it.id) }
                repo.deleteGroup(group.id)
            }
        }
    }

    @Test fun realAlarmDelivery() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("audible") == "true")
        val app = compose.activity.application
        val engine = (app as AlarmOwner).alarms
        val repo = engine.repository
        val audio = app.getSystemService(AudioManager::class.java)
        val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val start = ZonedDateTime.now().plusSeconds(10).withNano(0)
        val second = start.plusSeconds(23)
        val settings = RingSettings(minutes = 1, limit = 1, seconds = 15, fadeSeconds = 2)
        val once = Alarm(start.toLocalTime(), label = "Проверка откладывания", settings = settings)
        val weekly = Alarm(second.toLocalTime(), setOf(second.dayOfWeek), "Проверка автоповтора",
            settings = settings.copy(auto = 1, autoEnabled = true, seconds = 5, snooze = false))
        val cancelled = Alarm(start.minusSeconds(4).toLocalTime(), label = "Удалённый")
        fun expect(alarm: Alarm, counts: RepeatCount) {
            compose.waitUntil(75000) { engine.state.value is AlarmState.Ringing }
            val ring = engine.state.value as AlarmState.Ringing
            assertEquals(alarm.id, ring.plan.alarm.id)
            assertEquals(counts, ring.plan.repeats)
            compose.waitUntil(3500) {
                audio.activePlaybackConfigurations.any { it.audioAttributes.usage == android.media.AudioAttributes.USAGE_ALARM }
            }
            Thread.sleep(2000)
            assertEquals(volume, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        }
        fun gone() = compose.waitUntil(8000) { engine.state.value !is AlarmState.Ringing }
        try {
            runBlocking {
                repo.save(cancelled)
                repo.delete(cancelled.id)
                assertEquals(AlarmAccess.Ready, repo.save(once))
                assertEquals(AlarmAccess.Ready, repo.save(weekly))
            }
            expect(once, RepeatCount())
            compose.onNodeWithText("Отложить на 1 мин").performClick()
            gone()
            expect(weekly, RepeatCount())
            compose.onNodeWithText("Отложить", substring = true).assertDoesNotExist()
            gone()
            expect(once, RepeatCount(manual = 1))
            compose.onNodeWithText("Отложить", substring = true).assertDoesNotExist()
            compose.onNodeWithText("Остановить").performClick()
            gone()
            expect(weekly, RepeatCount(automatic = 1))
            compose.onNodeWithText("Остановить").performClick()
            gone()
            runBlocking {
                assertNull(repo.find(once.id)!!.event)
                assertTrue(repo.find(weekly.id)!!.nextAt!! > start.plusDays(6).toInstant())
            }
        } finally {
            (engine.state.value as? AlarmState.Ringing)?.let { engine.stop(it.event) }
            runBlocking { listOf(once, weekly, cancelled).forEach { repo.delete(it.id) } }
        }
    }
}
