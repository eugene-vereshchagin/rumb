package osmand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import osmand.app.AppSettings
import osmand.app.DayNight
import osmand.app.i18n.Strings
import osmand.app.search.PoiPreset

/**
 * Действие быстрой панели: переключатель слоя, набор мест, готовый вид карты, день/ночь.
 * В настройках — строкой-id: `t:MY_POINTS`, `poi:WATER`, `look:TOPO`, `dn:NIGHT`.
 */
sealed class QuickAction(val id: String) {
    data class Toggle(val q: QuickToggle) : QuickAction("t:${q.name}")
    data class Poi(val p: PoiPreset) : QuickAction("poi:${p.name}")
    data class Look(val p: LookPreset) : QuickAction("look:${p.name}")
    data class Day(val d: DayNight) : QuickAction("dn:${d.name}")

    fun label(t: Strings): String = when (this) {
        is Toggle -> t(q.key)
        is Poi -> p.title(t)
        is Look -> t(p.key)
        is Day -> t(d.titleKey)
    }

    fun isOn(s: AppSettings): Boolean = when (this) {
        is Toggle -> q.isOn(s)
        is Poi -> s.poiLayerOn && p in s.poiLayer
        is Look -> p.matches(s)
        is Day -> s.dayNight == d
    }

    /** Щелчок: переключатель и набор мест — вкл/выкл, вид и день/ночь — выбрать. */
    fun click(s: AppSettings): AppSettings = when (this) {
        is Toggle -> q.set(s, !q.isOn(s))
        is Poi -> {
            val on = isOn(s)
            val set = if (on) s.poiLayer - p else (if (s.poiLayerOn) s.poiLayer else emptySet()) + p
            s.copy(poiLayer = set, poiLayerOn = set.isNotEmpty())
        }
        is Look -> p.apply(s)
        is Day -> s.copy(dayNight = d)
    }

    companion object {
        private val FIXED: List<QuickAction> = QuickToggle.entries.map { Toggle(it) } + LookPreset.entries.map { Look(it) } + DayNight.entries.map { Day(it) }
        private val byId = FIXED.associateBy { it.id }
        /** Всё, что можно вынести кнопкой; [sets] — наборы мест человека. */
        fun all(sets: List<PoiPreset>): List<QuickAction> = FIXED + sets.map { Poi(it) }
        fun of(id: String, sets: List<PoiPreset>): QuickAction? = id.trim().let { i -> byId[i] ?: sets.firstOrNull { "poi:${it.name}" == i }?.let { Poi(it) } }
    }
}

/** Значок действия: у переключателя свой, у набора мест — цветной кружок. */
@Composable
fun QuickActionIcon(a: QuickAction, size: Dp, description: String? = null) {
    when (a) {
        is QuickAction.Poi -> Box(Modifier.size(size * 0.7f).background(Color(a.p.color), CircleShape))
        else -> Icon(when (a) {
            is QuickAction.Toggle -> a.q.icon
            is QuickAction.Look -> Icons.Filled.Palette
            is QuickAction.Day -> when (a.d) { DayNight.DAY -> Icons.Filled.LightMode; DayNight.NIGHT -> Icons.Filled.DarkMode; else -> Icons.Filled.BrightnessAuto }
            else -> Icons.Filled.Layers
        }, description, Modifier.size(size))
    }
}

/** Элемент панели на карте: кнопка (один щелчок) или группа (всплывающее меню). */
sealed interface QuickItem

data class QuickButton(val action: QuickAction) : QuickItem

/** Группа: название (`@ключ` — строка интерфейса), значок из [GROUP_ICONS], действия по порядку. */
data class QuickGroup(val name: String, val icon: String, val actions: List<QuickAction>) : QuickItem {
    fun title(t: Strings) = if (name.startsWith("@")) t(name.drop(1)) else name.ifBlank { t("app_qb_group") }
}

/** Значки, которые можно дать группе. */
val GROUP_ICONS: List<Pair<String, ImageVector>> = listOf(
    "layers" to Icons.Filled.Layers, "hiking" to Icons.Filled.Hiking, "place" to Icons.Filled.Place,
    "poi" to Icons.Filled.TravelExplore, "terrain" to Icons.Filled.Landscape, "map" to Icons.Filled.Map,
    "palette" to Icons.Filled.Palette, "star" to Icons.Filled.Star, "folder" to Icons.Filled.Folder,
)

fun groupIcon(name: String): ImageVector = GROUP_ICONS.firstOrNull { it.first == name }?.second ?: Icons.Filled.Folder

object QuickBarCodec {
    /** Набор по умолчанию: частые слои кнопками, маршруты — группой. */
    val DEFAULT: List<QuickItem> = listOf(
        QuickButton(QuickAction.Toggle(QuickToggle.MAP_POI)),
        QuickButton(QuickAction.Toggle(QuickToggle.ANY_ZOOM_POI)),
        QuickButton(QuickAction.Toggle(QuickToggle.MY_POINTS)),
        QuickButton(QuickAction.Toggle(QuickToggle.MY_TRACKS)),
        QuickButton(QuickAction.Toggle(QuickToggle.CONTOURS)),
        QuickGroup("@app_quick_trails", "hiking", QuickToggle.entries.filter { it.trail }.map { QuickAction.Toggle(it) }),
    )

    /** `t:MAP_POI;g|<имя в URL-кодировке>|hiking|t:HIKING,t:CYCLE;…` */
    fun encode(items: List<QuickItem>): String = items.joinToString(";") { i ->
        when (i) {
            is QuickButton -> i.action.id
            is QuickGroup -> "g|" + java.net.URLEncoder.encode(i.name, "UTF-8") + "|" + i.icon + "|" + i.actions.joinToString(",") { it.id }
        }
    }

    fun decode(s: String, sets: List<PoiPreset> = PoiPreset.entries): List<QuickItem> = s.split(';').mapNotNull { e ->
        if (e.startsWith("g|")) {
            val v = e.split('|', limit = 4)
            if (v.size < 4) null else QuickGroup(java.net.URLDecoder.decode(v[1], "UTF-8"), v[2],
                v[3].split(',').mapNotNull { QuickAction.of(it, sets) }.distinct())
        } else QuickAction.of(e, sets)?.let { QuickButton(it) }
    }
}
