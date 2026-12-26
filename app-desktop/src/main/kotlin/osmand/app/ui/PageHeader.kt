package osmand.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import osmand.app.i18n.tr

/** «✕» страницы: закрыть её и вернуть место карте. */
val LocalClosePage = compositionLocalOf<() -> Unit> { {} }

/** Название настройки, к которой страницу открыли из поиска: строка с ним прокручивается на вид и подсвечивается. */
val LocalAnchor = compositionLocalOf<String?> { null }

/**
 * Заголовок любой страницы и карточки: «←» (и Esc) — на шаг назад (нет — некуда), «✕» — закрыть.
 * Один на всё приложение: кнопки всегда на одних местах.
 */
@Composable
fun PageHeader(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    val close = LocalClosePage.current
    Row(Modifier.fillMaxWidth().padding(start = if (onBack == null) 20.dp else 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("shared_string_back")) }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 4.dp, top = 8.dp, bottom = 8.dp))
        actions()
        Hint(tr("shared_string_close")) { IconButton(onClick = close) { Icon(Icons.Filled.Close, tr("shared_string_close")) } }
    }
    HorizontalDivider()
}

/** Строка настройки [title]: найденная поиском сама выезжает на вид и на миг подсвечивается. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.anchored(title: String): Modifier {
    if (LocalAnchor.current != title) return this
    val view = remember { BringIntoViewRequester() }
    val glow = remember { Animatable(0.9f) }
    LaunchedEffect(title) {
        delay(300) // колонка и раскрытая группа уже на месте
        // с запасом: видно и то, что вокруг строки и под ней
        view.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -120f, 1f, 420f))
        delay(700)
        glow.animateTo(0f, tween(1200))
    }
    return bringIntoViewRequester(view).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = glow.value))
}
