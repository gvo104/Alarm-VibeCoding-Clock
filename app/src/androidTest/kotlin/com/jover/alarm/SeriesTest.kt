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
        compose.onNodeWithText("Серия").performClick()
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
        compose.onNodeWithText("Звонок и повторы").performScrollTo().performClick()
        compose.onNodeWithText("Мелодия").performScrollTo().performClick()
        waitFor(hasText("Без звука"))
        compose.onNodeWithText("Без звука").performClick()
        compose.onNodeWithText("Вибрация").performScrollTo().performClick()
        waitFor(hasText("Выключена"))
        compose.onNodeWithText("Выключена").performClick()
        compose.onNodeWithText("Создать 2 будильника").assertDoesNotExist()
        compose.onNodeWithText("Вибрация").performScrollTo().performClick()
        waitFor(hasText("Двойная"))
        compose.onNodeWithText("Двойная").performClick()
        compose.activityRule.scenario.recreate()
        waitFor(hasText("Создать 2 будильника"))
        compose.onNodeWithText("Создать 2 будильника").performClick()
        waitFor(hasText("2 из 3 · Группа выключена"))
        assertEquals(existing, runBlocking { repo.find(existing.id)!!.alarm })
        val created = runBlocking { repo.plans.first().map { it.alarm }.filter { it.groupId == group.id && it != existing } }
        assertEquals(2, created.size)
        assertTrue(created.all { it.personal == setOf(Field.TONE, Field.VIBRATION) &&
            it.settings.tone == "silent" && it.settings.vibration == Vibration.DOUBLE && it.settings.minutes == 15 })
        compose.onNodeWithText("＋ Серия").performScrollTo().performClick()
        enterTime()
        compose.onNodeWithText("Будни").performClick()
        compose.onNodeWithText("Все будильники уже есть").assertExists()
        compose.onNodeWithText("Создать", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Отмена").performClick()
    }

    @Test fun immediateStartAndRestoreGroupRamp() = withGroup { repo, group ->
        val alarm = Alarm(LocalTime.of(9, 15), enabled = false).join(group)
        runBlocking { repo.save(alarm) }
        waitFor(hasText("09:15"))
        compose.onNodeWithText("09:15").performClick()
        compose.onNodeWithText("Включён").assertDoesNotExist()
        compose.onNodeWithText("Нарастание").performScrollTo().performClick()
        compose.onNodeWithText("Сразу").performClick()
        compose.onNodeWithText("Начальный уровень").assertDoesNotExist()
        compose.onNodeWithText("Сохранить").performClick()
        waitFor(hasText("Свои · 1", substring = true))
        val saved = runBlocking { repo.find(alarm.id)!!.alarm }
        assertFalse(saved.enabled)
        assertFalse(saved.settings.fade)
        compose.onNodeWithText("09:15").performClick()
        compose.onNodeWithText("Своё · вернуть общее", useUnmergedTree = true)
            .performScrollTo().performClick()
        compose.onNodeWithText("Начальный уровень").assertExists()
        compose.onNodeWithText("Сохранить").performClick()
        waitFor(hasText("09:15"))
        compose.waitUntil(5000) { runBlocking { repo.find(alarm.id)!!.alarm == alarm } }
    }
}
