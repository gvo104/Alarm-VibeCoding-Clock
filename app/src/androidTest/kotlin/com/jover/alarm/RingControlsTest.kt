package com.jover.alarm

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.jover.alarm.core.alarm.AlarmState
import com.jover.alarm.core.designsystem.JoverTheme
import com.jover.alarm.core.schedule.*
import com.jover.alarm.feature.alarms.RingingScreen
import java.time.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class RingControlsTest {
    @get:Rule val compose = createComposeRule()

    private fun screen(cascade: Boolean, skipped: () -> Unit) {
        val time = if (cascade) LocalTime.of(23, 30) else LocalTime.of(7, 0)
        val now = LocalDate.now().atTime(time).atZone(ZoneId.systemDefault()).toInstant()
        val group = AlarmGroup("Работа", cascade = cascade)
        val first = AlarmPlan(Alarm(time).join(group), now,
            step = if (cascade) CascadeStep(now.toEpochMilli(), 0, 3, 30) else null)
        val next = now.plusSeconds(1800)
        val info = RingSchedule(next, setOf(AlarmEvent("a", next.toEpochMilli()), AlarmEvent("b", next.plusSeconds(600).toEpochMilli())), 2)
        val ring = AlarmState.Ringing(first, group.name, group.name, info)
        compose.setContent {
            JoverTheme { RingingScreen(ring, {}, {}, { skipped() }) }
        }
    }

    @Test fun shortPressAndEarlyReleaseDoNotSkipToday() {
        var count = 0
        screen(false) { count++ }
        val button = compose.onNodeWithText("Пропустить ещё 2 звонка сегодня")
        button.performScrollTo().performTouchInput { click() }
        compose.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(600)
        button.performTouchInput { up() }
        compose.mainClock.advanceTimeBy(600)
        assertEquals(0, count)
        button.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1200)
        button.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { assertEquals(1, count) }
    }

    @Test fun nightSkipOffersExplicitAccessibilityConfirmation() {
        var count = 0
        screen(true) { count++ }
        compose.onNodeWithText("Следующий в каскаде завтра в 00:00").assertExists()
        val button = compose.onNodeWithText("Пропустить ещё 2 звонка каскада")
        button.performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Отмена").performClick()
        assertEquals(0, count)
        button.performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Пропустить").performClick()
        compose.runOnIdle { assertEquals(1, count) }
    }
}
