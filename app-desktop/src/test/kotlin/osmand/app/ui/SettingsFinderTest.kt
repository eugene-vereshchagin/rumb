package osmand.app.ui

import osmand.app.AppSettings
import osmand.app.i18n.Strings
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Поиск настроек в меню и ход по страницам: «←», «✕», закреплённое меню. */
class SettingsFinderTest {
    private val ru = Strings.load("ru")
    private fun find(q: String, s: AppSettings = AppSettings(File("maps"))) = findSettings(settingsIndex(ru, s, null), q)

    @Test
    fun peakFlagsByAnyWords() {
        for (q in listOf("флажки на вершинах", "флажки", "вершины", "высоты вершин", "подсветить вершины", "горы")) {
            val f = assertNotNull(find(q).firstOrNull { it.title == ru("app_quick_peaks") }, q)
            assertEquals(Panel.LAYERS, f.panel); assertEquals(f.title, f.anchor)
            assertTrue(f.set!!(AppSettings(File("maps")), true).peakFlags); assertFalse(f.set.invoke(AppSettings(File("maps"), peakFlags = true), false).peakFlags)
        }
        assertEquals(ru("app_quick_peaks"), find("флажки на вершинах").first().title)
    }

    @Test
    fun otherSettings() {
        fun has(q: String, title: String) = assertTrue(find(q).any { it.title == ru(title) }, q)
        has("крестик", "app_center_mark"); has("спутник", "app_layer_esri_sat"); has("тёмная", "daynight_mode_app_theme")
        has("темная", "daynight"); has("изолинии", "app_quick_contours"); has("прокси", "proxy_pref_title"); has("компас", "map_widget_compass")
        has("треки", "shared_string_tracks"); has("сетка", "app_quick_utm_grid")
        for (q in listOf("увеличение высоты гор", "вертикальное увеличение", "высота гор", "горы выше реальной")) {
            val f = assertNotNull(find(q).firstOrNull { it.title == ru("app_mountain_height") }, q); assertEquals(Panel.HIGHLIGHT, f.panel)
        }
        assertTrue(find("ъъъ").isEmpty()); assertTrue(find("  ").isEmpty())
    }

    /** Каждая строка поиска переведена и на русский, и на английский. */
    @Test
    fun everythingHasName() {
        for (t in listOf(ru, Strings.load("en"))) for (e in settingsIndex(t, AppSettings(File("maps")), null)) {
            assertTrue(e.title.isNotBlank()); assertFalse(Regex("(app|map|shared_string)_[a-z_]+").matches(e.title), e.title)
        }
        for (k in PageRow.entries.map { it.key } + MenuEntry.entries.flatMap { listOfNotNull(it.titleKey, it.hintKey) } + MapGroup.entries.map { it.titleKey }) assertTrue(ru.has(k), k)
    }

    /** Список один: на страницу ведёт меню, строки страниц названы через [PageRow] — иначе поиск их не найдёт. */
    @Test
    fun nothingIsListedTwice() {
        assertEquals(Panel.entries.toSet(), MenuEntry.entries.mapNotNull { it.page }.toSet())
        for (e in MenuEntry.entries) assertTrue(find(ru(e.titleKey)).any { it.entry == e }, e.name)
        val index = settingsIndex(ru, AppSettings(File("maps")), null)
        for (r in PageRow.entries) assertTrue(index.any { it.panel == r.page && it.anchor == ru(r.key) }, r.name)
        val literal = Regex("""(?:SwitchRow|ChoiceRow(?:<[^>]*>)?)\(\s*t\("([a-z_0-9]+)"\)""")
        val dialogs = setOf("app_layer_file_yandex") // строка окна, а не страницы
        for (page in listOf("LayersPanel", "ConfigureMapPanel", "PointsSettingsPanel", "LocationPanel", "ConfigureScreenPanel", "SettingsPanel"))
            assertEquals(emptyList(), literal.findAll(File("src/main/kotlin/osmand/app/ui/$page.kt").readText()).map { it.groupValues[1] }.filter { it !in dialogs }.toList(), page)
        assertTrue(osmand.app.ScreenElement.HIGHLIGHT in osmand.app.ScreenElement.BUTTONS)
    }

    /** Повтор ключа молча подменяет чужую подпись. */
    @Test
    fun noDuplicateKeys() {
        for (l in listOf("ru", "en")) {
            val keys = File("src/main/resources/i18n/app/$l.properties").readLines().filter { "=" in it && !it.startsWith("#") }.map { it.substringBefore("=").trim() }
            assertEquals(emptyList(), keys.groupBy { it }.filter { it.value.size > 1 }.keys.toList(), l)
        }
    }

    @Test
    fun backGoesStepByStep() {
        val s = ScreenState()
        s.openMenu(); s.openFromMenu(Panel.LAYERS)
        assertFalse(s.menuOpen)
        s.panel = Panel.MAPS                       // со страницы на страницу
        s.back(); assertEquals(Panel.LAYERS, s.panel)
        s.back(); assertNull(s.panel); assertTrue(s.menuOpen)
        // «✕» закрывает всё, и прежний путь забыт
        s.openFromMenu(Panel.LAYERS); s.panel = Panel.MAPS; s.panel = null
        assertFalse(s.menuOpen)
        // открыли с карты — на карту и вернёт, даже если раньше приходили из меню
        s.panel = Panel.ROUTE; s.back(); assertNull(s.panel); assertFalse(s.menuOpen)
        s.toggle(Panel.SEARCH); s.panel = Panel.MAPS; s.back(); assertEquals(Panel.SEARCH, s.panel)
        s.back(); assertNull(s.panel); assertFalse(s.menuOpen)
        s.toggle(Panel.SETTINGS); s.toggle(Panel.SETTINGS); assertNull(s.panel); assertFalse(s.menuOpen)
        // ходьба по кругу путь не растит
        s.openFromMenu(Panel.LAYERS); s.panel = Panel.MAPS; s.panel = Panel.LAYERS
        s.back(); assertNull(s.panel)
    }

    @Test
    fun pinnedMenuStays() {
        val s = ScreenState().apply { menuPinned = true; menuOpen = true }
        s.openFromMenu(Panel.LAYERS, "строка")
        assertTrue(s.menuOpen); assertFalse(s.canGoBack); assertEquals("строка", s.anchor)
        s.panel = Panel.MAPS
        assertTrue(s.canGoBack); assertNull(s.anchor)
        s.toggle(Panel.MAPS); assertNull(s.panel); assertTrue(s.menuOpen)
    }

    @Test
    fun ignoredFolderFirst() {
        val s = ScreenState()
        s.openFromMenu(Panel.MY_PLACES); s.places.ignored = true
        s.places.trackId = "t"; s.back()           // карточка — в список, строка на виду
        assertNull(s.places.trackId); assertEquals("t", s.places.focus); assertTrue(s.places.ignored)
        s.back(); assertFalse(s.places.ignored); assertEquals(Panel.MY_PLACES, s.panel)
        s.back(); assertNull(s.panel)
    }
}
