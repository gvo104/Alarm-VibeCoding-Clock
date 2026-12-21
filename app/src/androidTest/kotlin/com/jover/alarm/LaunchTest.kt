package com.jover.alarm

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.jover.alarm.feature.alarms.R as AlarmsR
import org.junit.Rule
import org.junit.Test

class LaunchTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun emptyScheduleSurvivesActivityRecreation() {
        assertEmptySchedule()
        compose.activityRule.scenario.recreate()
        assertEmptySchedule()
    }

    private fun assertEmptySchedule() {
        val activity = compose.activity
        compose.onNodeWithText(activity.getString(R.string.app_name)).assertIsDisplayed()
        compose.onNodeWithText(activity.getString(AlarmsR.string.empty_alarms)).assertIsDisplayed()
    }
}
