package osmand.app.diag

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.tooling.ComposeToolingApi
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import osmand.app.AppSettings
import osmand.app.DayNight
import osmand.app.MapController
import osmand.app.i18n.Strings
import osmand.app.ui.MenuEntry
import osmand.app.ui.OpenPopups
import osmand.app.ui.PageRow
import osmand.app.ui.ScreenState
import osmand.app.ui.styleName
import osmand.bridge.style.MapStyles
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Для проверки окна снаружи (scripts/ui-smoke.py): что сейчас на экране — в файл, десять раз в секунду.
 * Там состояние (страница, меню, карта), пункты меню из [MenuEntry] и всё видимое с надписями и местом
 * в окне, поэтому проверке не нужны ни координаты, ни свой список пунктов.
 * Только если задано `-Drumb.uiDump=<файл>`: в файле видны имена точек и набранный текст.
 */
@OptIn(ComposeToolingApi::class)
@Composable
fun UiDump(window: ComposeWindow, screen: ScreenState, settings: AppSettings, strings: Strings, styles: MapStyles?, map: MapController, startError: String?) {
    val path = System.getProperty("rumb.uiDump") ?: return
    val s by rememberUpdatedState(settings)
    val t by rememberUpdatedState(strings)
    LaunchedEffect(path) {
        val out = File(path).absoluteFile
        out.parentFile.mkdirs()
        val tmp = File(out.path + ".tmp")
        var seq = 0L
        while (true) {
            val area = Rect(0f, 0f, window.contentPane.width.toFloat(), window.contentPane.height.toFloat())
            val cam = map.camera.value
            val dump = buildJsonObject {
                put("seq", ++seq)
                put("error", startError)
                put("page", screen.panel?.name)
                put("menu", screen.menuOpen)
                put("popups", OpenPopups.count)
                put("measure", screen.measure.active)
                put("debug", s.showDebug)
                put("style", s.mapStyle)
                put("dayNight", s.dayNight.name)
                put("lat", cam.lat); put("lon", cam.lon); put("zoom", cam.zoom); put("azimuth", cam.azimuth); put("tilt", cam.elevation)
                put("settled", map.settled.value)
                put("entries", buildJsonArray {
                    for (e in MenuEntry.entries) add(buildJsonObject { put("id", e.name); put("title", t(e.titleKey)); put("page", e.page?.name) })
                })
                put("rows", JsonObject(PageRow.entries.associate { it.name to JsonPrimitive(t(it.key)) }))
                put("styles", JsonObject(styles?.styles.orEmpty().associate { it.id to JsonPrimitive(t.styleName(it.id, it.osmandName)) }))
                put("dayNights", JsonObject(DayNight.entries.associate { it.name to JsonPrimitive(t(it.titleKey)) }))
                put("texts", JsonObject(listOf("shared_string_close", "shared_string_back").associateWith { JsonPrimitive(t(it)) }))
                put("nodes", buildJsonArray { for (o in window.semanticsOwners) walk(o.rootSemanticsNode, area) { add(it) } })
            }.toString()
            withContext(Dispatchers.IO) {
                runCatching {
                    tmp.writeText(dump)
                    Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
            delay(100)
        }
    }
}

/** Видимое с надписью или нажимаемое; место — видимая часть, без обрезанного прокруткой. */
private fun walk(n: SemanticsNode, area: Rect, add: (JsonObject) -> Unit) {
    val r = n.boundsInWindow.intersect(area)
    if (r.width > 1 && r.height > 1) {
        val c = n.config
        val text = (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text))
        val label = c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val click = c.getOrNull(SemanticsActions.OnClick) != null
        if (text.isNotEmpty() || label.isNotEmpty() || click) add(buildJsonObject {
            put("text", buildJsonArray { (text + label).forEach { add(JsonPrimitive(it)) } })
            put("click", click)
            c.getOrNull(SemanticsProperties.Selected)?.let { put("selected", it) }
            put("x", r.left); put("y", r.top); put("w", r.width); put("h", r.height)
        })
    }
    n.children.forEach { walk(it, area, add) }
}
