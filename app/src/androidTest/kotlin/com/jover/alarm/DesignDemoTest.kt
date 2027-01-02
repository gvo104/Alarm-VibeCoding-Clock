package com.jover.alarm

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.alarm.AlarmState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DesignDemoTest {
    @get:Rule
    val compose = createAndroidComposeRule<DesignDemoActivity>()

    private fun toggle(name: String) = compose.onNode(hasContentDescription(name) and isToggleable())

    @Test
    fun pausedGroupDimsItsSwitchesWithoutDisablingThem() {
        fun brightness(name: String): Float {
            val pixels = toggle(name).captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2].luminance()
        }
        val selected = brightness("07:00")
        val unselected = brightness("07:10")
        toggle("Работа").performClick()
        toggle("07:00").assertIsOn().assertIsEnabled()
        toggle("07:10").assertIsOff().assertIsEnabled()
        assertTrue(brightness("07:00") < selected)
        assertTrue(brightness("07:10") < unselected)
        toggle("07:10").performClick().assertIsOn()
        toggle("Работа").performClick()
        toggle("07:10").assertIsOn()
        assertEquals(selected, brightness("07:00"), 0.01f)
    }

    @Test
    fun groupExpansionAndPauseKeepIndividualSelections() {
        compose.onNodeWithText("Работа").performClick()
        compose.onNodeWithText("07:10").assertDoesNotExist()
        toggle("Работа").assertIsOn().performClick()
        compose.onNodeWithText("Нет активных будильников").assertIsDisplayed()
        compose.onNodeWithText("Работа").performClick()
        toggle("07:10").assertIsOff()
        toggle("Работа").performClick()
        toggle("07:00").assertIsOn().performClick()
        compose.onNodeWithText("Выбрано 1 из 3").assertIsDisplayed()
        compose.activityRule.scenario.recreate()
        toggle("07:10").assertIsOff()
        toggle("07:00").assertIsOff()
        toggle("07:20").assertIsOn()
        compose.onNodeWithText("Завтра · Работа").performClick()
        compose.onNodeWithContentDescription("07:20").assertIsDisplayed()
        compose.onNodeWithText("Пропустить", substring = true).assertDoesNotExist()
    }

    @Test
    fun editorChangesOnlyTheDemo() {
        compose.onNodeWithContentDescription("Добавить в группу Работа").performClick()
        toggle("суббота").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithText("Сохранить").performClick()
        compose.onNodeWithText("07:30").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Выбрано 3 из 4").performScrollTo().assertIsDisplayed()
        assertIdle()
    }

    @Test
    fun previewIsSilentAndAnAccidentalTapDoesNotSkip() {
        compose.onNodeWithText("Завтра · Работа").performClick()
        compose.onNodeWithContentDescription("07:00").assertIsDisplayed()
        val skip = compose.onNodeWithText("Пропустить ещё 1 звонок сегодня")
        skip.performScrollTo().performTouchInput { click() }
        compose.onNodeWithText("Остановить").assertIsDisplayed()
        skip.performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Отмена").performClick()
        compose.onNodeWithText("Остановить").performClick()
        compose.onNodeWithText("Завтра · Работа").assertIsDisplayed()
        assertIdle()
    }

    private fun assertIdle() {
        val app = compose.activity.application as AlarmOwner
        assertEquals(AlarmState.Idle, app.alarms.state.value)
    }
}
