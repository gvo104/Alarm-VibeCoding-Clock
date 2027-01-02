package com.jover.alarm

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.schedule.*
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GroupsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(6000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun createSelectPauseResumeAndCopy() {
        val app = compose.activity.application
        val repo = (app as AlarmOwner).alarms.repository
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            app.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        val date = LocalDate.now().plusDays(2)
        val alarms = listOf(0, 10, 20).map {
            Alarm(LocalTime.of(7, it), label = "Этап 07", enabled = it != 10, date = date)
        }
        val study = AlarmGroup("Учёба")
        val name = "Работа · ${study.id.take(4)}"
        val master = hasContentDescription(name) and isToggleable()
        try {
            runBlocking { alarms.forEach { repo.save(it) } }
            waitFor(hasText("07:00"))
            compose.onNodeWithText("Создать группу", substring = true).performClick()
            compose.onNodeWithText("Название группы").performTextReplacement(name)
            compose.onNodeWithText("Название группы").performImeAction()
            compose.onNodeWithText("Добавить из списка").performScrollTo().performClick()
            for (alarm in alarms) compose.onNodeWithText("${alarm.time} · Один раз · Этап 07").performClick()
            compose.onNodeWithText("Выбрать · 3").performClick()
            compose.onNode(hasAnySibling(hasText("Каскадный подъём")) and isToggleable())
                .performScrollTo().performClick()
            compose.onNodeWithText("Макс. пауза").assertExists()
            compose.onNodeWithText("30 с  →  15 с  →  сразу").assertExists()
            compose.onNodeWithText("Нарастание вне каскада").assertExists()
            compose.onNodeWithText("Сохранить").performClick()
            waitFor(master)
            compose.onNodeWithContentDescription("Каскад, 1 из 2").assertExists()
            compose.onNodeWithText(name).performClick()
            compose.waitForIdle()
            compose.onNodeWithText("07:20").assertDoesNotExist()
            compose.onNode(master).performClick()
            waitFor(hasText("Группа выключена", substring = true))
            compose.activityRule.scenario.recreate()
            waitFor(master)
            compose.onNode(master).assertIsOff().performClick()
            waitFor(hasText("Далее в", substring = true))
            compose.onNodeWithText(name).performClick()
            waitFor(hasText("07:20"))
            runBlocking {
                val plans = alarms.map { repo.find(it.id)!! }
                assertEquals(listOf(true, false, true), plans.map { it.event != null })
                repo.saveGroup(GroupEdit(study))
            }
            waitFor(hasContentDescription("Учёба"))
            compose.onNodeWithText("07:00").performScrollTo().performClick()
            compose.onNodeWithText("Создать копию").performScrollTo().performClick()
            compose.onNodeWithText("Учёба").performClick()
            waitFor(master)
            runBlocking {
                val copy = repo.plans.first().single { it.alarm.groupId == study.id }
                assertFalse(copy.alarm.enabled)
                assertNotEquals(alarms.first().id, copy.alarm.id)
            }
        } finally {
            runBlocking {
                val ids = repo.groups.first().filter { it.id == study.id || it.name == name }.map { it.id }
                repo.plans.first().filter { it.alarm.groupId == study.id || it.alarm.id in alarms.map { a -> a.id } }.forEach { repo.delete(it.alarm.id) }
                ids.forEach { repo.deleteGroup(it) }
            }
        }
    }
}
