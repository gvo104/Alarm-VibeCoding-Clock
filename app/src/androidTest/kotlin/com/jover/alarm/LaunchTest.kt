package com.jover.alarm

import android.Manifest
import android.app.AlarmManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.feature.alarms.R as AlarmsR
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
    fun scheduleOnceRecreateAndCancel() {
        val app = compose.activity.application
        val engine = (app as AlarmOwner).alarms
        val manager = app.getSystemService(AlarmManager::class.java)
        val previous = manager.nextAlarmClock?.triggerTime
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        try {
            val before = System.currentTimeMillis()
            compose.onNodeWithText(app.getString(AlarmsR.string.schedule_test)).performClick()
            val scheduled = compose.runOnIdle { engine.state.value as AlarmState.Scheduled }
            assertTrue(scheduled.at in (before + 120_000)..(System.currentTimeMillis() + 120_000))
            if (previous == null || previous > scheduled.at) {
                assertEquals(scheduled.at, manager.nextAlarmClock?.triggerTime)
            }
            compose.activityRule.scenario.recreate()
            compose.onNodeWithText(app.getString(AlarmsR.string.alarm_cancel)).performClick()
            assertEmptySchedule()
            assertEquals(AlarmState.Idle, engine.state.value)
            assertEquals(previous, manager.nextAlarmClock?.triggerTime)
        } finally {
            compose.runOnIdle { engine.cancel() }
        }
    }

    private fun assertEmptySchedule() {
        val activity = compose.activity
        compose.onNodeWithText(activity.getString(R.string.app_name)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(AlarmsR.string.empty_alarms)).assertIsDisplayed()
    }
}
