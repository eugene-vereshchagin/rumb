package osmand.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.places.PlacesData
import osmand.model.Group
import osmand.model.Point

/** Поведение интерфейса без окна: выбор кнопками, автосохранение, группа точки. */
class UiBehaviourTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun choiceRowIsButtonsNotMenu() {
        var picked by mutableStateOf("a")
        rule.setContent {
            MaterialTheme { ChoiceRow("Компас", (1..9).map { Choice("o$it", "Вариант $it", description = "пояснение $it") } + Choice("a", "А"), picked) { picked = it } }
        }
        // все 10 вариантов видны сразу — без меню и окна
        rule.onNodeWithText("Вариант 7").performClick()
        assertEquals("o7", picked)
        rule.onNodeWithText("пояснение 7").assertExists()
    }

    @Test
    fun autoSaveAfterDelayAndOnLeave() {
        val saved = mutableListOf<String>()
        var value by mutableStateOf("x")
        var shown by mutableStateOf(true)
        var stored by mutableStateOf("x")
        var stop = false
        rule.mainClock.autoAdvance = false
        rule.setContent { if (shown) AutoSave("k", value, stored, enabled = true, delayMs = 1000, stopped = { stop }) { saved += it; stored = it } }
        value = "y"
        rule.mainClock.advanceTimeBy(500)
        assertEquals(emptyList<String>(), saved)          // ещё рано
        rule.mainClock.advanceTimeBy(700)
        assertEquals(listOf("y"), saved)                   // через секунду после правки
        value = "z"
        rule.mainClock.advanceTimeByFrame()                // правка видна (кадр), но секунда ещё не прошла
        shown = false                                      // ушли из карточки до задержки — сохранить сразу
        rule.mainClock.advanceTimeBy(50)
        assertEquals(listOf("y", "z"), saved)
        // после удаления (stopped) — больше не сохранять, даже при уходе
        shown = true; rule.mainClock.advanceTimeBy(50)
        value = "w"; rule.mainClock.advanceTimeByFrame(); stop = true; shown = false
        rule.mainClock.advanceTimeBy(2000)
        assertEquals(listOf("y", "z"), saved)
    }

    @Test
    fun groupPickerShowsTopGroupsAndAll() {
        val groups = (1..25).map { Group("g$it", "Группа $it") }
        val points = (1..25).flatMap { g -> (1..g).map { Point("p$g-$it", 0.0, 0.0, "т", groupId = "g$g") } }
        val sel = osmand.app.ui.PlacesSelection()
        var gid by mutableStateOf<String?>(null)
        rule.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.load("ru")) {
                MaterialTheme { GroupPicker(PlacesData(points = points, groups = groups), gid, sel) { gid = it } }
            }
        }
        // кнопками — самые наполненные; остальные — «Все группы (25)…»
        rule.onNodeWithText("Группа 25").performClick()
        assertEquals("g25", gid)
        rule.onAllNodesWithText("Группа 1").assertCountEquals(0)
        rule.onNodeWithText("Все группы (25)…").assertExists()
    }
}
