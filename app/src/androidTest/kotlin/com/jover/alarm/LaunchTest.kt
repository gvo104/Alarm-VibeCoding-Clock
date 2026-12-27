package com.jover.alarm

import android.Manifest
import android.app.AlarmManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.schedule.Alarm
import com.jover.alarm.core.schedule.AlarmAccess
import com.jover.alarm.feature.alarms.R as AlarmsR
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class LaunchTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun emptyScheduleSurvivesActivityRecreation() {
        assertEmptySchedule()
        compose.activityRule.scenario.recreate()
        assertEmptySchedule()
    }

    @Test
    fun twoAlarmsAtTheSameTimeCanBeCancelledSeparately() {
        val app = compose.activity.application
        val repo = (app as AlarmOwner).alarms.repository
        val manager = app.getSystemService(AlarmManager::class.java)
        val previous = manager.nextAlarmClock?.triggerTime
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val due = ZonedDateTime.now().plusMinutes(5).withSecond(0).withNano(0)
        val oneShot = Alarm(due.toLocalTime())
        val repeat = Alarm(due.toLocalTime(), setOf(due.dayOfWeek))
        val expected = due.toInstant().toEpochMilli()
        try {
            runBlocking {
                assertEquals(AlarmAccess.Ready, repo.save(oneShot))
                assertEquals(AlarmAccess.Ready, repo.save(repeat))
                assertEquals(expected, repo.find(repeat.id)?.event?.at)
                repo.delete(oneShot.id)
            }
            if (previous == null || previous > expected) {
                compose.waitUntil(5_000) { manager.nextAlarmClock?.triggerTime == expected }
            }
        } finally {
            runBlocking {
                repo.delete(oneShot.id)
                repo.delete(repeat.id)
            }
        }
        compose.waitUntil(5_000) { manager.nextAlarmClock?.triggerTime == previous }
    }

    @Test
    fun scheduleOnceRecreateMoveAndCancel() {
        val app = compose.activity.application
        val engine = (app as AlarmOwner).alarms
        val manager = app.getSystemService(AlarmManager::class.java)
        val previous = manager.nextAlarmClock?.triggerTime
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        try {
            assertEmptySchedule()
            compose.onNodeWithContentDescription("Настройки").performClick()
            val before = System.currentTimeMillis()
            compose.onNodeWithText(app.getString(AlarmsR.string.schedule_test)).performClick()
            compose.waitUntil(5_000) { engine.state.value is AlarmState.Scheduled }
            val scheduled = engine.state.value as AlarmState.Scheduled
            assertTrue(scheduled.at in (before + 120_000)..(System.currentTimeMillis() + 120_000))
            if (previous == null || previous > scheduled.at) {
                compose.waitUntil(5_000) { manager.nextAlarmClock?.triggerTime == scheduled.at }
            }
            compose.activityRule.scenario.recreate()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(app.getString(AlarmsR.string.alarm_move_later)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(app.getString(AlarmsR.string.alarm_move_later)).performScrollTo().performClick()
            val moved = scheduled.at + 60_000
            compose.waitUntil(5_000) { engine.state.value == AlarmState.Scheduled(moved) }
            if (previous == null || previous > moved) {
                compose.waitUntil(5_000) { manager.nextAlarmClock?.triggerTime == moved }
            }
            compose.onNodeWithText(app.getString(AlarmsR.string.alarm_cancel)).performClick()
            compose.waitUntil(5_000) { engine.state.value == AlarmState.Idle }
            assertEmptySchedule()
            assertEquals(AlarmState.Idle, engine.state.value)
            compose.waitUntil(5_000) { manager.nextAlarmClock?.triggerTime == previous }
        } finally {
            runBlocking { engine.cancel() }
        }
    }

    private fun assertEmptySchedule() {
        val activity = compose.activity
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(activity.getString(AlarmsR.string.empty_alarms)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(activity.getString(R.string.app_name)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(AlarmsR.string.empty_alarms)).assertIsDisplayed()
    }
}
