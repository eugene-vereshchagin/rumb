package osmand.app

import osmand.bridge.Camera
import osmand.bridge.MapLabels
import osmand.bridge.MapLook
import osmand.bridge.style.MapStyles
import osmand.bridge.style.styleSettingsFor
import java.io.File
import java.util.Properties

/**
 * Папки приложения. Linux — по XDG: `~/.config/rumb`, `~/.local/share/rumb`, `~/.cache/rumb`.
 * macOS — `~/Library/Application Support/rumb`, кэш и журналы — в `Caches` и `Logs` рядом.
 * Windows — настройки и данные в `%APPDATA%\rumb`, кэш и журналы в `%LOCALAPPDATA%\rumb`
 * (переменные XDG_* и там главнее — так работают тесты).
 */
object AppPaths {
    /** Сохранённые картинки слоёв карты. */
    val tilesDir: java.io.File get() = java.io.File(cacheDir, "tiles")
    /** Карты-картинки файлами: что лежит здесь, то и есть в «Что на карте». */
    val tileMapsDir: java.io.File get() = java.io.File(dataDir, "tiles")

    /** «Загрузки» человека: на Linux — как она названа в системе (user-dirs.dirs); нет такой — домашняя папка. */
    val downloadsDir: File get() {
        val named = runCatching { File(System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.config", "user-dirs.dirs").readLines() }.getOrNull()?.let { userDir(it, "DOWNLOAD", home) }
        return listOfNotNull(named, File(home, "Downloads")).firstOrNull { it.isDirectory } ?: home
    }

    internal fun userDir(lines: List<String>, name: String, home: File): File? =
        lines.firstNotNullOfOrNull { Regex("""^\s*XDG_${name}_DIR="(.*)"\s*$""").find(it) }?.groupValues?.get(1)?.replace("\$HOME", home.path)?.let(::File)?.takeIf { it.isAbsolute }

    /** Имя приложения в путях (проект называется Rumb / Румб). */
    const val NAME = "rumb"
    /** Прежнее имя (до 18.12.2026): из этих папок данные переносятся при первом запуске. */
    const val LEGACY_NAME = "osmand-desktop"

    private val home = File(System.getProperty("user.home"))
    val isWindows = System.getProperty("os.name").startsWith("Windows")
    val isMac = System.getProperty("os.name").startsWith("Mac")
    private fun winBase(env: String) = System.getenv(env)?.takeIf { it.isNotBlank() }
    private fun xdg(env: String, fallback: String, name: String = NAME): File {
        System.getenv(env)?.takeIf { it.isNotBlank() }?.let { return File(it, name) }
        if (isWindows) {
            val roaming = winBase("APPDATA") ?: File(home, "AppData/Roaming").path
            val local = winBase("LOCALAPPDATA") ?: File(home, "AppData/Local").path
            return when (env) {
                "XDG_CACHE_HOME" -> File(local, "$name/cache")
                "XDG_STATE_HOME" -> File(local, "$name/logs")
                "XDG_CONFIG_HOME" -> File(roaming, "$name/config")
                else -> File(roaming, name)
            }
        }
        if (isMac) {
            val lib = File(home, "Library")
            return when (env) {
                "XDG_CACHE_HOME" -> File(lib, "Caches/$name")
                "XDG_STATE_HOME" -> File(lib, "Logs/$name")
                "XDG_CONFIG_HOME" -> File(lib, "Application Support/$name/config")
                else -> File(lib, "Application Support/$name")
            }
        }
        return File(File(home, fallback), name)
    }

    val configDir: File get() = xdg("XDG_CONFIG_HOME", ".config")
    val dataDir: File get() = xdg("XDG_DATA_HOME", ".local/share")
    val cacheDir: File get() = xdg("XDG_CACHE_HOME", ".cache")
    /** Журналы (падения): ~/.local/state/rumb. */
    val stateDir: File get() = xdg("XDG_STATE_HOME", ".local/state")
    val defaultMapsDir: File get() = File(dataDir, "maps")
    /** Хранилище точек и треков (git-репозиторий). */
    val defaultStoreDir: File get() = File(dataDir, "store")

    val legacyConfigDir: File get() = xdg("XDG_CONFIG_HOME", ".config", LEGACY_NAME)
    val legacyDataDir: File get() = xdg("XDG_DATA_HOME", ".local/share", LEGACY_NAME)
}

/** Дневной/ночной режим карты (как в OsmAnd; «авто» — по восходу и закату в центре карты). */
enum class DayNight(val titleKey: String, val descrKey: String? = null) {
    DAY("daynight_mode_day"), NIGHT("daynight_mode_night"), AUTO("daynight_mode_auto", "daynight_mode_sunrise_sunset_summary")
}

/** Единицы длины (как «Единицы измерения расстояния» в OsmAnd). */
enum class LengthUnits(val titleKey: String) { KM_M("si_km_m"), MI_FT("si_mi_feet"), MI_YD("si_mi_yard"), MI_M("si_mi_meters"), NM_M("si_nm_mt") }

/** Компас на карте — как в OsmAnd («Настроить экран» → кнопки). */
enum class CompassMode(val titleKey: String, val descrKey: String? = null) {
    ALWAYS("compass_always_visible"), ROTATED("compass_visible_if_map_rotated", "compass_visible_if_map_rotated_desc"), HIDDEN("compass_always_hidden")
}

/** Панели виджетов, как в OsmAnd. */
enum class WidgetPanel(val titleKey: String) { TOP("top_widgets_panel"), LEFT("map_widget_left"), RIGHT("map_widget_right"), BOTTOM("bottom_widgets_panel") }

/** Отключаемые элементы экрана карты (у каждого профиля свои). */
enum class ScreenElement(val titleKey: String, val descrKey: String? = null, val panel: WidgetPanel? = null) {
    PANEL_TOP(WidgetPanel.TOP), PANEL_LEFT(WidgetPanel.LEFT), PANEL_RIGHT(WidgetPanel.RIGHT), PANEL_BOTTOM(WidgetPanel.BOTTOM),
    MENU("app_menu", "app_el_menu_descr"),
    PROFILE("switch_profile", "app_el_profile_descr"),
    SEARCH("app_menu_search", "app_el_search_descr"),
    QUICK("app_layers", "app_el_quick_descr"),
    /** Панель кнопок у левого края (отдельно от кнопки «Что на карте»). */
    QUICK_BAR("app_qb_title", "app_el_quickbar_descr"),
    HIGHLIGHT("app_highlight", "app_el_highlight_descr"),
    ROUTE("app_route", "app_el_route_descr"),
    MEASURE("app_measure", "app_el_measure_descr"),
    RECORD("record_plugin_name", "app_el_record_descr"),
    MODE_3D("map_3d_mode_action", "app_el_3d_descr"),
    MY_LOCATION("shared_string_my_location", "app_el_my_location_descr");

    constructor(panel: WidgetPanel) : this(panel.titleKey, null, panel)

    companion object {
        /** Кнопки на карте — в порядке страницы «Кнопки и виджеты». */
        val BUTTONS by lazy { entries.filter { it.panel == null } }

        fun panel(p: WidgetPanel) = entries.first { it.panel == p }
    }
}

/** Виджет на карте; [panels] — куда его можно поставить (первая — по умолчанию). */
enum class WidgetKind(val titleKey: String, val descrKey: String?, val panels: List<WidgetPanel>, val developer: Boolean = false) {
    COORDS_CURSOR("app_widget_coords_cursor", "app_widget_coords_cursor_descr", listOf(WidgetPanel.TOP, WidgetPanel.BOTTOM)),
    COORDS_CENTER("coordinates_widget_map_center", "coordinates_widget_map_center_desc", listOf(WidgetPanel.TOP, WidgetPanel.BOTTOM)),
    TIME("map_widget_plain_time", null, listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    SUN_POSITION("map_widget_sun_position", "map_widget_sun_position_desc", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    SUNRISE("shared_string_sunrise", "map_widget_sunrise_desc", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    SUNSET("shared_string_sunset", "map_widget_sunset_desc", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    BATTERY("map_widget_battery", null, listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    // по местоположению (нужен источник: «Настройки» → «Источник местоположения»)
    SPEED("shared_string_speed", "app_widget_speed_descr", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    ALTITUDE("altitude", "map_widget_altitude_desc", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    ALTITUDE_CENTER("map_widget_altitude_map_center", "map_widget_altitude_map_center_desc", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    GPS_INFO("map_widget_gps_info", "app_widget_gps_descr", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT)),
    COORDS_MY("coordinates_widget_current_location", "coordinates_widget_current_location_desc", listOf(WidgetPanel.TOP, WidgetPanel.BOTTOM)),
    ZOOM("map_widget_zoom_level", "map_widget_zoom_level_desc", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT), developer = true),
    TILT("map_widget_camera_tilt", "map_widget_camera_tilt_desc", listOf(WidgetPanel.RIGHT, WidgetPanel.LEFT), developer = true),
}

/** Включённый виджет и его панель; порядок в списке настроек — порядок на экране. */
data class WidgetSlot(val kind: WidgetKind, val panel: WidgetPanel)

val DEFAULT_WIDGETS = listOf(
    WidgetSlot(WidgetKind.COORDS_CURSOR, WidgetPanel.TOP),
    WidgetSlot(WidgetKind.TIME, WidgetPanel.RIGHT),
    WidgetSlot(WidgetKind.SUN_POSITION, WidgetPanel.RIGHT),
    WidgetSlot(WidgetKind.BATTERY, WidgetPanel.RIGHT),
)

/**
 * Профиль, как в OsmAnd: свой набор настроек карты, экрана и единиц. Общие настройки
 * (язык, папки, прокси, источник местоположения) — одни на всё приложение.
 */
enum class AppProfile(val titleKey: String) {
    BROWSE("app_mode_default"),
    /** В движении: ведение за местом (на ноутбуке — один профиль на машину, велосипед и пешком). */
    MOVING("app_profile_moving");

    companion object {
        /** По имени из файла; «CAR» — прежнее имя профиля «В движении». */
        fun of(name: String?): AppProfile? = if (name == "CAR") MOVING else entries.firstOrNull { it.name == name }
    }
}

/** Ориентация карты при ведении за местом (OsmAnd «Ориентация карты»). */
enum class MapOrientation(val titleKey: String) { NORTH("rotate_map_north_opt"), BEARING("rotate_map_bearing_opt") }

/** Тема интерфейса: светлая, тёмная или как карта (ночью — тёмная). */
enum class ThemeMode(val titleKey: String, val descrKey: String? = null) { LIGHT("light_theme"), DARK("dark_theme"), MAP("app_theme_like_map", "app_theme_like_map_descr") }

/** Настройки приложения; хранятся в ~/.config/rumb/settings.properties. */
data class AppSettings(
    val mapsDir: File,
    /** Сначала — весь мир: где человек, программа не знает. */
    val camera: Camera = Camera(lat = 30.0, lon = 15.0, zoom = 2f),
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
    /** Язык подписей по стране в центре карты (правила [labelRules]; нет правила — [labels]). */
    val labelsByCountry: Boolean = false,
    /** id страны (дерево регионов OsmAnd) → язык подписей. */
    val labelRules: Map<String, MapLabels> = emptyMap(),
    /** Масштаб интерфейса и карты; 0 — как в системе ([UiScale.system]). */
    val uiScale: Float = 0f,
    /** Ширина боковой панели (dp), меняется перетаскиванием её края. */
    val panelWidth: Int = PANEL_WIDTH_DEFAULT,
    /** Главное меню закреплено: открыто постоянно, панели — справа от него. */
    val menuPinned: Boolean = false,
    /** Окно: положение и размер в пикселях экрана; пусто — по умолчанию. */
    val window: WindowPlacement? = null,
    /** Хранилище точек и треков. */
    val storeDir: File = AppPaths.defaultStoreDir,
    /** Треки, показанные на карте (id). */
    val visibleTracks: Set<String> = emptySet(),
    /** Группы точек, скрытые с карты (id). */
    val hiddenGroups: Set<String> = emptySet(),
    // Единицы и форматы
    val coordFormat: CoordFormat = CoordFormat.DD,
    // Настроить экран
    val widgets: List<WidgetSlot> = DEFAULT_WIDGETS,
    val transparentWidgets: Boolean = false,
    val compass: CompassMode = CompassMode.ROTATED,
    val zoomButtons: Boolean = true,
    val scaleBar: Boolean = true,
    /** Панель кнопок на карте: кнопки (один щелчок) и группы (всплывающее меню); своя у профиля. */
    val quickBar: List<osmand.app.ui.QuickItem> = osmand.app.ui.QuickBarCodec.DEFAULT,
    /** Отметка центра карты (крестик). */
    val centerMark: Boolean = false,
    /** Заливать скачанные регионы на мелких масштабах (OsmAnd: «Границы скачанных карт»). */
    val downloadedRegions: Boolean = true,
    // Свои точки и треки на карте (свои у профиля: ключи map.points.*)
    val showPoints: Boolean = true,
    /** Названия своих точек под значками. */
    val pointNames: Boolean = false,
    val showTracks: Boolean = true,
    /** Какие статусы точек показывать (архив по умолчанию скрыт). */
    val pointStatuses: Set<osmand.model.PointStatus> = osmand.model.PointStatus.entries.toSet() - osmand.model.PointStatus.ARCHIVED,
    /** Размер значка точки, dp. */
    val pointSize: Int = 26,
    /** С какого масштаба показывать свои точки (0 — всегда). */
    val pointsMinZoom: Int = 0,
    /** Статус новой точки. */
    val newPointStatus: osmand.model.PointStatus = osmand.model.PointStatus.PLANNED,
    /** Правила «Был тут?». */
    val visits: osmand.model.visits.VisitConfig = osmand.model.visits.VisitConfig(),
    /** Профиль маршрута (routing.xml) или «straight». */
    val routeProfile: String = "car",
    /** Включённые параметры маршрута: «профиль:параметр». */
    val routeParams: Set<String> = emptySet(),
    /** Обмениваться с сервером самому: при запуске, после правок, раз в 10 минут и при закрытии. */
    val autoSync: Boolean = true,
    /** Цели на карте (до 5): расстояние и направление до них — в плашке сверху. */
    val targets: List<TargetPoint> = emptyList(),
    /** Дороги, которые маршрут объезжает. */
    val avoidRoads: List<AvoidRoad> = emptyList(),
    /** Онлайн-подложка: id источника (пусто — нет), поверх карты или вместо, прозрачность, только кэш. */
    /** Слои над картой, верхний — первым ([MapLayers.kt]); выключенные помнят прозрачность. */
    val layers: List<LayerState> = emptyList(),
    /** Вторая карта: полупрозрачно поверх выбранной; null — нет. */
    val overMap: String? = null,
    /** Выключенные карты (имена папок в папке карт). */
    val mapsOff: Set<String> = emptySet(),
    val customLayers: List<CustomLayer> = emptyList(),
    /** Карты, найденные в папке ([TileMaps]); в файл настроек не пишутся. */
    val folderMaps: List<CustomLayer> = emptyList(),
    /** Свой ключ API Викимапии (названия и описания мест); пусто — только картинка. */
    val wikimapiaKey: String = "",
    /** Слои — только из сохранённого, ничего не качать. */
    val onlineOffline: Boolean = false,
    /** Слой «Википедия» (по скачанным `.wiki.obf`). */
    val wikiLayer: Boolean = false,
    /** Флажки с высотой над вершинами. */
    val peakFlags: Boolean = false,
    /** Подсветить границы [borderKinds]. */
    val borders: Boolean = false,
    val borderKinds: Set<osmand.bridge.search.BorderKind> = osmand.bridge.search.BorderKind.entries.toSet(),
    /** Сетка UTM/MGRS поверх карты. */
    val utmGrid: Boolean = false,
    /** Круги-радиусы вокруг своего места (или центра карты). */
    val rings: Boolean = false,
    /** Раскраска выбранного трека: одним цветом, по высоте, уклону, скорости. */
    val trackColoring: TrackColoring = TrackColoring.NONE,
    /** Как выделять свои точки среди мест карты (можно сочетать). */
    val ownMarks: Set<OwnMark> = OwnMark.DEFAULT,
    /** Подсказка при наведении мыши на свою точку и что в ней показывать. */
    val pointTip: Boolean = true,
    val pointTipFields: Set<PointTipField> = PointTipField.DEFAULT,
    /**
     * «Места на любом масштабе»: показать всё, что включено, — свои точки (вопреки [pointsMinZoom])
     * и места скачанных карт (если включены «Значки карты»).
     */
    val anyZoom: Boolean = false,
    /** Слой выбранных типов мест на любом масштабе: включён ли и какие наборы. */
    val poiLayerOn: Boolean = false,
    /** «Подсветить места»: недавние типы, через запятую. */
    val highlightRecent: String = "",
    /** Дополнять подсветку из Викиданных. */
    val highlightWikidata: Boolean = false,
    /** Дополнять подсветку местами из Викимапии (нужен ключ). */
    val highlightWikimapia: Boolean = false,
    val poiLayer: Set<osmand.app.search.PoiPreset> = osmand.app.search.PoiPreset.DEFAULT,
    /** Наборы мест, если человек их менял (одни на все профили); null — начальные. Менять — [osmand.app.search.withPlaceSets]. */
    val ownPlaceSets: List<osmand.app.search.PoiPreset>? = null,
    /** Общие репозитории с друзьями. */
    val sharedRepos: List<osmand.app.places.SharedRepo> = emptyList(),
    /** client id OAuth-приложения GitHub для входа по коду (пусто — встроенный, если есть). */
    val githubClientId: String = "",
    /** Запись трека: фильтры (общие). */
    val record: osmand.model.record.RecordConfig = osmand.model.record.RecordConfig(),
    /** Начинать запись при переходе в профиль «В движении». */
    val recordAutoStart: Boolean = false,
    // Рельеф по файлам высот (свой у профиля: ключи map.terrain.*)
    val terrainRelief: Boolean = true,
    val terrainExaggeration: Float = 1f,
    val terrainShadows: Boolean = true,
    /** Скрытые элементы экрана: панели виджетов и кнопки. */
    val hidden: Set<ScreenElement> = emptySet(),
    /** Прокси для загрузок: «хост:порт» или пусто. */
    val proxy: String = "",
    // Профили
    val profile: AppProfile = AppProfile.BROWSE,
    /** Настройки остальных профилей (ключ → значение, как в файле), пока они не выбраны. */
    val profileStash: Map<AppProfile, Map<String, String>> = emptyMap(),
    // Ведение за местом (свои у профиля)
    val mapOrientation: MapOrientation = MapOrientation.NORTH,
    /** Своё место внизу экрана (дорога впереди видна), иначе по центру. */
    val markerLow: Boolean = false,
    val autoZoom: Boolean = false,
    /** Не гасить экран, пока карта ведётся за местом. */
    val keepScreenOn: Boolean = false,
    /** Источник местоположения (общий). */
    val location: osmand.app.location.LocationConfig = osmand.app.location.LocationConfig(),
) {
    /** Действующий масштаб: заданный или системный. */
    val effectiveScale: Float get() = if (uiScale > 0f) uiScale else UiScale.system
    fun shows(e: ScreenElement) = e !in hidden
    /** Наборы мест этого человека по порядку. */
    val placeSets: List<osmand.app.search.PoiPreset> get() = ownPlaceSets ?: osmand.app.search.PoiPreset.entries

    /** Все настройки плоско, как ключи файла (текущий профиль — без префикса). */
    fun flat(): Properties {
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
        p["map.labelsByCountry"] = labelsByCountry.toString()
        p["map.labelRules"] = encodeLabelRules(labelRules)
        p["uiScale"] = uiScale.toString()
        p["ui.panelWidth"] = panelWidth.toString()
        p["ui.menuPinned"] = menuPinned.toString()
        window?.let { p["window"] = it.encode() }
        p["storeDir"] = storeDir.absolutePath
        p["places.visibleTracks"] = visibleTracks.joinToString(",")
        p["places.hiddenGroups"] = hiddenGroups.joinToString(",")
        p["coordFormat"] = coordFormat.name
        p["widgets"] = widgets.joinToString(",") { "${it.kind.name}:${it.panel.name}" }
        p["widgets.transparent"] = transparentWidgets.toString()
        p["screen.compass"] = compass.name
        p["screen.zoomButtons"] = zoomButtons.toString()
        p["screen.scaleBar"] = scaleBar.toString()
        p["screen.centerMark"] = centerMark.toString()
        p["screen.quickBar"] = osmand.app.ui.QuickBarCodec.encode(quickBar)
        p["map.downloadedRegions"] = downloadedRegions.toString()
        p["map.points.show"] = showPoints.toString()
        p["map.points.names"] = pointNames.toString()
        p["map.points.tracks"] = showTracks.toString()
        p["map.points.statuses"] = pointStatuses.joinToString(",") { it.name }
        p["map.points.size"] = pointSize.toString()
        p["map.points.minZoom"] = pointsMinZoom.toString()
        p["points.newStatus"] = newPointStatus.name
        p["visits.smallRadius"] = visits.smallRadius.toString()
        p["visits.normalRadius"] = visits.normalRadius.toString()
        p["visits.areaRadius"] = visits.areaRadius.toString()
        p["visits.stayVerifiedMin"] = visits.stayVerifiedMin.toString()
        p["visits.stayConfidentMin"] = visits.stayConfidentMin.toString()
        p["visits.closeFraction"] = visits.closeFraction.toString()
        p["visits.promoteSeen"] = visits.promoteSeen.toString()
        p["visits.logOthers"] = visits.logOthers.toString()
        p["visits.verifyGroups"] = visits.verifyGroups.sorted().joinToString(",")
        p["route.profile"] = routeProfile
        p["route.params"] = routeParams.joinToString(",")
        p["sync.auto"] = autoSync.toString()
        p["sync.githubClientId"] = githubClientId
        p["targets"] = targets.joinToString(";") { "${it.lat},${it.lon},${it.name.replace(';', ' ').replace(',', ' ')}" }
        p["route.avoid"] = avoidRoads.joinToString(";") { "${it.id},${it.lat},${it.lon},${it.name.replace(';', ' ').replace(',', ' ')}" }
        p["map.rings"] = rings.toString()
        p["map.utmGrid"] = utmGrid.toString()
        p["map.wiki"] = wikiLayer.toString()
        p["map.peaks"] = peakFlags.toString()
        p["map.borders"] = borders.toString()
        p["map.borders.kinds"] = borderKinds.joinToString(",") { it.name }
        p["map.layers"] = LayerCodec.encode(layers)
        p["map.over"] = overMap.orEmpty()
        p["map.off"] = mapsOff.sorted().joinToString("\n")
        p["online.custom"] = LayerCodec.encodeCustom(customLayers)
        // «token» в имени — чтобы ключ не попал в отчёт об ошибке ([Diagnostics])
        p["online.wikimapia.token"] = wikimapiaKey
        p["online.offline"] = onlineOffline.toString()
        p["tracks.coloring"] = trackColoring.name
        p["points.ownMarks"] = ownMarks.joinToString(",") { it.name }
        p["points.tip"] = pointTip.toString()
        p["points.tipFields"] = pointTipFields.joinToString(",") { it.name }
        // слой мест — свой у профиля (map.*), как прочие слои; до 19.12.2026 был общим (poi.*)
        p["map.anyZoom"] = anyZoom.toString()
        p["highlight.recent"] = highlightRecent
        p["highlight.wikidata"] = highlightWikidata.toString()
        p["highlight.wikimapia"] = highlightWikimapia.toString()
        p["map.poi.layerOn"] = poiLayerOn.toString()
        p["map.poi.layer"] = poiLayer.joinToString(",") { it.name }
        ownPlaceSets?.let { p["places.sets"] = osmand.app.search.PlaceSets.encode(it) }
        p["shared.repos"] = osmand.app.places.SharedRepo.encode(sharedRepos)
        p["rec.minInterval"] = record.minIntervalSec.toString()
        p["rec.minDistance"] = record.minDistance.toString()
        p["rec.maxAccuracy"] = record.maxAccuracy.toString()
        p["rec.gapMinutes"] = record.gapMinutes.toString()
        p["rec.autoStart"] = recordAutoStart.toString()
        p["screen.hidden"] = hidden.joinToString(",") { it.name }
        p["map.terrain.relief"] = terrainRelief.toString()
        p["map.terrain.exaggeration"] = terrainExaggeration.toString()
        p["map.terrain.shadows"] = terrainShadows.toString()
        p["proxy"] = proxy
        styleValues.forEach { (k, v) -> p["style.$k"] = v }
        p["nav.orientation"] = mapOrientation.name
        p["nav.markerLow"] = markerLow.toString()
        p["nav.autoZoom"] = autoZoom.toString()
        p["nav.keepScreenOn"] = keepScreenOn.toString()
        p["location"] = location.encode()
        return p
    }

    /** Настройки текущего профиля (ключи файла). */
    fun profileValues(): Map<String, String> = flat().let { f -> f.stringPropertyNames().filter(::isProfileKey).associateWith { f.getProperty(it) } }

    /**
     * Перейти в профиль [to]: настройки текущего запоминаются, у нового — сохранённые или,
     * впервые, от текущего с умолчаниями профиля.
     */
    fun switchProfile(to: AppProfile): AppSettings {
        if (to == profile) return this
        val cur = profileValues()
        val stash = profileStash + (profile to cur)
        val target = stash[to] ?: (cur + profileDefaults(to))
        val f = flat()
        val p = Properties()
        f.stringPropertyNames().filter { !isProfileKey(it) }.forEach { p[it] = f.getProperty(it) }
        target.forEach { (k, v) -> p[k] = v }
        p["profile"] = to.name
        return fromProperties(p, this).copy(profileStash = stash)
    }

    fun save(file: File = defaultFile) {
        val f = flat()
        val p = Properties()
        for (k in f.stringPropertyNames()) {
            if (isProfileKey(k)) p["profile.${profile.name}.$k"] = f.getProperty(k) else p[k] = f.getProperty(k)
        }
        p["profile"] = profile.name
        for ((pr, m) in profileStash) if (pr != profile) m.forEach { (k, v) -> p["profile.${pr.name}.$k"] = v }
        file.parentFile.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { p.store(it, "Rumb") }
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        private fun ids(s: String?): Set<String> = s?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()

        /** «TIME:RIGHT,COORDS_CURSOR:TOP»; неизвестное и недопустимые панели пропускаются. */
        fun parseWidgets(v: String): List<WidgetSlot> = v.split(',').mapNotNull { item ->
            val (k, pn) = item.trim().split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val kind = WidgetKind.entries.firstOrNull { it.name == k } ?: return@mapNotNull null
            val panel = WidgetPanel.entries.firstOrNull { it.name == pn }?.takeIf { it in kind.panels } ?: kind.panels.first()
            WidgetSlot(kind, panel)
        }.distinctBy { it.kind }

        val defaultFile: File get() = File(AppPaths.configDir, "settings.properties")

        const val PANEL_WIDTH_DEFAULT = 420
        const val PANEL_WIDTH_MIN = 320
        const val PANEL_WIDTH_MAX = 960

        /** Ключи, свои у каждого профиля. */
        private val PROFILE_PREFIXES = listOf("theme", "units", "coordFormat", "map.", "style.", "widgets", "screen.", "nav.")
        fun isProfileKey(k: String) = PROFILE_PREFIXES.any { k == it || k.startsWith(it) }

        /** Умолчания профиля поверх настроек, от которых он создаётся. */
        fun profileDefaults(pr: AppProfile): Map<String, String> = when (pr) {
            AppProfile.BROWSE -> emptyMap()
            AppProfile.MOVING -> mapOf(
                "map.style" to MapStyles.ROAD,
                "map.dayNight" to DayNight.AUTO.name,
                "map.textScale" to "1.2",
                "nav.orientation" to MapOrientation.BEARING.name,
                "nav.markerLow" to "true",
                "nav.autoZoom" to "true",
                "nav.keepScreenOn" to "true",
                "screen.compass" to CompassMode.ALWAYS.name,
                "widgets" to "SPEED:RIGHT,ALTITUDE:RIGHT,TIME:RIGHT,BATTERY:RIGHT,GPS_INFO:LEFT,COORDS_MY:BOTTOM",
            )
        }

        fun load(file: File = defaultFile): AppSettings {
            val initialMaps = System.getProperty("osmand.initialMapsDir")?.let { File(it).absoluteFile.normalize() } ?: AppPaths.defaultMapsDir
            val def = AppSettings(mapsDir = initialMaps,
                storeDir = System.getProperty("osmand.storeDir")?.let(::File) ?: AppPaths.defaultStoreDir)
            if (!file.isFile) return def
            val raw = Properties()
            file.inputStream().use { input ->
                val read = Properties().apply { load(input) }
                // «CAR» → «MOVING» (профиль переименован 18.12.2026)
                for (k in read.stringPropertyNames()) raw[k.replace("profile.CAR.", "profile.MOVING.")] = read.getProperty(k)
            }
            val active = AppProfile.of(raw.getProperty("profile")) ?: AppProfile.BROWSE
            val stash = HashMap<AppProfile, Map<String, String>>()
            for (pr in AppProfile.entries) {
                val pre = "profile.${pr.name}."
                val m = raw.stringPropertyNames().filter { it.startsWith(pre) }.associate { it.removePrefix(pre) to raw.getProperty(it) }
                if (m.isNotEmpty()) stash[pr] = m
            }
            // файл до профилей (до 18.12.2026): плоские ключи — это «Обзор карты»
            if (stash.isEmpty()) stash[AppProfile.BROWSE] = raw.stringPropertyNames().filter(::isProfileKey).associateWith { raw.getProperty(it) }
            val p = Properties()
            raw.stringPropertyNames().filter { !isProfileKey(it) && !it.startsWith("profile.") }.forEach { p[it] = raw.getProperty(it) }
            (stash[active] ?: ((stash[AppProfile.BROWSE] ?: emptyMap()) + profileDefaults(active))).forEach { (k, v) -> p[k] = v }
            p["profile"] = active.name
            // в запасе — только неактивные профили: значения активного живут в самих полях
            return fromProperties(p, def).copy(profileStash = stash - active)
        }

        /** Настройки из плоских ключей (текущий профиль — без префикса); чего нет — из [def]. */
        fun fromProperties(p: Properties, def: AppSettings): AppSettings {
            val initialMaps = def.mapsDir
            val ownSets = p.getProperty("places.sets")?.let(osmand.app.search.PlaceSets::decode)
            val sets = ownSets ?: osmand.app.search.PoiPreset.entries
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
                labelsByCountry = b("map.labelsByCountry") ?: false,
                labelRules = decodeLabelRules(p.getProperty("map.labelRules")),
                uiScale = f("uiScale") ?: 0f,
                menuPinned = p.getProperty("ui.menuPinned") == "true",
                panelWidth = (p.getProperty("ui.panelWidth")?.toIntOrNull() ?: PANEL_WIDTH_DEFAULT).coerceIn(PANEL_WIDTH_MIN, PANEL_WIDTH_MAX),
                window = p.getProperty("window")?.let(WindowPlacement::decode),
                storeDir = p.getProperty("storeDir")?.let { File(it).absoluteFile.normalize() }
                    ?: System.getProperty("osmand.storeDir")?.let(::File) ?: AppPaths.defaultStoreDir,
                visibleTracks = ids(p.getProperty("places.visibleTracks")),
                hiddenGroups = ids(p.getProperty("places.hiddenGroups")),
                coordFormat = e("coordFormat", CoordFormat.entries.toTypedArray(), def.coordFormat),
                widgets = p.getProperty("widgets")?.let(::parseWidgets) ?: def.widgets,
                transparentWidgets = b("widgets.transparent") ?: false,
                compass = e("screen.compass", CompassMode.entries.toTypedArray(), def.compass),
                zoomButtons = b("screen.zoomButtons") ?: true,
                scaleBar = b("screen.scaleBar") ?: true,
                centerMark = b("screen.centerMark") ?: false,
                quickBar = p.getProperty("screen.quickBar")?.let { osmand.app.ui.QuickBarCodec.decode(it, sets) }
                    // прежние закреплённые переключатели — кнопками
                    ?: p.getProperty("screen.quickPinned")?.split(',')
                        ?.mapNotNull { n -> osmand.app.ui.QuickToggle.entries.firstOrNull { it.name == n.trim() } }?.distinct()
                        ?.map { osmand.app.ui.QuickButton(osmand.app.ui.QuickAction.Toggle(it)) }
                    ?: def.quickBar,
                downloadedRegions = b("map.downloadedRegions") ?: true,
                showPoints = b("map.points.show") ?: true,
                pointNames = b("map.points.names") ?: false,
                showTracks = b("map.points.tracks") ?: true,
                pointStatuses = p.getProperty("map.points.statuses")?.let { v ->
                    v.split(',').mapNotNull { n -> osmand.model.PointStatus.entries.firstOrNull { it.name == n.trim() } }.toSet()
                } ?: def.pointStatuses,
                pointSize = (p.getProperty("map.points.size")?.toIntOrNull() ?: 26).coerceIn(16, 48),
                pointsMinZoom = (p.getProperty("map.points.minZoom")?.toIntOrNull() ?: 0).coerceIn(0, 16),
                newPointStatus = e("points.newStatus", osmand.model.PointStatus.entries.toTypedArray(), osmand.model.PointStatus.PLANNED),
                visits = osmand.model.visits.VisitConfig(
                    smallRadius = d("visits.smallRadius") ?: 100.0,
                    normalRadius = d("visits.normalRadius") ?: 150.0,
                    areaRadius = d("visits.areaRadius") ?: 400.0,
                    stayVerifiedMin = p.getProperty("visits.stayVerifiedMin")?.toIntOrNull() ?: 20,
                    stayConfidentMin = p.getProperty("visits.stayConfidentMin")?.toIntOrNull() ?: 40,
                    closeFraction = d("visits.closeFraction") ?: 0.5,
                    promoteSeen = b("visits.promoteSeen") ?: true,
                    logOthers = b("visits.logOthers") ?: true,
                    verifyGroups = p.getProperty("visits.verifyGroups")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet(),
                ),
                routeProfile = p.getProperty("route.profile") ?: "car",
                routeParams = ids(p.getProperty("route.params")),
                autoSync = b("sync.auto") ?: true,
                githubClientId = p.getProperty("sync.githubClientId") ?: "",
                targets = p.getProperty("targets").orEmpty().split(';').mapNotNull { e ->
                    val v = e.split(',', limit = 3); if (v.size < 2) null else
                        TargetPoint(v[0].toDoubleOrNull() ?: return@mapNotNull null, v[1].toDoubleOrNull() ?: return@mapNotNull null, v.getOrElse(2) { "" })
                },
                avoidRoads = p.getProperty("route.avoid").orEmpty().split(';').mapNotNull { e ->
                    val v = e.split(',', limit = 4); if (v.size < 3) null else
                        AvoidRoad(v[0].toLongOrNull() ?: return@mapNotNull null, v[1].toDoubleOrNull() ?: return@mapNotNull null,
                            v[2].toDoubleOrNull() ?: return@mapNotNull null, v.getOrElse(3) { "" })
                },
                rings = p.getProperty("map.rings")?.toBoolean() ?: false,
                utmGrid = p.getProperty("map.utmGrid")?.toBoolean() ?: false,
                wikiLayer = p.getProperty("map.wiki")?.toBoolean() ?: false,
                peakFlags = p.getProperty("map.peaks")?.toBoolean() ?: false,
                borders = p.getProperty("map.borders")?.toBoolean() ?: false,
                borderKinds = p.getProperty("map.borders.kinds")?.split(',')
                    ?.mapNotNullTo(LinkedHashSet<osmand.bridge.search.BorderKind>()) { k -> osmand.bridge.search.BorderKind.entries.firstOrNull { it.name == k } }
                    ?.takeIf { it.isNotEmpty() } ?: def.borderKinds,
                layers = p.getProperty("map.layers")?.let(LayerCodec::decode) ?: LayerCodec.migrate(p::getProperty),
                overMap = p.getProperty("map.over")?.takeIf { it.isNotEmpty() },
                mapsOff = p.getProperty("map.off").orEmpty().split('\n').filter { it.isNotEmpty() }.toSet(),
                folderMaps = def.folderMaps,
                customLayers = LayerCodec.decodeCustom(p.getProperty("online.custom").orEmpty()),
                wikimapiaKey = p.getProperty("online.wikimapia.token").orEmpty(),
                onlineOffline = p.getProperty("online.offline")?.toBoolean() ?: false,
                trackColoring = TrackColoring.entries.firstOrNull { it.name == p.getProperty("tracks.coloring") } ?: TrackColoring.NONE,
                ownMarks = p.getProperty("points.ownMarks")?.let { v -> v.split(',').mapNotNull { n -> OwnMark.entries.firstOrNull { it.name == n } }.toSet() }
                    ?: OwnMark.DEFAULT,
                pointTip = b("points.tip") ?: true,
                pointTipFields = p.getProperty("points.tipFields")?.let { v -> v.split(',').mapNotNull { n -> PointTipField.entries.firstOrNull { it.name == n } }.toSet() }
                    ?: PointTipField.DEFAULT,
                // до 0.3.1 той же кнопкой включались только выбранные наборы (map.poi.layerOn)
                anyZoom = (p.getProperty("map.anyZoom") ?: p.getProperty("map.poi.layerOn") ?: p.getProperty("poi.layerOn"))?.toBoolean() ?: false,
                highlightRecent = p.getProperty("highlight.recent").orEmpty(),
                highlightWikidata = p.getProperty("highlight.wikidata")?.toBoolean() ?: false,
                highlightWikimapia = p.getProperty("highlight.wikimapia")?.toBoolean() ?: false,
                poiLayerOn = p.getProperty("map.anyZoom") != null && p.getProperty("map.poi.layerOn")?.toBoolean() ?: false,
                poiLayer = (p.getProperty("map.poi.layer") ?: p.getProperty("poi.layer"))?.let { v -> v.split(',').mapNotNull { n -> sets.firstOrNull { it.name == n } }.toSet() }
                    ?: osmand.app.search.PoiPreset.DEFAULT.mapNotNull { d -> sets.firstOrNull { it.name == d.name } }.toSet(),
                ownPlaceSets = ownSets,
                sharedRepos = osmand.app.places.SharedRepo.decode(p.getProperty("shared.repos")),
                record = osmand.model.record.RecordConfig(
                    minIntervalSec = (p.getProperty("rec.minInterval")?.toIntOrNull() ?: 2).coerceIn(1, 60),
                    minDistance = (d("rec.minDistance") ?: 5.0).coerceIn(0.0, 100.0),
                    maxAccuracy = (d("rec.maxAccuracy") ?: 50.0).coerceIn(0.0, 500.0),
                    gapMinutes = (p.getProperty("rec.gapMinutes")?.toIntOrNull() ?: 6).coerceIn(1, 120),
                ),
                recordAutoStart = b("rec.autoStart") ?: false,
                hidden = (p.getProperty("screen.hidden") ?: "").split(',')
                    .mapNotNull { n -> ScreenElement.entries.firstOrNull { it.name == n.trim() } }.toSet(),
                proxy = p.getProperty("proxy") ?: "",
                terrainRelief = b("map.terrain.relief") ?: true,
                terrainExaggeration = (f("map.terrain.exaggeration") ?: 1f).coerceIn(0.5f, 5f),
                terrainShadows = b("map.terrain.shadows") ?: true,
                profile = AppProfile.of(p.getProperty("profile")) ?: AppProfile.BROWSE,
                profileStash = def.profileStash,
                mapOrientation = e("nav.orientation", MapOrientation.entries.toTypedArray(), MapOrientation.NORTH),
                markerLow = b("nav.markerLow") ?: false,
                autoZoom = b("nav.autoZoom") ?: false,
                keepScreenOn = b("nav.keepScreenOn") ?: false,
                location = osmand.app.location.LocationConfig.decode(p.getProperty("location")),
            ).let { if (p.getProperty("map.over") == null) it.splitOldMaps() else it }
        }
    }
}

/** «georgia_asia=en,1,0;russia=ru,0,0» — страна = язык, транслит, местные названия. */
fun encodeLabelRules(m: Map<String, MapLabels>) = m.entries.joinToString(";") { (k, l) ->
    "$k=${l.locale},${if (l.transliterate) 1 else 0},${if (l.showLocal) 1 else 0}"
}

fun decodeLabelRules(s: String?): Map<String, MapLabels> = s.orEmpty().split(';').mapNotNull { e ->
    val k = e.substringBefore('=', "").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
    val v = e.substringAfter('=').split(',')
    k to MapLabels(v.getOrElse(0) { "" }, v.getOrNull(1) == "1", v.getOrNull(2) == "1")
}.toMap(LinkedHashMap())

/** Подписи для места: правило страны (или её части) из [regionChain] — от мелкого к крупному. */
fun AppSettings.labelsFor(regionChain: List<String>): MapLabels =
    if (!labelsByCountry) labels else regionChain.firstNotNullOfOrNull { labelRules[it] } ?: labels

/** Отметить треки «глазом» — и включить сам слой, иначе отмеченное не появилось бы. */
fun AppSettings.withTracksShown(ids: Collection<String>) = copy(visibleTracks = visibleTracks + ids, showTracks = true)
fun AppSettings.withTracksShown(id: String) = withTracksShown(listOf(id))

/** То же для папок точек. */
fun AppSettings.withFoldersShown(ids: Collection<String>) = copy(hiddenGroups = hiddenGroups - ids.toSet(), showPoints = true)

/** Параметры маршрута профиля [profile]. */
fun AppSettings.routeParamsFor(profile: String): Set<String> =
    routeParams.filter { it.startsWith("$profile:") }.map { it.substringAfter(':') }.toSet()

fun AppSettings.withRouteParam(profile: String, id: String, on: Boolean) =
    copy(routeParams = if (on) routeParams + "$profile:$id" else routeParams - "$profile:$id")

/** Рельеф для ядра по настройкам профиля; палитры — из ресурсов ([Palettes]). */
fun AppSettings.terrain() = osmand.bridge.Terrain(
    relief = terrainRelief, exaggeration = terrainExaggeration, shadows = terrainShadows,
    paletteDir = Palettes.dir,
)

/** Палитры рельефа OsmAnd (resources/palettes) — файлами в кэше: ядру нужны пути. */
object Palettes {
    private val NAMES = listOf("hillshade_main_default", "hillshade_color_default", "slope_default", "height_altitude_default")
    val dir: File? by lazy {
        runCatching {
            val d = File(AppPaths.cacheDir, "palettes").apply { mkdirs() }
            for (n in NAMES) {
                val bytes = Palettes::class.java.getResourceAsStream("/palettes/$n.txt")!!.use { it.readBytes() }
                val f = File(d, "$n.txt")
                if (!f.isFile || !f.readBytes().contentEquals(bytes)) f.writeBytes(bytes)
            }
            d
        }.onFailure { osmand.model.log.Log.w("maps", "палитры рельефа: $it") }.getOrNull()
    }
}

/** Вид карты для ядра по настройкам; [night] — уже решённый ночной режим. */
fun AppSettings.mapLook(styles: MapStyles?, night: Boolean): MapLook {
    val id = mapStyle.takeIf { id -> styles?.styles?.any { it.id == id } == true } ?: MapStyles.DEFAULT
    // горизонтали по умолчанию — с масштаба 13 (как в OsmAnd); видны, если есть файлы изолиний
    var values = if (styleValues["contourLines"].isNullOrEmpty()) styleValues + ("contourLines" to osmand.app.ui.CONTOURS_DEFAULT) else styleValues
    // «Значки карты» выключены — места скачанных карт не видны совсем: ни значков, ни их подписей
    if (values["hideIcons"] == "true") values = values + ("hidePOILabels" to "true")
    var settings = styles?.let { styleSettingsFor(it.definition(id), values, night) }
        ?: if (night) mapOf("nightMode" to "true") else emptyMap()
    // «Трасса» — отрисовка как в профиле «Автомобиль» OsmAnd (дороги ярче, мелочь прячется)
    if (id == MapStyles.ROAD) settings = settings + mapOf("appMode" to "car", "baseAppMode" to "car")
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

/** Прокси для загрузок: «хост:порт» → системные свойства Java (их читает ProxySelector.getDefault()). */
object AppProxy {
    fun parse(v: String): Pair<String, Int>? {
        val t = v.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val i = t.lastIndexOf(':')
        if (i <= 0) return null
        val port = t.substring(i + 1).toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return t.substring(0, i) to port
    }

    fun apply(v: String) {
        val hp = parse(v)
        for (scheme in listOf("http", "https")) {
            if (hp == null) {
                System.clearProperty("$scheme.proxyHost"); System.clearProperty("$scheme.proxyPort")
            } else {
                System.setProperty("$scheme.proxyHost", hp.first); System.setProperty("$scheme.proxyPort", hp.second.toString())
            }
        }
    }
}

/** Способы выделить свои точки среди мест карты; включаются независимо. */
enum class OwnMark(val titleKey: String, val descrKey: String) {
    /** Места слоя «на любом масштабе» — белые с цветным символом, чуть меньше. */
    INVERT_POI("app_mark_invert", "app_mark_invert_descr"),
    /** Свои точки — с толстой белой обводкой и тенью; места слоя — плоские. */
    BOLD_OWN("app_mark_bold", "app_mark_bold_descr"),
    /** Свои точки — булавкой. */
    PIN_OWN("app_mark_pin", "app_mark_pin_descr"),
    /** Не показывать место слоя, если рядом (30 м) своя точка. */
    HIDE_DUPES("app_mark_dupes", "app_mark_dupes_descr");

    companion object {
        val DEFAULT = setOf(INVERT_POI, BOLD_OWN, HIDE_DUPES)
    }
}

/** Что показывать в подсказке над своей точкой (порядок в подсказке — порядок здесь). */
enum class PointTipField(val titleKey: String) {
    PHOTO("app_tip_photo"),
    NAME("app_tip_name"),
    STATUS("app_tip_status"),
    GROUP("app_tip_group"),
    YEAR("app_tip_year"),
    COORDS("app_tip_coords"),
    ELEVATION("app_tip_ele"),
    ADDRESS("app_tip_address"),
    DESCRIPTION("app_tip_descr"),
    TAGS("app_tip_tags"),
    LAST_LOG("app_tip_log");

    companion object {
        val DEFAULT = setOf(PHOTO, NAME, STATUS, YEAR)
    }
}

/** Раскраска трека на карте. */
enum class TrackColoring(val key: String) { NONE("app_color_none"), ELEVATION("app_color_ele"), SLOPE("app_color_slope"), SPEED("app_color_speed") }

/** Цель на карте. */
data class TargetPoint(val lat: Double, val lon: Double, val name: String)

/** Дорога, которую объезжаем: id в картах, точка, где её выбрали, название. */
data class AvoidRoad(val id: Long, val lat: Double, val lon: Double, val name: String)
