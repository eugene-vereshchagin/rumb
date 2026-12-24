package osmand.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings

/** Строка списка: каждая часть делает своё; перетаскивание на папку. */
@OptIn(ExperimentalTestApi::class)
class PlacesListTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun rowPartsDoOneThingEach() {
        val done = mutableListOf<String>()
        var checked by mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.load("ru")) { MaterialTheme {
                PlaceRow("Трек", "5 км", checked, { checked = !checked; done += "check" }, false, { done += "show" }, { done += "edit" }, visible = true, onVisible = { done += "eye" }) {}
            } }
        }
        rule.onNodeWithText("Трек").performClick()
        rule.onNode(isToggleable()).performClick()
        rule.onNodeWithText("Трек").performClick()          // отмечено — щелчок значит то же самое
        rule.onNodeWithContentDescription("Скрыть с карты").performClick()
        rule.onNodeWithContentDescription(Strings.load("ru")("shared_string_edit")).performClick()
        assertEquals(listOf("show", "check", "show", "eye", "edit"), done)
    }

    @Test
    fun dragOntoFolder() {
        val drops = mutableListOf<Pair<Set<String>, String?>>()
        val clicks = mutableListOf<String>()
        val list = LazyListState()
        val keys = listOf("f-A", "1", "2", "f-B")            // строки по 40 точек
        rule.setContent {
            CompositionLocalProvider(LocalStrings provides Strings.load("ru")) { MaterialTheme {
                DragList(rememberListDrag(), list, Modifier.fillMaxSize().testTag("list"),
                    pick = { if (it.toString().startsWith("f-")) emptySet() else setOf(it.toString()) },
                    folderAt = { k, _ -> k.toString().takeIf { it.startsWith("f-") }?.let { DropFolder(it.drop(2), it) } },
                    onHold = {}, onDrop = { ids, f -> drops += ids to f.id }) {
                    LazyColumn(Modifier.fillMaxSize(), state = list) { items(keys, key = { it }) { k -> Box(Modifier.height(40.dp).fillMaxSize()) {
                        androidx.compose.material3.TextButton(onClick = { clicks += k }) { Text(k) } } } }
                }
            } }
        }
        val px = rule.density.density
        fun drag(from: Float, to: Float) = rule.onNodeWithTag("list").performMouseInput {
            moveTo(Offset(20 * px, from * px)); press(); moveTo(Offset(20 * px, (from + 10) * px)); moveTo(Offset(20 * px, to * px)); release()
        }
        drag(60f, 140f)
        assertEquals(listOf<Pair<Set<String>, String?>>(setOf("1") to "B"), drops)
        drag(60f, 90f)                                        // не папка — ничего
        drag(20f, 140f)                                       // за заголовок не тащится
        assertEquals(1, drops.size)
        clicks.clear()
        rule.onNodeWithText("2").performClick()               // обычный щелчок жив
        assertEquals(listOf("2"), clicks)
    }

    @Test
    fun folderCheckAndEye() {
        assertEquals(ToggleableState.Indeterminate, checkState(listOf("a", "b"), setOf("a", "x")))
        assertEquals(setOf("a", "b", "x"), toggleAll(listOf("a", "b"), setOf("a", "x")))
        assertEquals(setOf("x"), toggleAll(listOf("a", "b"), setOf("a", "b", "x")))
        assertEquals(listOf(Eye.NONE, Eye.SOME, Eye.ALL), listOf(0, 1, 2).map { Eye.of(it, 2) })
    }
}
