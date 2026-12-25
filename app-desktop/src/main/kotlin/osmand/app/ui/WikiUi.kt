package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import osmand.app.i18n.LocalStrings
import osmand.app.search.WikiService
import osmand.bridge.search.WikiHit

/** HTML статьи → текст с абзацами и заголовками (ссылки — просто текстом). */
fun wikiText(html: String) = buildAnnotatedString {
    val blocks = Regex("<(h[1-6]|p|li)[^>]*>(.*?)</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).findAll(html)
    var first = true
    var toc = false
    var prevLi = false
    for (m in blocks) {
        val text = unescape(m.groupValues[2].replace(Regex("<[^>]+>"), "")).trim()
        if (text.isEmpty()) continue
        val tag = m.groupValues[1].lowercase()
        // оглавление статьи («Contents» и список разделов) — пропускаем
        if (tag.startsWith("h")) toc = text.lowercase() in TOC_TITLES
        if (toc) continue
        val li = tag == "li"
        if (!first) append(if (li && prevLi) "\n" else "\n\n")
        first = false
        prevLi = li
        when (tag) {
            "p" -> append(text)
            "li" -> append("• $text")
            else -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text) }
        }
    }
}

private val TOC_TITLES = setOf("contents", "содержание", "inhaltsverzeichnis", "sommaire", "contenido", "зміст")

internal fun unescape(s: String): String = Regex("&(#x?[0-9a-fA-F]+|[a-z]+);").replace(s) { m ->
    val e = m.groupValues[1]
    when {
        e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
        e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
        else -> when (e) { "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> "\u00A0"; "mdash" -> "—"; "ndash" -> "–"; else -> m.value }
    }
}

/** Карточка статьи Википедии: краткое описание, текст, «Открыть в браузере», «Сделать целью», «В мои точки». */
@Composable
fun WikiCard(hit: WikiHit, wiki: WikiService, lang: String, onTarget: () -> Unit, onAddPoint: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    var article by remember(hit.id) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(hit.id) { wiki.article(hit.id, lang) { article = it } }
    Surface(modifier.widthIn(max = 560.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CardTitle(hit.title, onClose)
            hit.short?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
            val a = article
            if (a == null) Text(t("app_wiki_loading"), style = MaterialTheme.typography.bodySmall)
            else SelectionContainer {
                Text(wikiText(a.second), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
            }
            Row {
                TextButton(onClick = {
                    val l = a?.first ?: osmand.bridge.search.WikiFinder.pick(hit.langs, lang) ?: "en"
                    openInBrowser("https://$l.wikipedia.org/wiki/" + java.net.URLEncoder.encode(hit.title.replace(' ', '_'), "UTF-8").replace("+", "_"))
                }) { Text(t("app_wiki_open")) }
                TextButton(onClick = onTarget) { Text(t("app_target_set")) }
                TextButton(onClick = onAddPoint) { Text(t("favourites_context_menu_add")) }
            }
        }
    }
}

/** Карточка места Викимапии: фото, описание, «Открыть в браузере», «Сделать целью», «В мои точки». */
@Composable
fun WikimapiaCard(p: osmand.app.search.WmPlace, load: ((osmand.app.search.WmInfo?) -> Unit) -> Unit, lang: String,
                  onTarget: () -> Unit, onAddPoint: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    var info by remember(p.id) { mutableStateOf<osmand.app.search.WmInfo?>(null) }
    var done by remember(p.id) { mutableStateOf(false) }
    var photo by remember(p.id) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(p.id) { load { info = it; done = true } }
    LaunchedEffect(info) {
        val u = info?.photoUrl ?: return@LaunchedEffect
        photo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            osmand.bridge.OnlineTileProvider.fetch(u)?.let { b -> runCatching { org.jetbrains.skia.Image.makeFromEncoded(b).toComposeImageBitmap() }.getOrNull() }
        }
    }
    Surface(modifier.widthIn(max = 560.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CardTitle(info?.title?.ifBlank { null } ?: p.name, onClose)
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                photo?.let { androidx.compose.foundation.Image(it, null, Modifier.heightIn(max = 220.dp)) }
                val i = info
                if (i != null && i.description.isNotBlank()) SelectionContainer { Text(i.description, style = MaterialTheme.typography.bodyMedium) }
                else Text(t(if (!done) "app_wikimapia_loading" else if (i == null) "app_wikimapia_failed" else "app_wikimapia_no_descr"), style = MaterialTheme.typography.bodySmall)
            }
            Text("Wikimapia (CC BY-SA)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row {
                TextButton(onClick = { openInBrowser(osmand.app.search.Wikimapia.pageUrl(p.id, lang)) }) { Text(t("app_wiki_open")) }
                TextButton(onClick = onTarget) { Text(t("app_target_set")) }
                TextButton(onClick = onAddPoint) { Text(t("favourites_context_menu_add")) }
            }
        }
    }
}

@Composable
internal fun CardTitle(title: String, onClose: () -> Unit) = Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    androidx.compose.material3.IconButton(onClick = onClose) { androidx.compose.material3.Icon(Icons.Filled.Close, LocalStrings.current("shared_string_close")) }
}
