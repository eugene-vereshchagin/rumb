package osmand.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import osmand.app.i18n.tr

/** Папка, на которую бросают: [id] — группа точек или путь папки треков; null — без папки. */
internal data class DropFolder(val id: String?, val title: String)

/** Что сейчас тащат в списке точек или треков и над какой папкой. */
internal class ListDrag {
    var ids by mutableStateOf<Set<String>>(emptySet())
    var at by mutableStateOf(Offset.Zero)
    var target by mutableStateOf<DropFolder?>(null)
    val active: Boolean get() = ids.isNotEmpty()

    fun over(id: String?) = active && target != null && target?.id == id
}

/** Ключ строки списка под [y]. */
private fun LazyListState.keyAt(y: Float): Any? =
    layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.key

/**
 * Список, строки которого можно перетащить мышью на папку. Жест ловит сам список, а не строка:
 * строка при прокрутке исчезает, а перетаскивание продолжается.
 *
 * [pick] — что тащить, если взяться за строку с этим ключом (пусто — не тащится); [folderAt] — папка
 * строки, над которой мышь (null — сюда нельзя); [onHold] — задержались над папкой (раскрыть её).
 */
@Composable
internal fun DragList(
    drag: ListDrag, list: LazyListState, modifier: Modifier,
    pick: (Any) -> Set<String>, folderAt: (Any, Set<String>) -> DropFolder?,
    onHold: (DropFolder) -> Unit, onDrop: (Set<String>, DropFolder) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val nowPick by rememberUpdatedState(pick)
    val nowFolder by rememberUpdatedState(folderAt)
    val nowHold by rememberUpdatedState(onHold)
    val nowDrop by rememberUpdatedState(onDrop)
    val edge = with(LocalDensity.current) { 40.dp.toPx() }
    fun aim() {
        val size = list.layoutInfo.viewportSize
        val inside = drag.at.x >= 0 && drag.at.x < size.width && drag.at.y >= 0 && drag.at.y < size.height
        drag.target = if (inside) list.keyAt(drag.at.y)?.let { nowFolder(it, drag.ids) } else null
    }
    Box(modifier.pointerInput(drag, list) {
        val slop = 6.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val ids = list.keyAt(down.position.y)?.let { nowPick(it) }.orEmpty()
            if (ids.isEmpty()) return@awaitEachGesture
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if (!c.pressed) return@awaitEachGesture          // просто щелчок
                if ((c.position - down.position).getDistance() > slop) { c.consume(); drag.at = c.position; break }
            }
            try {
                drag.ids = ids; aim()
                val dropped = drag(down.id) { it.consume(); drag.at = it.position; aim() }
                val to = drag.target
                if (dropped && to != null) nowDrop(ids, to)
            } finally { drag.ids = emptySet(); drag.target = null }
        }
    }) {
        content()
        if (drag.active) {
            val size = list.layoutInfo.viewportSize
            Surface(color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shape = RoundedCornerShape(8.dp), shadowElevation = 6.dp,
                modifier = Modifier.offset { IntOffset((drag.at.x + 14.dp.toPx()).toInt().coerceIn(0, maxOf(0, size.width / 2)),
                    (drag.at.y + 14.dp.toPx()).toInt().coerceIn(0, maxOf(0, size.height - 44.dp.roundToPx()))) }) {
                Text(drag.target?.let { tr("app_moved_to", drag.ids.size, it.title) } ?: tr("app_drag_n", drag.ids.size),
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    // у края списка — прокручивать
    LaunchedEffect(drag.active) {
        while (drag.active) {
            withFrameNanos { }
            val h = list.layoutInfo.viewportSize.height
            val dy = when { drag.at.y < edge -> drag.at.y - edge; drag.at.y > h - edge -> drag.at.y - (h - edge); else -> 0f }
            if (dy != 0f) { list.scrollBy((dy * 0.3f).coerceIn(-24f, 24f)); if (drag.active) aim() }
        }
    }
    LaunchedEffect(drag.target) { drag.target?.let { delay(700); nowHold(it) } }
}

@Composable
internal fun rememberListDrag(): ListDrag = remember { ListDrag() }
