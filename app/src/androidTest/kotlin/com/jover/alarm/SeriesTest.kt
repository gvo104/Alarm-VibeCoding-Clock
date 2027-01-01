package com.jover.alarm

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import com.jover.alarm.core.alarm.AlarmOwner
import com.jover.alarm.core.schedule.*
import java.time.DayOfWeek
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SeriesTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(6000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun enterTime() {
        compose.onNodeWithTag("time").performClick()
        compose.onNodeWithText("ЧЧММ").performTextReplacement("0800")
        compose.onNode(hasText("08:00") and hasClickAction()).performClick()
    }

    private fun withGroup(check: (AlarmRepository, AlarmGroup) -> Unit) {
        val repo = (compose.activity.application as AlarmOwner).alarms.repository
        val group = AlarmGroup("Серия · тест", enabled = false, settings = RingSettings(minutes = 15))
        try {
            runBlocking { repo.saveGroup(GroupEdit(group)) }
            waitFor(hasText(group.name))
            check(repo, group)
        } finally {
            runBlocking {
                repo.plans.first().filter { it.alarm.groupId == group.id }.forEach { repo.delete(it.alarm.id) }
                repo.deleteGroup(group.id)
            }
        }
    }

    @Test fun cancelThenCreateAndEditTheMiddleAlarm() = withGroup { repo, group ->
        val initial = runBlocking { repo.plans.first() }
        compose.onNodeWithContentDescription("Добавить будильник").performClick()
        compose.onNodeWithText("Серия будильников").performClick()
        enterTime()
        compose.onNodeWithText("Будни").performClick()
        for (time in listOf("08:00", "08:05", "08:10")) compose.onNodeWithText(time).assertExists()
        compose.onNodeWithText("Отмена").performClick()
        waitFor(hasContentDescription(group.name))
        assertEquals(initial, runBlocking { repo.plans.first() })

        compose.onNodeWithText("＋ Серия").performScrollTo().performClick()
        enterTime()
        compose.onNodeWithText("Будни").performClick()
        compose.activityRule.scenario.recreate()
        waitFor(hasText("08:05"))
        compose.onNodeWithText(group.name, substring = true).assertExists()
        compose.onNodeWithText("Создать 3 будильника").performClick()
        waitFor(hasText("3 из 3 · Группа выключена"))
        val before = runBlocking { repo.plans.first().filter { it.alarm.groupId == group.id } }
        assertEquals(3, before.size)
        assertTrue(before.all { it.alarm.settings == group.settings && it.event == null })
        compose.onNodeWithText("08:05").performScrollTo().performClick()
        compose.onNodeWithContentDescription("вторник").assertIsOn().performClick()
        compose.onNodeWithText("Сохранить").performClick()
        waitFor(hasText("Пн, Ср, Чт, Пт"))
        runBlocking {
            assertEquals(before.first(), repo.find(before.first().alarm.id))
            assertEquals(before.last(), repo.find(before.last().alarm.id))
            assertEquals(before[1].alarm.days - DayOfWeek.TUESDAY, repo.find(before[1].alarm.id)!!.alarm.days)
        }
    }

    @Test fun previewSkipsDisabledAlarmAndPreservesOverrides() = withGroup { repo, group ->
        val existing = Alarm(LocalTime.of(8, 5), DayOfWeek.entries.take(5).toSet(), enabled = false)
            .join(group, keepOwn = true)
        runBlocking { repo.save(existing) }
        waitFor(hasText("08:05"))
        compose.onNodeWithText("＋ Серия").performScrollTo().performClick()
        enterTime()
        compose.onNodeWithText("Будни").performClick()
        compose.onNodeWithText("Уже есть · выключен").assertExists()
        compose.onNodeWithText("Создать 2 будильника").performClick()
        waitFor(hasText("2 из 3 · Группа выключена"))
        assertEquals(existing, runBlocking { repo.find(existing.id)!!.alarm })
        compose.onNodeWithText("＋ Серия").performScrollTo().performClick()
        enterTime()
        compose.onNodeWithText("Будни").performClick()
        compose.onNodeWithText("Все будильники уже есть").assertExists()
        compose.onNodeWithText("Создать", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Отмена").performClick()
    }
}
