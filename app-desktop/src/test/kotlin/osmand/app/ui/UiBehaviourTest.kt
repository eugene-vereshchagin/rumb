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
    fun folderPickerIsOneLineWithTree() {
        val groups = listOf(Group("a", "Архивное"), Group("r", "Рыбалка"), Group("n", "Рыбалка/Карелия"),
            Group("i", "Импорт/Чужие треки/Ladoga2004/ladoga2004"))
        val points = groups.flatMapIndexed { k, g -> (0..k).map { Point("${g.id}$it", 0.0, 0.0, "т", groupId = g.id) } }
        val sel = PlacesSelection()
        var gid by mutableStateOf<String?>("a")
        rule.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.load("ru")) {
                MaterialTheme { GroupPicker(PlacesData(points = points, groups = groups), gid, sel) { gid = it } }
            }
        }
        // кнопками — только папки из корня; вложенных и «Импорта» нет, хотя точек там больше
        rule.onNodeWithText("Рыбалка").assertExists()
        rule.onAllNodesWithText("ladoga2004", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Карелия", substring = true).assertCountEquals(0)
        // щелчок по нынешней — окно с деревом, вложенные свёрнуты
        rule.onNodeWithText("Архивное").performClick()
        rule.onNodeWithText("Импорт").performClick()
        rule.onNodeWithText("Чужие треки").performClick()
        rule.onNodeWithText("Ladoga2004").performClick()
        rule.onNodeWithText("ladoga2004").performClick()
        assertEquals("i", gid)
        // в карточке — короткое имя, путь отдельной строкой
        rule.onNodeWithText("ladoga2004").assertExists()
        rule.onNodeWithText("Импорт › Чужие треки › Ladoga2004").assertExists()
    }

    @Test
    fun quickFoldersPreferRecent() {
        val g = listOf(Group("a", "А"), Group("b", "Б"), Group("c", "Б/В"), Group("i", "Я/Х"), Group("im", "Аимпорт", role = "import"), Group("ix", "Аимпорт/Х"))
        val n = mapOf<String?, Int>("a" to 1, "b" to 5, "c" to 9, "i" to 99)
        assertEquals(listOf("b", "a"), quickFolders(g, n, emptyList(), null).map { it.id })
        assertEquals(listOf("i", "b"), quickFolders(g, n, listOf("i"), "a").map { it.id })
        assertEquals(listOf("А", "Б", "Я", "Аимпорт"), folderTree(g, emptySet()).map { it.path })
    }
}
