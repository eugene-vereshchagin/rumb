package osmand.app

import osmand.bridge.Camera
import osmand.bridge.MapLabels
import osmand.bridge.MapLook
import osmand.bridge.style.MapStyles
import osmand.bridge.style.styleSettingsFor
import java.io.File
import java.util.Properties

/** Папки приложения по XDG (Linux). Для Windows/macOS — потом. */
object AppPaths {
    private val home = File(System.getProperty("user.home"))
    private fun xdg(env: String, fallback: String) =
        File(System.getenv(env)?.takeIf { it.isNotBlank() } ?: File(home, fallback).path, "osmand-desktop")

    val configDir: File get() = xdg("XDG_CONFIG_HOME", ".config")
    val dataDir: File get() = xdg("XDG_DATA_HOME", ".local/share")
    val cacheDir: File get() = xdg("XDG_CACHE_HOME", ".cache")
    val defaultMapsDir: File get() = File(dataDir, "maps")
    /** Хранилище точек и треков (git-репозиторий). */
    val defaultStoreDir: File get() = File(dataDir, "store")
}

/** Дневной/ночной режим карты (как в OsmAnd; «авто» — по восходу и закату в центре карты). */
enum class DayNight { DAY, NIGHT, AUTO }

/** Единицы длины (как «Единицы измерения расстояния» в OsmAnd). */
enum class LengthUnits { KM_M, MI_FT, MI_YD, MI_M, NM_M }

/** Тема интерфейса: светлая, тёмная или как карта (ночью — тёмная). */
enum class ThemeMode { LIGHT, DARK, MAP }

/** Настройки приложения; хранятся в ~/.config/osmand-desktop/settings.properties. */
data class AppSettings(
    val mapsDir: File,
    val camera: Camera = Camera(lat = 41.6941, lon = 44.8015, zoom = 12f),
    val showDebug: Boolean = false,
    /** Язык интерфейса: тег языка или пусто — как в системе. */
    val uiLanguage: String = "",
    val theme: ThemeMode = ThemeMode.MAP,
    val units: LengthUnits = LengthUnits.KM_M,
    // Настройка карты (как «Настроить карту» в OsmAnd)
    val mapStyle: String = "default",
    /** Значения свойств и классов стиля: имя → "true"/"false" или выбранное значение. Общие для всех стилей, как в OsmAnd. */
    val styleValues: Map<String, String> = emptyMap(),
    val dayNight: DayNight = DayNight.DAY,
    val magnifier: Float = 1f,
    val textScale: Float = 1f,
    val labels: MapLabels = MapLabels(locale = "ru"),
    /** Масштаб интерфейса и карты; 0 — как в системе ([UiScale.system]). */
    val uiScale: Float = 0f,
    /** Окно: положение и размер в пикселях экрана; пусто — по умолчанию. */
    val window: WindowPlacement? = null,
    /** Хранилище точек и треков. */
    val storeDir: File = AppPaths.defaultStoreDir,
    /** Треки, показанные на карте (id). */
    val visibleTracks: Set<String> = emptySet(),
    /** Группы точек, скрытые с карты (id). */
    val hiddenGroups: Set<String> = emptySet(),
) {
    /** Действующий масштаб: заданный или системный. */
    val effectiveScale: Float get() = if (uiScale > 0f) uiScale else UiScale.system
    fun save(file: File = defaultFile) {
        val p = Properties()
        p["mapsDir"] = mapsDir.absolutePath
        p["camera.lat"] = camera.lat.toString()
        p["camera.lon"] = camera.lon.toString()
        p["camera.zoom"] = camera.zoom.toString()
        p["camera.azimuth"] = camera.azimuth.toString()
        p["camera.elevation"] = camera.elevation.toString()
        p["showDebug"] = showDebug.toString()
        p["uiLanguage"] = uiLanguage
        p["theme"] = theme.name
        p["units"] = units.name
        p["map.style"] = mapStyle
        p["map.dayNight"] = dayNight.name
        p["map.magnifier"] = magnifier.toString()
        p["map.textScale"] = textScale.toString()
        p["map.locale"] = labels.locale
        p["map.transliterate"] = labels.transliterate.toString()
        p["map.showLocal"] = labels.showLocal.toString()
        p["uiScale"] = uiScale.toString()
        window?.let { p["window"] = it.encode() }
        p["storeDir"] = storeDir.absolutePath
        p["places.visibleTracks"] = visibleTracks.joinToString(",")
        p["places.hiddenGroups"] = hiddenGroups.joinToString(",")
        styleValues.forEach { (k, v) -> p["style.$k"] = v }
        file.parentFile.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { p.store(it, "OsmAnd Desktop") }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        private fun ids(s: String?): Set<String> = s?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()

        val defaultFile: File get() = File(AppPaths.configDir, "settings.properties")

        fun load(file: File = defaultFile): AppSettings {
            val initialMaps = System.getProperty("osmand.initialMapsDir")?.let { File(it).absoluteFile.normalize() } ?: AppPaths.defaultMapsDir
            val def = AppSettings(mapsDir = initialMaps,
                storeDir = System.getProperty("osmand.storeDir")?.let(::File) ?: AppPaths.defaultStoreDir)
            if (!file.isFile) return def
            val p = Properties()
            file.inputStream().use { p.load(it) }
            fun d(k: String) = p.getProperty(k)?.toDoubleOrNull()
            fun f(k: String) = p.getProperty(k)?.toFloatOrNull()
            fun b(k: String) = p.getProperty(k)?.toBoolean()
            fun <E : Enum<E>> e(k: String, values: Array<E>, dv: E) = p.getProperty(k)?.let { n -> values.firstOrNull { it.name == n } } ?: dv
            // Старая настройка «language» (до 18.12.2026) → язык карты OsmAnd
            val oldLabels = when (p.getProperty("language")) {
                "RUSSIAN" -> MapLabels("ru")
                "RUSSIAN_OR_TRANSLIT" -> MapLabels("ru", transliterate = true)
                "RUSSIAN_AND_NATIVE" -> MapLabels("ru", showLocal = true)
                "ENGLISH_OR_TRANSLIT" -> MapLabels("en", transliterate = true)
                "NATIVE" -> MapLabels("")
                else -> null
            }
            return AppSettings(
                mapsDir = p.getProperty("mapsDir")?.let { File(it).absoluteFile.normalize() } ?: initialMaps,
                camera = Camera(
                    lat = d("camera.lat") ?: def.camera.lat,
                    lon = d("camera.lon") ?: def.camera.lon,
                    zoom = f("camera.zoom") ?: def.camera.zoom,
                    azimuth = f("camera.azimuth") ?: 0f,
                    elevation = f("camera.elevation") ?: 90f,
                ),
                showDebug = b("showDebug") ?: false,
                uiLanguage = p.getProperty("uiLanguage") ?: "",
                theme = e("theme", ThemeMode.entries.toTypedArray(), def.theme),
                units = e("units", LengthUnits.entries.toTypedArray(), def.units),
                mapStyle = p.getProperty("map.style") ?: def.mapStyle,
                styleValues = p.stringPropertyNames().filter { it.startsWith("style.") }
                    .associate { it.removePrefix("style.") to p.getProperty(it) },
                dayNight = e("map.dayNight", DayNight.entries.toTypedArray(), def.dayNight),
                magnifier = f("map.magnifier") ?: 1f,
                textScale = f("map.textScale") ?: 1f,
                labels = if (p.getProperty("map.locale") != null) MapLabels(
                    locale = p.getProperty("map.locale"),
                    transliterate = b("map.transliterate") ?: false,
                    showLocal = b("map.showLocal") ?: false,
                ) else oldLabels ?: def.labels,
                uiScale = f("uiScale") ?: 0f,
                window = p.getProperty("window")?.let(WindowPlacement::decode),
                storeDir = p.getProperty("storeDir")?.let { File(it).absoluteFile.normalize() }
                    ?: System.getProperty("osmand.storeDir")?.let(::File) ?: AppPaths.defaultStoreDir,
                visibleTracks = ids(p.getProperty("places.visibleTracks")),
                hiddenGroups = ids(p.getProperty("places.hiddenGroups")),
            )
        }
    }
}

/** Вид карты для ядра по настройкам; [night] — уже решённый ночной режим. */
fun AppSettings.mapLook(styles: MapStyles?, night: Boolean): MapLook {
    val id = mapStyle.takeIf { id -> styles?.styles?.any { it.id == id } == true } ?: MapStyles.DEFAULT
    val settings = styles?.let { styleSettingsFor(it.definition(id), styleValues, night) }
        ?: if (night) mapOf("nightMode" to "true") else emptyMap()
    return MapLook(style = id, styleSettings = settings, labels = labels, magnifier = magnifier, textScale = textScale,
        density = effectiveScale)
}

/** Положение и размер окна (пиксели экрана), развёрнуто ли оно. */
data class WindowPlacement(val x: Int, val y: Int, val width: Int, val height: Int, val maximized: Boolean) {
    fun encode() = "$x,$y,$width,$height,$maximized"

    companion object {
        fun decode(s: String): WindowPlacement? = runCatching {
            val v = s.split(',')
            WindowPlacement(v[0].toInt(), v[1].toInt(), v[2].toInt(), v[3].toInt(), v[4].toBoolean())
        }.getOrNull()
    }
}
