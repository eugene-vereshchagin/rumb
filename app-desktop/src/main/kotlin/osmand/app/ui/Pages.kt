package osmand.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

/** Разделы главного меню — по тому, зачем пришли; без названия — раздел без заголовка. */
enum class MenuSection(val titleKey: String?) { TOP(null), MAP("app_menu_map"), ROUTES("app_menu_routes"), DATA("app_my_data"), SETTINGS("shared_string_settings"), HELP(null) }

/**
 * Пункты главного меню в порядке показа — единственный их список: по нему рисуется меню и ищет поиск в нём.
 * [page] — страница, которую открывает пункт (у «Моих мест» — ещё и вкладка [placesTab]); без страницы — действие.
 * [hintKey] — что внутри, [keys] — горячая клавиша.
 */
enum class MenuEntry(val section: MenuSection, val icon: ImageVector, val titleKey: String, val hintKey: String? = null, val page: Panel? = null,
                     val placesTab: Int? = null, val keys: String? = null) {
    SEARCH(MenuSection.TOP, Icons.Filled.Search, "app_menu_search", page = Panel.SEARCH, keys = "Ctrl+F"),
    LAYERS(MenuSection.MAP, Icons.Filled.Layers, "app_layers", "app_menu_layers_hint", Panel.LAYERS),
    CONFIGURE_MAP(MenuSection.MAP, Icons.Filled.Palette, "app_cfg_map", "app_menu_cfg_map_hint", Panel.CONFIGURE_MAP),
    HIGHLIGHT(MenuSection.MAP, Icons.Filled.Highlight, "app_highlight", "app_menu_highlight_hint", Panel.HIGHLIGHT),
    MAPS(MenuSection.MAP, Icons.Filled.Map, "app_regions", "app_menu_maps_hint", Panel.MAPS),
    OFFLINE(MenuSection.MAP, Icons.Filled.PhoneAndroid, "app_offline", "app_menu_offline_hint", Panel.OFFLINE),
    ROUTE(MenuSection.ROUTES, Icons.Filled.Directions, "app_route", "app_menu_route_hint", Panel.ROUTE),
    MEASURE(MenuSection.ROUTES, Icons.Filled.Straighten, "app_measure", keys = "Ctrl+M"),
    RECORD(MenuSection.ROUTES, Icons.Filled.FiberManualRecord, "record_plugin_name", "app_menu_record_hint", Panel.RECORD),
    POINTS(MenuSection.DATA, Icons.Filled.Place, "shared_string_gpx_points", "app_menu_points_hint", Panel.MY_PLACES, placesTab = 0),
    TRACKS(MenuSection.DATA, Icons.Filled.Timeline, "shared_string_tracks", "app_menu_tracks_hint", Panel.MY_PLACES, placesTab = 1),
    VISITS(MenuSection.DATA, Icons.Filled.EventAvailable, "app_cleanup", "app_menu_cleanup_hint", Panel.VISITS),
    SHARED(MenuSection.DATA, Icons.Filled.Groups, "app_shared", "app_menu_shared_hint", Panel.SHARED),
    OSM_NOTES(MenuSection.DATA, Icons.Filled.EditNote, "app_osm_notes", "app_menu_notes_hint", Panel.OSM_NOTES),
    IMPORT(MenuSection.DATA, Icons.Filled.FileDownload, "shared_string_import", "app_menu_import_hint", Panel.IMPORT),
    SYNC(MenuSection.DATA, Icons.Filled.Sync, "app_sync", "app_menu_sync_hint", Panel.SYNC),
    POINTS_SETTINGS(MenuSection.SETTINGS, Icons.Filled.Tune, "app_cfg_points", "app_menu_cfg_points_hint", Panel.POINTS_SETTINGS),
    LOCATION(MenuSection.SETTINGS, Icons.Filled.MyLocation, "app_cfg_location", "app_menu_cfg_location_hint", Panel.LOCATION),
    CONFIGURE_SCREEN(MenuSection.SETTINGS, Icons.Filled.Dashboard, "app_cfg_screen", "app_menu_cfg_screen_hint", Panel.CONFIGURE_SCREEN),
    SETTINGS(MenuSection.SETTINGS, Icons.Filled.Settings, "app_cfg_app", "app_menu_cfg_app_hint", Panel.SETTINGS),
    REPORT(MenuSection.HELP, Icons.Filled.BugReport, "app_report_title"),
    ABOUT(MenuSection.HELP, Icons.Filled.Info, "shared_string_about", "app_menu_about_hint", Panel.ABOUT),
}

/**
 * Строки настроек на страницах: страница берёт название отсюда, и по этому же списку ищет поиск в меню.
 * Переключатели [QuickToggle], кнопки экрана, слои и настройки стиля перечислены у себя.
 */
enum class PageRow(val page: Panel, val key: String) {
    SECOND_MAP(Panel.LAYERS, "app_layers_second"), PLACES_ANY_ZOOM(Panel.LAYERS, "app_poi_layer_title"),
    ONLINE_OFFLINE(Panel.LAYERS, "app_online_offline"), CONTOURS_FROM(Panel.LAYERS, "app_contours_from"), EXAGGERATION(Panel.HIGHLIGHT, "app_mountain_height"),
    RELIEF_SHADOWS(Panel.LAYERS, "cast_shadows"),
    MAP_LANGUAGE(Panel.CONFIGURE_MAP, "map_locale"), LOCAL_NAMES(Panel.CONFIGURE_MAP, "show_local_names"),
    LABELS_BY_COUNTRY(Panel.CONFIGURE_MAP, "app_labels_by_country"), LOOK(Panel.CONFIGURE_MAP, "app_quick_look"),
    MAP_STYLE(Panel.CONFIGURE_MAP, "map_widget_renderer"), DAY_NIGHT(Panel.CONFIGURE_MAP, "daynight"), MAGNIFIER(Panel.CONFIGURE_MAP, "map_magnifier"),
    TEXT_SIZE(Panel.CONFIGURE_MAP, "text_size"),
    POINT_SIZE(Panel.POINTS_SETTINGS, "app_point_size"), POINTS_FROM(Panel.POINTS_SETTINGS, "app_points_min_zoom"),
    OWN_MARKS(Panel.POINTS_SETTINGS, "app_own_marks"), POINT_TIP(Panel.POINTS_SETTINGS, "app_tip_title"), POINT_TIP_ON(Panel.POINTS_SETTINGS, "app_tip_on"),
    NEW_POINT_STATUS(Panel.POINTS_SETTINGS, "app_new_point_status"),
    LOCATION_SOURCE(Panel.LOCATION, "location_source"), SIM_TRACK(Panel.LOCATION, "app_location_sim_track"),
    SIM_SPEED(Panel.LOCATION, "app_location_sim_speed"), ROTATE_MAP(Panel.LOCATION, "rotate_map_to"), MARKER_POSITION(Panel.LOCATION, "app_marker_position"),
    AUTO_ZOOM(Panel.LOCATION, "auto_zoom_map"), KEEP_SCREEN_ON(Panel.LOCATION, "keep_screen_on"),
    WIDGETS(Panel.CONFIGURE_SCREEN, "shared_string_widgets"), TRANSPARENT_WIDGETS(Panel.CONFIGURE_SCREEN, "map_widget_transparent"),
    QUICK_BAR(Panel.CONFIGURE_SCREEN, "app_qb_title"), COMPASS(Panel.CONFIGURE_SCREEN, "map_widget_compass"),
    ZOOM_BUTTONS(Panel.CONFIGURE_SCREEN, "show_zoom_buttons_navigation"), SCALE_BAR(Panel.CONFIGURE_SCREEN, "app_scale_bar"),
    LANGUAGE(Panel.SETTINGS, "preferred_locale"), UI_SCALE(Panel.SETTINGS, "app_ui_scale"), THEME(Panel.SETTINGS, "daynight_mode_app_theme"),
    COORDINATES(Panel.SETTINGS, "coordinates_format"), UNITS(Panel.SETTINGS, "unit_of_length"), PROXY(Panel.SETTINGS, "proxy_pref_title"),
    FPS(Panel.SETTINGS, "app_fps_counter"),
}
