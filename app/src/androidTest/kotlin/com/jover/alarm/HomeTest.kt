package com.jover.alarm

import android.Manifest
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.designsystem.JoverTheme
import com.jover.alarm.core.schedule.*
import com.jover.alarm.feature.alarms.AlarmsScreen
import com.jover.alarm.feature.alarms.HomeAction
import com.jover.alarm.feature.alarms.HomeState
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset.UTC
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class HomeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun createEditAndDeleteFromHome() {
        val app = compose.activity.application
        val repo = (app as AlarmOwner).alarms.repository
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val time = LocalTime.now().plusHours(3).withSecond(0).withNano(0)
        val label = "Проверка редактора"
        val switch = hasContentDescription("$time · $label") and isToggleable()
        try {
            waitFor(hasContentDescription("Добавить будильник"))
            compose.onNodeWithContentDescription("Добавить будильник").performClick()
            compose.onNodeWithText("Будильник").performClick()
            compose.onNodeWithText("Включён").assertDoesNotExist()
            compose.onNodeWithTag("time").performClick()
            compose.onNodeWithText("ЧЧММ").performTextReplacement(time.toString().replace(":", ""))
            compose.onNode(hasText(time.toString()) and hasClickAction()).performClick()
            compose.onNodeWithText("Подпись").performTextReplacement(label)
            compose.onNodeWithText("Подпись").performImeAction()
            compose.onNodeWithContentDescription("понедельник").performClick()
            compose.onNodeWithText("Сохранить").performClick()
            waitFor(switch)
            compose.onNode(switch).assertIsOn()
            compose.onNodeWithText(time.toString()).performClick()
            compose.onNodeWithContentDescription("понедельник").assertIsOn().performClick()
            compose.onNodeWithText("Сохранить").performClick()
            waitFor(hasText("Один раз · $label"))
            compose.onNodeWithText(time.toString()).performClick()
            compose.onNodeWithText("Удалить").performScrollTo().performClick()
            compose.onNodeWithText("Удалить будильник").performClick()
            waitFor(hasText("Будильников пока нет"))
        } finally {
            runBlocking {
                repo.plans.first().filter { it.alarm.label == label }.forEach { repo.delete(it.alarm.id) }
            }
        }
    }

    @Test fun editorGuardsSilentAlarmAndAllowsUndo() {
        val app = compose.activity.application
        val repo = (app as AlarmOwner).alarms.repository
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val label = "Проверка отмены"
        try {
            waitFor(hasContentDescription("Добавить будильник"))
            compose.onNodeWithContentDescription("Добавить будильник").performClick()
            compose.onNodeWithText("Будильник").performClick()
            compose.onNodeWithText("Будни").performClick()
            compose.onNodeWithContentDescription("понедельник").assertIsOn()
            compose.onNodeWithText("Будни").performClick()
            compose.onNodeWithText("Один раз").assertExists()
            compose.onNodeWithText("Подпись").performTextReplacement(label)
            compose.onNodeWithText("Подпись").performImeAction()
            compose.onNodeWithText("Мелодия").performScrollTo().performClick()
            waitFor(hasText("Без звука"))
            compose.onNodeWithText("Без звука").performClick()
            compose.onNodeWithText("Вибрация").performScrollTo().performClick()
            waitFor(hasText("Выключена"))
            compose.onNodeWithText("Выключена").performClick()
            compose.onNodeWithText("Сохранить").assertDoesNotExist()
            compose.onNodeWithText("Вибрация").performScrollTo().performClick()
            waitFor(hasText("Двойная"))
            compose.onNodeWithText("Двойная").performClick()
            compose.onNodeWithText("Длительность").performScrollTo().performClick()
            compose.onNodeWithText("15 с").performClick()
            compose.onNodeWithText("Сохранить").performClick()
            val saved = runBlocking {
                kotlinx.coroutines.withTimeout(5000) {
                    repo.plans.first { plans -> plans.any { it.alarm.label == label } }
                        .single { it.alarm.label == label }
                }
            }
            compose.waitForIdle()
            assertEquals(15, saved.alarm.settings.seconds)
            assertEquals(Vibration.DOUBLE, saved.alarm.settings.vibration)
            compose.onNodeWithText("Отменить").performClick()
            waitFor(hasText("Будильников пока нет"))
        } finally {
            runBlocking {
                repo.plans.first().filter { it.alarm.label == label }.forEach { repo.delete(it.alarm.id) }
            }
        }
    }

    @Test fun undoTimeEditRestoresSnooze() {
        val app = compose.activity.application
        val repo = (app as AlarmOwner).alarms.repository
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val time = LocalTime.now().plusHours(2).withSecond(0).withNano(0)
        val alarm = Alarm(time, settings = RingSettings(tone = "silent", limit = 1))
        val changed = time.plusHours(1)
        try {
            val before = runBlocking {
                repo.save(alarm)
                repo.repeat(repo.find(alarm.id)!!, byUser = true)
                repo.find(alarm.id)!!
            }
            assertEquals(1, before.repeats.manual)
            waitFor(hasText("Повтор в", substring = true))
            compose.onNodeWithText(time.toString()).performClick()
            compose.onNodeWithText("Повтор в", substring = true).assertExists()
            compose.onNodeWithTag("time").performClick()
            compose.onNodeWithText("ЧЧММ").performTextReplacement(changed.toString().replace(":", ""))
            compose.onNode(hasText(changed.toString()) and hasClickAction()).performClick()
            compose.onNodeWithText("После сохранения текущий повтор отменится").assertExists()
            compose.onNodeWithText("Сохранить").performClick()
            waitFor(hasText("Отменить"))
            compose.onNodeWithText("Отменить").performClick()
            val restored = runBlocking {
                kotlinx.coroutines.withTimeout(5000) {
                    repo.plans.first { plans -> plans.any { it.alarm == alarm } }.single { it.alarm == alarm }
                }
            }
            assertEquals(before, restored)
        } finally {
            runBlocking { repo.delete(alarm.id) }
        }
    }

    @Test fun turningOffFirstAlarmUpdatesClockAndSurvivesRecreation() {
        val app = compose.activity.application
        val engine = (app as AlarmOwner).alarms
        val repo = engine.repository
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val time = LocalTime.now().plusHours(2).withSecond(0).withNano(0)
        val first = Alarm(time, label = "Первый")
        val second = Alarm(time.plusMinutes(20), label = "Второй")
        val toggle = hasContentDescription("$time · Первый") and isToggleable()
        try {
            runBlocking {
                repo.save(first)
                repo.save(second)
            }
            compose.activityRule.scenario.recreate()
            waitFor(hasContentDescription(time.toString()))
            compose.onNode(toggle).assertIsOn().performClick()
            waitFor(hasContentDescription(second.time.toString()))
            compose.activityRule.scenario.recreate()
            waitFor(toggle)
            compose.onNode(toggle).assertIsOff()
            compose.onNodeWithContentDescription(second.time.toString()).performClick()
            compose.onNodeWithText("Второй").assertExists()
            compose.onNodeWithText("Отмена").performClick()
            compose.onNodeWithContentDescription("${second.time} · Второй").performClick()
            waitFor(hasText("Нет активных будильников"))
            compose.onNodeWithText("Без группы").assertIsDisplayed()
            assertFalse(runBlocking { repo.find(second.id)!!.alarm.enabled })
        } finally {
            runBlocking {
                repo.delete(first.id)
                repo.delete(second.id)
            }
        }
    }
}

class HomeAccessTest {
    @get:Rule val compose = createComposeRule()

    @Test fun silentSkipConflictOpensOnlyTheAffectedAlarm() {
        val now = Instant.parse("2026-12-27T06:00:00Z")
        val first = Alarm(LocalTime.of(7, 0), enabled = false, label = "Первый")
        val last = Alarm(LocalTime.of(7, 20), enabled = false, label = "Последний",
            settings = RingSettings(tone = "silent", vibration = Vibration.OFF))
        val plans = listOf(first, last).map { it.planAfter(now, UTC) }
        val state = mutableStateOf(HomeState(plans, AlarmAccess.Ready, true, now,
            undoProblem = UndoResult.Silent(last.id, last.time)))
        compose.setContent {
            JoverTheme {
                AlarmsScreen("JoverAlarm", state.value, {
                    assertEquals(HomeAction.DismissUndoProblem, it)
                    state.value = state.value.copy(undoProblem = null)
                }, {})
            }
        }
        compose.onNodeWithText("У будильника на 07:20", substring = true).assertExists()
        compose.onNodeWithText("Настроить").performClick()
        compose.onNodeWithText("Последний").assertExists()
        compose.onNodeWithText("Пропуск остаётся в силе").assertDoesNotExist()
    }

    @Test fun missingExactAccessShowsSettingsInsteadOfAnUnconfirmedTime() {
        val now = Instant.parse("2026-12-27T06:00:00Z")
        val alarm = Alarm(LocalTime.of(7, 0), label = "Утро").planAfter(now, UTC)
        val state = HomeState(listOf(alarm), AlarmAccess.ExactAlarmsDisabled, true, now)
        var settings: AlarmAccess? = null
        compose.setContent {
            JoverTheme { AlarmsScreen("JoverAlarm", state, {}, { settings = it }) }
        }
        compose.onNodeWithText("недоступны точные сигналы", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("07:00").assertDoesNotExist()
        compose.onNodeWithContentDescription("07:00 · Утро").assertIsOn()
        compose.onNodeWithText("Открыть настройки").performClick()
        assertEquals(AlarmAccess.ExactAlarmsDisabled, settings)
    }
}
