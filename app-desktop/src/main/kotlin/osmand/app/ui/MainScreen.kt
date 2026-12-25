package osmand.app.ui

import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlinx.coroutines.flow.debounce

import kotlinx.coroutines.Dispatchers

import kotlinx.coroutines.withContext
import osmand.app.layerOn
import osmand.app.i18n.LocalStrings

import androidx.compose.material.icons.filled.Close

import androidx.compose.material.icons.filled.CropFree

import androidx.compose.ui.geometry.Offset

import androidx.compose.foundation.gestures.detectDragGestures

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.LocationDisabled
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import osmand.model.withStatus
import osmand.app.AppSettings
import osmand.app.MapController
import osmand.app.MapsManager
import osmand.app.toggleMap
import osmand.app.places.PlacesController
import osmand.app.i18n.tr
import osmand.bridge.style.MapStyles
import kotlin.math.abs

/**
 * Боковые панели; [titleKey] — заголовок;
 * [perProfile] — настройки свои у профиля (в заголовке — имя профиля).
 */
enum class Panel(val titleKey: String, val perProfile: Boolean = false) {
    SEARCH("shared_string_search"),
    ROUTE("app_route"),
    MY_PLACES("app_points_tracks"),
    /** «Разбор данных»: «Был тут», дубли и прочие разборы (бывшее «Был тут?»). */
    VISITS("app_cleanup"),
    SHARED("app_shared"),
    OSM_NOTES("app_osm_notes"),
    MAPS("app_regions"),
    LAYERS("app_layers", perProfile = true),
    HIGHLIGHT("app_highlight"),
    OFFLINE("app_offline"),
    CONFIGURE_MAP("app_cfg_map_title", perProfile = true),
    CONFIGURE_SCREEN("app_cfg_screen_title", perProfile = true),
    POINTS_SETTINGS("app_cfg_points_title"),
    SYNC("app_sync"),
    LOCATION("app_cfg_location"),
    SETTINGS("app_cfg_app_title"),
}

/** Состояние экрана, которое нужно и окну (горячие клавиши). */
/** Тащим мышью выбранную свою точку, а не точку маршрута. */
private const val GRAB_POINT = -2

class ScreenState {
    var panel by mutableStateOf<Panel?>(null)
    /** Главное меню открыто (колонка у левого края; закреплённое — всегда). */
    var menuOpen by mutableStateOf(false)
    val places = PlacesSelection()
    val search = SearchSelection()
    val visits = VisitsSelection()
    val cleanup = CleanupSelection()
    /** Фото, брошенные на карту, — ждут разбора. */
    val photoDrop = PhotoDropState()
    /** Карта ведётся за своим местом (до первого сдвига мышью). */
    var following by mutableStateOf(false)
    var importOpen by mutableStateOf(false)
    /** Линейка (измерение расстояния). */
    val measure = MeasureState()
    /** Перенос своей точки: крестик в центре, «Применить». */
    val pointMove = PointMoveState()
    val route = RoutePlanState()
    /** Скачивание карты для телефона. */
    val offline = OfflineState()
    /** Подсветка мест выбранных типов. */
    val highlight = HighlightState()
    /** Панель быстрых кнопок открыта. */
    var quickOpen by mutableStateOf(false)
    /** Окно записи трека открыто. */
    var recordOpen by mutableStateOf(false)
    /** Выделение области на карте для скачивания. */
    var areaSelect by mutableStateOf(false)
    /** Короткое уведомление внизу экрана (само исчезает). */
    var notice by mutableStateOf<String?>(null)

    fun cancelPointMove() { val back = pointMove.finish(); if (panel == null) panel = back }

    /** Поставить переносимую точку под крестик (центр карты) и сохранить. */
    fun applyPointMove(controller: PlacesController, map: MapController) {
        val id = pointMove.point?.id ?: return
        val cam = map.camera.value
        // точку могли изменить или удалить, пока её двигали (синхронизация) — берём нынешнюю
        val now = controller.data.value.points.firstOrNull { it.id == id }
        now?.let { PointMoveState.movedTo(it, cam.lat, cam.lon) }?.let { p ->
            controller.savePoint(p, "Точка «${p.name}»: перемещена на %.0f м".format(java.util.Locale.ROOT, distanceMeters(now.lat to now.lon, p.lat to p.lon)))
        }
        cancelPointMove()
    }
}

@Composable
fun MainScreen(
    map: MapController,
    maps: MapsManager,
    settings: MutableStateFlow<AppSettings>,
    screen: ScreenState,
    startError: String?,
    styles: MapStyles?,
    night: Boolean,
    places: PlacesController,
    search: osmand.app.search.SearchService,
    location: osmand.app.location.LocationService,
    elevation: osmand.app.ElevationService,
    routes: osmand.app.route.RouteService,
    record: osmand.app.record.RecordService,
) {
    val s by settings.collectAsState()
    val recState by record.state.collectAsState()
    val loc by location.state.collectAsState()
    val camera by map.camera.collectAsState()
    val stats by map.stats.collectAsState()
    val metersPerPixel by map.metersPerPixel.collectAsState()
    val coreError by map.error.collectAsState()
    val installed by maps.installed.collectAsState()
    val active by maps.active.collectAsState()
    val placesData by places.data.collectAsState()
    val visitsState by places.visits.collectAsState()
    val syncState by places.sync.collectAsState()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val uiScope = androidx.compose.runtime.rememberCoroutineScope()
    if (screen.importOpen) ImportDialog(places, onClose = { screen.importOpen = false })
    if (screen.photoDrop.photos.isNotEmpty()) {
        PhotoDropDialog(places, placesData, s, screen.photoDrop, s.newPointStatus, screen.places.lastGroupId) { id ->
            screen.places.draft = null; screen.places.trackId = null; screen.places.pointId = id; screen.panel = Panel.MY_PLACES
        }
    }
    // ширина слева одна — у меню и у всех его панелей; при перетаскивании — своя, в настройки — по отпусканию
    var dragWidth by remember { mutableStateOf<Float?>(null) }
    val windowWidth = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() }
    val panelWidth = sideWidth(dragWidth ?: s.panelWidth.toFloat(), windowWidth.value, both = screen.menuOpen && s.menuPinned && screen.panel != null).dp
    fun resizeSide(dx: Float) {
        dragWidth = ((dragWidth ?: panelWidth.value) + dx).coerceIn(AppSettings.PANEL_WIDTH_MIN.toFloat(), AppSettings.PANEL_WIDTH_MAX.toFloat())
    }
    fun resizeSideEnd(reset: Boolean) {
        val w = if (reset) AppSettings.PANEL_WIDTH_DEFAULT else dragWidth?.toInt()
        if (w != null) settings.value = settings.value.copy(panelWidth = w)
        dragWidth = null
    }
    map.leftInsetPx = if (screen.panel != null) with(density) { panelWidth.toPx() } else 0f
    // закреплённое меню открыто всегда
    LaunchedEffect(s.menuPinned) { if (s.menuPinned) screen.menuOpen = true }
    fun closeMenu() { if (!s.menuPinned) screen.menuOpen = false }
    val wantWm = s.wikimapiaKey.isNotEmpty() && s.layerOn("wikimapia")
    val wantTip = s.pointTip && s.showPoints && s.pointTipFields.isNotEmpty()
    val scope = rememberCoroutineScope()
    val noRoadText = LocalStrings.current("app_avoid_none")
    val noteQueuedText = LocalStrings.current("app_osm_note_queued")
    val photoAddTitle = LocalStrings.current("app_photo_add")
    val photoErrorText = LocalStrings.current("app_photo_error")
    val strings = LocalStrings.current
    /** Меню своей точки: шапка — имя, «статус · папка», описание. */
    fun pointPick(pos: androidx.compose.ui.geometry.Offset, p: osmand.model.Point) = MapPick(pos, p.lat, p.lon,
        p.name.ifBlank { strings("app_no_name") },
        listOfNotNull(
            "type" to listOfNotNull(strings.statusName(p.status), placesData.group(p)?.leaf).joinToString(" · "),
            p.description?.trim()?.takeIf { it.isNotEmpty() }?.let { "description" to it.lines().take(3).joinToString(" ").take(200) },
        ), point = p)
    fun openPointCard(p: osmand.model.Point) {
        screen.places.trackId = null; screen.places.draft = null
        screen.places.pointId = p.id
        screen.panel = Panel.MY_PLACES
    }
    fun movePoint(p: osmand.model.Point) {
        screen.following = false
        screen.measure.close()
        screen.pointMove.start(p, screen.panel)
        screen.panel = null
    }
    /** Маршрут сюда: конец маршрута — это место. */
    fun routeTo(at: Pair<Double, Double>) {
        val r = screen.route
        r.points = if (r.points.size >= 2) r.points.dropLast(1) + at else r.points + at
        screen.panel = Panel.ROUTE
    }
    fun addTarget(lat: Double, lon: Double, name: String) {
        settings.value = settings.value.copy(targets = (settings.value.targets + osmand.app.TargetPoint(lat, lon, name)).takeLast(5))
    }
    val poiEditHeader = LocalStrings.current("app_osm_poi_edit_header")
    // заметки OSM (очередь без сети)
    val osmNotes = remember { osmand.app.osm.OsmNotes(java.io.File(osmand.app.AppPaths.dataDir, "osm-notes.tsv")) }
    val osmNotesList by osmNotes.notes.collectAsState()
    var noteDraft by remember { mutableStateOf<Triple<Double, Double, String>?>(null) }
    // линии объезжаемых дорог (известны для выбранных в этом запуске; прочие — только значок)
    val avoidLines = remember { androidx.compose.runtime.mutableStateMapOf<Long, osmand.bridge.route.RoadRef>() }
    var about by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<MapPick?>(null) }
    // своя точка, которую удаляют из меню на карте (ждёт подтверждения)
    var deletePoint by remember { mutableStateOf<osmand.model.Point?>(null) }
    var wikiShown by remember { mutableStateOf<osmand.bridge.search.WikiHit?>(null) }
    // место Викимапии: под мышью и открытое щелчком (вместе с точкой щелчка)
    var wmHover by remember { mutableStateOf<osmand.app.search.WmPlace?>(null) }
    var wmShown by remember { mutableStateOf<Triple<osmand.app.search.WmPlace, Double, Double>?>(null) }
    var grabIndex by remember { mutableStateOf(-1) }
    var cursor by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var hoverPos by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    var hoverBusy by remember { mutableStateOf(false) }
    // подсказка над своей точкой: какая точка под мышью и где мышь; показ — после короткой задержки
    var tipId by remember { mutableStateOf<String?>(null) }
    var tipAt by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var tipShown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tipId) { tipShown = null; if (tipId != null) { kotlinx.coroutines.delay(300); tipShown = tipId } }

    fun open(p: Panel) {
        screen.panel = p
        closeMenu()
    }

    // Профиль: свои настройки карты и экрана; «Автомобиль» сразу ведёт карту за местом
    fun switchProfile(p: osmand.app.AppProfile) {
        settings.value = settings.value.switchProfile(p)
        screen.following = p == osmand.app.AppProfile.MOVING && settings.value.location.kind != osmand.app.location.LocationKind.OFF
    }

    // Главное меню — колонка у левого края: панели и карта сдвигаются, а не прячутся под него.
    // Закрыть: ✕, ≡, Esc; незакреплённое закрывается и после выбора пункта и щелчка по карте.
    Row(Modifier.fillMaxSize()) {
        AnimatedVisibility(screen.menuOpen, enter = androidx.compose.animation.expandHorizontally(), exit = androidx.compose.animation.shrinkHorizontally()) {
            Box(Modifier.width(panelWidth).fillMaxHeight()) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 2.dp) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(Modifier.padding(start = 28.dp, top = 12.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("app_name"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Hint(tr(if (s.menuPinned) "app_menu_unpin" else "app_menu_pin")) {
                        IconButton(onClick = { settings.value = settings.value.copy(menuPinned = !s.menuPinned) }) {
                            Icon(if (s.menuPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null,
                                tint = if (s.menuPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Hint(tr("app_menu_close") + " (Esc, F10)") {
                        IconButton(onClick = { screen.menuOpen = false; if (s.menuPinned) settings.value = settings.value.copy(menuPinned = false) }) {
                            Icon(Icons.Filled.Close, null)
                        }
                    }
                }
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                MenuItem(tr("shared_string_search"), Icons.Filled.Search, "Ctrl+F", selected = screen.panel == Panel.SEARCH) { open(Panel.SEARCH) }
                MenuSection(tr("app_my_data"))
                fun places(tab: Int) { screen.places.closeCard(); screen.places.tab = tab; screen.places.focus = null; screen.places.undo = null; open(Panel.MY_PLACES) }
                MenuItem(tr("shared_string_gpx_points"), Icons.Filled.Place, tr("app_menu_points_hint"), "${placesData.points.size}",
                    screen.panel == Panel.MY_PLACES && screen.places.tab == 0) { places(0) }
                MenuItem(tr("shared_string_tracks"), androidx.compose.material.icons.Icons.Filled.Timeline, tr("app_menu_tracks_hint"), "${placesData.tracks.size}",
                    screen.panel == Panel.MY_PLACES && screen.places.tab == 1) { places(1) }
                MenuItem(tr("app_cleanup"), Icons.Filled.EventAvailable, tr("app_menu_cleanup_hint"),
                    visitsState.suggestions.size.takeIf { visitsState.checked && it > 0 }?.toString(), screen.panel == Panel.VISITS) { open(Panel.VISITS) }
                MenuItem(tr("app_shared"), Icons.Filled.Groups, tr("app_menu_shared_hint"), s.sharedRepos.size.takeIf { it > 0 }?.toString(),
                    screen.panel == Panel.SHARED) { open(Panel.SHARED) }
                MenuItem(tr("app_osm_notes"), Icons.Filled.EditNote, tr("app_menu_notes_hint"), osmNotesList.count { it.sentId == null }.takeIf { it > 0 }?.toString(),
                    screen.panel == Panel.OSM_NOTES) { open(Panel.OSM_NOTES) }
                MenuItem(tr("app_import_osmand"), Icons.Filled.FileDownload, tr("app_menu_import_hint")) { closeMenu(); screen.importOpen = true }
                // не отправлено на сервер — число записей
                MenuItem(tr("app_sync"), Icons.Filled.Sync, tr("app_menu_sync_hint"), syncState.status?.takeIf { it.remote != null && it.ahead > 0 }?.let { "↑${it.ahead}" },
                    screen.panel == Panel.SYNC) { open(Panel.SYNC) }
                MenuSection(tr("app_menu_map"))
                val profile = tr(s.profile.titleKey)
                MenuItem(tr("app_layers"), Icons.Filled.Layers, tr("app_menu_layers_hint"), s.layers.count { it.on }.takeIf { it > 0 }?.toString(), screen.panel == Panel.LAYERS) { open(Panel.LAYERS) }
                MenuItem(tr("app_cfg_map"), Icons.Filled.Palette, tr("app_menu_cfg_map_hint") + " · " + profile, selected = screen.panel == Panel.CONFIGURE_MAP) { open(Panel.CONFIGURE_MAP) }
                MenuItem(tr("app_highlight"), Icons.Filled.Highlight, tr("app_menu_highlight_hint"), screen.highlight.types.size.takeIf { it > 0 }?.toString(), screen.panel == Panel.HIGHLIGHT) { open(Panel.HIGHLIGHT) }
                MenuItem(tr("app_route"), Icons.Filled.Directions, tr("app_menu_route_hint"), selected = screen.panel == Panel.ROUTE) { open(Panel.ROUTE) }
                MenuItem(tr("app_measure"), Icons.Filled.Straighten, "Ctrl+M", selected = screen.measure.active) { closeMenu(); screen.panel = null; screen.measure.toggle() }
                MenuItem(tr("app_regions"), Icons.Filled.Map, tr("app_menu_maps_hint"), "${installed.size}", screen.panel == Panel.MAPS) { open(Panel.MAPS) }
                MenuItem(tr("app_offline"), Icons.Filled.PhoneAndroid, tr("app_menu_offline_hint"), screen.offline.job?.let { "${screen.offline.progress * 100 / it.total.coerceAtLeast(1)} %" },
                    screen.panel == Panel.OFFLINE) { open(Panel.OFFLINE) }
                MenuSection(tr("shared_string_settings"))
                MenuItem(tr("app_cfg_points"), Icons.Filled.Tune, tr("app_menu_cfg_points_hint"), selected = screen.panel == Panel.POINTS_SETTINGS) { open(Panel.POINTS_SETTINGS) }
                MenuItem(tr("app_cfg_location"), Icons.Filled.MyLocation, tr("app_menu_cfg_location_hint") + " · " + profile, selected = screen.panel == Panel.LOCATION) { open(Panel.LOCATION) }
                MenuItem(tr("app_cfg_screen"), Icons.Filled.Dashboard, tr("app_menu_cfg_screen_hint") + " · " + profile, selected = screen.panel == Panel.CONFIGURE_SCREEN) { open(Panel.CONFIGURE_SCREEN) }
                MenuItem(tr("app_cfg_app"), Icons.Filled.Settings, tr("app_menu_cfg_app_hint"), selected = screen.panel == Panel.SETTINGS) { open(Panel.SETTINGS) }
                HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                MenuItem(tr("app_report_title"), Icons.Filled.BugReport) { report = true; closeMenu() }
                MenuItem(tr("shared_string_about"), Icons.Filled.Info) { about = true; closeMenu() }
            }
            }
            ResizeEdge(Modifier.align(Alignment.CenterEnd), ::resizeSide, ::resizeSideEnd)
            }
        }
        var mapOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        val dropTarget = remember {
            object : androidx.compose.ui.draganddrop.DragAndDropTarget {
                @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                    val e = event.nativeEvent as? java.awt.dnd.DropTargetDropEvent ?: return false
                    val files = droppedFiles(e.transferable)
                    if (files.isEmpty()) return false
                    // место на карте, куда бросили: AWT — в точках окна, карта — в пикселях от своего угла
                    val x = e.location.x * density.density - mapOrigin.x
                    val y = e.location.y * density.density - mapOrigin.y
                    map.locate(x, y) { ll, _ -> uiScope.launch { screen.photoDrop.accept(files, ll) } }
                    return true
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()
            .onGloballyPositioned { mapOrigin = it.positionInWindow() }
            .dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropTarget)) {
            val uiLangNow = LocalStrings.current.locale.language
            MapView(map, onUserMove = { screen.following = false; tipId = null }, onHover = { pos ->
                val wantCursor = s.widgets.any { it.kind == osmand.app.WidgetKind.COORDS_CURSOR }
                if (!wantCursor && !wantTip && !wantWm) return@MapView
                if (pos == null) { cursor = null; hoverPos = null; tipId = null; wmHover = null; return@MapView }
                // не больше одного запроса в ядро сразу: следующий — по ответу, с последним положением мыши
                hoverPos = pos
                if (!hoverBusy) {
                    hoverBusy = true
                    fun ask(p: androidx.compose.ui.geometry.Offset) {
                        fun done(ll: Pair<Double, Double>?, own: osmand.model.Point?) = uiScope.launch {
                            if (hoverPos != null) {
                                if (wantCursor) cursor = ll
                                tipId = own?.id
                                tipAt = p
                                wmHover = if (wantWm && own == null && ll != null) search.wikimapia.at(ll.first, ll.second, uiLangNow) else null
                            }
                            val next = hoverPos
                            if (next != null && next != p) ask(next) else hoverBusy = false
                        }
                        // своя точка под мышью — как при щелчке: по значкам ядра, иначе по расстоянию
                        if (wantTip) map.pick(p.x, p.y, (18.0 * density.density).toInt()) { ll, syms, upp ->
                            done(ll, syms.asSequence().filter { !it.mapObject }.firstNotNullOfOrNull { places.pointAt(it.lat, it.lon) }
                                ?: ll?.let { places.pick(it.first, it.second, upp, 18.0 * density.density) })
                        } else map.locate(p.x, p.y) { ll, _ -> done(ll, null) }
                    }
                    ask(pos)
                }
            }, onContextTap = { pos ->
                // в линейке правый щелчок убирает последнюю точку
                if (screen.measure.active) { screen.measure.undo(); return@MapView }
                if (screen.pointMove.active) return@MapView
                // в маршруте — точка «через» в ближайший участок
                if (screen.panel == Panel.ROUTE) {
                    map.locate(pos.x, pos.y) { ll, _ -> if (ll != null) uiScope.launch { screen.route.insertVia(ll) } }
                    return@MapView
                }
                // в контуре скачивания — убрать последнюю вершину
                if (screen.panel == Panel.OFFLINE && screen.offline.drawing) { screen.offline.outline = screen.offline.outline.dropLast(1); return@MapView }
                // своя точка под мышью — меню точки (как в OsmAnd), иначе меню места
                val radius = 18.0 * density.density
                map.pick(pos.x, pos.y, radius.toInt()) { ll, syms, upp ->
                    val own = syms.asSequence().filter { !it.mapObject }.firstNotNullOfOrNull { places.pointAt(it.lat, it.lon) }
                        ?: ll?.let { places.pick(it.first, it.second, upp, radius) }
                    val line = if (own == null && s.showTracks) ll?.let { places.pickTrack(it.first, it.second, upp, 9.0 * density.density) } else null
                    uiScope.launch {
                        pick = when {
                            own != null -> pointPick(pos, own)
                            ll != null -> MapPick(pos, ll.first, ll.second, track = line?.let { id -> placesData.tracks.firstOrNull { it.id == id } }?.let { it.id to it.name })
                            else -> null
                        }
                    }
                }
            }, onTap = { pos ->
                closeMenu()
                tipId = null
                // при переносе точки щелчок ставит это место под крестик
                if (screen.pointMove.active) {
                    map.locate(pos.x, pos.y) { ll, _ -> if (ll != null) map.showPoint(ll.first, ll.second, 0f) }
                    return@MapView
                }
                // в линейке щелчок ставит точку
                if (screen.measure.active) {
                    map.locate(pos.x, pos.y) { ll, _ -> if (ll != null) uiScope.launch { screen.measure.add(ll.first, ll.second) } }
                    return@MapView
                }
                // контур скачивания — вершины щелчками
                if (screen.panel == Panel.OFFLINE && screen.offline.drawing) {
                    map.locate(pos.x, pos.y) { ll, _ -> if (ll != null) uiScope.launch { screen.offline.outline += ll } }
                    return@MapView
                }
                // в маршруте щелчок ставит следующую точку
                if (screen.panel == Panel.ROUTE) {
                    map.locate(pos.x, pos.y) { ll, _ -> if (ll != null) uiScope.launch { screen.route.add(ll) } }
                    return@MapView
                }
                // Щелчок: своя точка — её карточка; значок карты (POI, вершина…) — его меню.
                // Что под мышью, спрашиваем у ядра по значкам на экране — верно и при наклоне.
                val radius = 18.0 * density.density
                map.pick(pos.x, pos.y, radius.toInt()) { ll, syms, upp ->
                    val own = syms.asSequence().filter { !it.mapObject }.firstNotNullOfOrNull { places.pointAt(it.lat, it.lon) }
                        ?: ll?.let { places.pick(it.first, it.second, upp, radius) }
                    // трек — если щёлкнули прямо по линии (ближе, чем значок карты)
                    val track = if (own == null && s.showTracks) ll?.let { places.pickTrack(it.first, it.second, upp, 9.0 * density.density) } else null
                    val lit = if (own == null && track == null) ll?.let { search.highlight.at(it.first, it.second, upp, radius) } else null
                    val layerPoi = if (own == null && track == null) ll?.let { lit?.hit ?: search.peaks.at(pos.x, pos.y) ?: search.poi.at(it.first, it.second, upp, radius) } else null
                    val wikiHit = if (own == null && track == null && layerPoi == null && s.wikiLayer) ll?.let { search.wiki.at(it.first, it.second, upp, radius) } else null
                    val poi = if (own == null && track == null && layerPoi == null && wikiHit == null) syms.firstOrNull { it.mapObject && (it.name != null || it.tags.isNotEmpty()) } else null
                    val wm = if (wantWm && poi == null) ll?.let { search.wikimapia.at(it.first, it.second, uiLangNow) } else null
                    uiScope.launch {
                        search.lines.clear()
                        wikiShown = null
                        wmShown = null
                        screen.highlight.card = null
                        when {
                            // своя точка — её карточка сбоку (данные и действия, как в OsmAnd); меню — на правой кнопке
                            own != null -> {
                                openPointCard(own)
                                // точка оказалась бы под панелью — подвинуть карту
                                val panelPx = with(density) { panelWidth.toPx() }
                                if (pos.x < panelPx + radius) { map.leftInsetPx = panelPx; map.showPoint(own.lat, own.lon, 0f) }
                            }
                            track != null -> {
                                screen.places.pointId = null
                                screen.places.draft = null
                                screen.places.trackId = track
                                screen.panel = Panel.MY_PLACES
                            }
                            wikiHit != null -> wikiShown = wikiHit
                            lit != null && (lit.wd != null || lit.wm != null) -> { screen.highlight.focus = lit; screen.highlight.card = lit }
                            layerPoi != null -> pick = MapPick(pos, layerPoi.lat, layerPoi.lon,
                                layerPoi.name.ifBlank { osmand.app.search.SearchService.poiName(uiLangNow, layerPoi.key) },
                                poiInfo(layerPoi.tags + listOfNotNull(layerPoi.category?.let { it to layerPoi.subtype }), uiLangNow))
                            // подпись реки, дороги, тропы на линии — выбрать саму линию (не нашлась — меню, как у значка)
                            poi != null && ll != null && isLineLabel(poi.tags) -> {
                                val menu = MapPick(pos, poi.lat, poi.lon, poi.name, poiInfo(poi.tags, uiLangNow))
                                search.lines.pick(osmand.bridge.MercatorMath.x31(ll.second), osmand.bridge.MercatorMath.y31(ll.first),
                                    upp * 14.0 * density.density, active.filter { it.kind == osmand.bridge.maps.MapKind.MAP }.map { it.file },
                                    hint = poi.tags.filterKeys { it in osmand.bridge.search.LinePicker.LINE_TAGS }, hintName = poi.name) { found ->
                                    if (!found) uiScope.launch { pick = menu }
                                }
                            }
                            poi != null -> pick = MapPick(pos, poi.lat, poi.lon, poi.name, poiInfo(poi.tags, uiLangNow))
                            wm != null && ll != null -> wmShown = Triple(wm, ll.first, ll.second)
                            // ничего своего и значков — может, река, дорога или тропа: подсветить целиком
                            ll != null -> search.lines.pick(osmand.bridge.MercatorMath.x31(ll.second), osmand.bridge.MercatorMath.y31(ll.first),
                                upp * 8.0 * density.density, active.filter { it.kind == osmand.bridge.maps.MapKind.MAP }.map { it.file })
                            else -> {}
                        }
                    }
                }
            }, onGrab = { pos ->
                // выбранную свою точку можно сдвинуть мышью (карточка открыта)
                map.grabScreen?.let { g ->
                    if (map.grabPoint != null && kotlin.math.hypot(g.first - pos.x, g.second - pos.y) <= 18 * density.density) { grabIndex = GRAB_POINT; return@MapView true }
                }
                // точку маршрута можно тащить мышью
                if (screen.route.points.isEmpty()) return@MapView false
                val r = 16 * density.density
                val hit = map.routeScreen.withIndex().filter { it.value != null }
                    .minByOrNull { (_, p) -> kotlin.math.hypot(p!!.first - pos.x, p.second - pos.y) }
                    ?.takeIf { (_, p) -> kotlin.math.hypot(p!!.first - pos.x, p.second - pos.y) <= r }
                if (hit != null) { grabIndex = hit.index; true } else false
            }, onGrabMove = { pos, done ->
                val i = grabIndex
                if (i == GRAB_POINT) {
                    map.locate(pos.x, pos.y) { ll, _ -> if (ll != null) uiScope.launch { screen.places.moved = ll } }
                    if (done) grabIndex = -1
                    return@MapView
                }
                map.locate(pos.x, pos.y) { ll, _ ->
                    if (ll != null) uiScope.launch {
                        if (i < 0 || i >= screen.route.points.size) return@launch
                        if (done) { screen.route.drag = null; screen.route.move(i, ll) } else screen.route.drag = i to ll
                    }
                }
                if (done) grabIndex = -1
            })

            if (wantTip && pick == null && grabIndex < 0) tipShown?.let { id -> placesData.points.firstOrNull { it.id == id } }?.let { p ->
                PointTip(p, placesData.group(p), tipAt, s, places, elevation)
            }
            if (wantWm && pick == null && grabIndex < 0 && tipId == null) wmHover?.let { NameTip(it.name, tipAt) }
            deletePoint?.let { p ->
                TrackPopup()
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { deletePoint = null },
                    title = { Text(strings("app_delete_point_title")) },
                    text = { Text(strings("app_delete_point_text", p.name)) },
                    confirmButton = { TextButton(onClick = {
                        if (screen.places.pointId == p.id) screen.places.pointId = null
                        places.savePoint(p.copy(deleted = true), "Точка «${p.name}»: удалена"); deletePoint = null
                    }) { Text(strings("shared_string_delete"), color = MaterialTheme.colorScheme.error) } },
                    dismissButton = { TextButton(onClick = { deletePoint = null }) { Text(strings("shared_string_cancel")) } },
                )
            }
            pick?.let { pk ->
                MapContextMenu(pk, s.coordFormat, s.units, elevation, onDismiss = { pick = null },
                    onHideCenter = if (s.centerMark) { { settings.value = settings.value.copy(centerMark = false) } } else null,
                    onRoute = { which ->
                        val p = pk.lat to pk.lon
                        val r = screen.route
                        when (which) {
                            0 -> r.points = if (r.points.size >= 2) listOf(p) + r.points.drop(1) else listOf(p) + r.points
                            1 -> routeTo(p)
                            else -> r.insertVia(p)
                        }
                        screen.panel = Panel.ROUTE
                    },
                    onTarget = { pk2 ->
                        val name = pk2.title ?: placesData.points.firstOrNull { kotlin.math.abs(it.lat - pk2.lat) < 1e-5 && kotlin.math.abs(it.lon - pk2.lon) < 1e-5 }?.name ?: ""
                        addTarget(pk2.lat, pk2.lon, name)
                    },
                    onNote = { pk4, poiEdit ->
                        noteDraft = Triple(pk4.lat, pk4.lon, if (poiEdit) poiEditNoteText(pk4.title, pk4.info, poiEditHeader) else "")
                    },
                    onAvoid = if (s.routeProfile == STRAIGHT) null else { pk3 ->
                        scope.launch {
                            val road = routes.roadAt(pk3.lat, pk3.lon, s.routeProfile)
                            if (road == null) { screen.notice = noRoadText }
                            else if (settings.value.avoidRoads.none { it.id == road.id }) {
                                settings.value = settings.value.copy(avoidRoads = settings.value.avoidRoads + osmand.app.AvoidRoad(road.id, road.lat, road.lon, road.name))
                                avoidLines[road.id] = road
                            }
                        }
                    },
                    onOpenMaps = { screen.panel = Panel.MAPS },
                    onTrack = { id -> screen.places.pointId = null; screen.places.draft = null; screen.places.trackId = id; screen.panel = Panel.MY_PLACES },
                    pointActions = PointMenuActions(
                        onEdit = { p -> openPointCard(p) },
                        onMove = ::movePoint,
                        onStatus = { p, st -> places.savePoint(p.withStatus(st), "Точка «${p.name}»: статус") },
                        onAddPhoto = { p ->
                            uiScope.launch {
                                val f = SystemDialogs.openFile(photoAddTitle, "*.jpg *.jpeg *.png *.JPG *.JPEG *.PNG *.webp") ?: return@launch
                                if (places.addPhoto(p.id, java.io.File(f)) != null) screen.notice = photoErrorText
                            }
                        },
                        onDelete = { p -> deletePoint = p },
                        data = placesData,
                    ),
                    onMeasure = { screen.measure.start(it.lat to it.lon) }, onAddPoint = {
                    screen.places.newPoint(it.lat, it.lon, it.title.orEmpty())
                    screen.panel = Panel.MY_PLACES
                })
            }

            // скачанные регионы (заливка на мелких масштабах)
            val regionsTree by maps.regions.collectAsState()
            val catalogNow by maps.catalogState.collectAsState()
            LaunchedEffect(s.downloadedRegions, installed, regionsTree, catalogNow) {
                map.setRegions(if (s.downloadedRegions) withContext(Dispatchers.Default) { maps.downloadedRegionPolygons() } else emptyList())
            }
            // каталог и регионы нужны и без панели «Загрузка регионов»
            LaunchedEffect(uiLangNow) { maps.loadRegions(uiLangNow) }
            LaunchedEffect(Unit) { maps.loadCatalog() }

            // маршрут на карте: участки, точки (перетаскиваемая — там, где мышь)
            RouteComputer(screen.route, routes, s, active)
            val rPlan = screen.route
            LaunchedEffect(rPlan.points, rPlan.legs, rPlan.drag, density.density) {
                val pts = rPlan.points.toMutableList()
                val drag = rPlan.drag
                val lines = ArrayList<Pair<DoubleArray, DoubleArray>>()
                val straight = ArrayList<Boolean>()
                if (drag != null && drag.first < pts.size) {
                    pts[drag.first] = drag.second
                    pts.zipWithNext().forEach { (a, b) -> lines += doubleArrayOf(a.first, b.first) to doubleArrayOf(a.second, b.second); straight += true }
                } else for (i in 0 until pts.size - 1) {
                    val leg = rPlan.legs.getOrNull(i)
                    if (leg != null) { lines += leg.lats to leg.lons; straight += leg.straight }
                    else { lines += doubleArrayOf(pts[i].first, pts[i + 1].first) to doubleArrayOf(pts[i].second, pts[i + 1].second); straight += true }
                }
                val sz = (18 * density.density).toInt()
                map.setRoute(lines, straight, ROUTE_COLOR, 6f * density.density, pts,
                    pts.indices.map { osmand.app.places.MarkerIcons.measureDot(sz, routePointColor(it, pts.size).toInt()) })
            }

            // линейка на карте
            val measurePts = screen.measure.points
            LaunchedEffect(measurePts, density.density) {
                map.setMeasure(measurePts ?: emptyList(), MEASURE_COLOR, 3.5f * density.density,
                    osmand.app.places.MarkerIcons.measureDot((15 * density.density).toInt(), MEASURE_COLOR))
            }

            // Левый верхний угол: меню
            Row(Modifier.align(Alignment.TopStart).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!screen.menuOpen && (s.shows(osmand.app.ScreenElement.MENU) || screen.panel != null)) Surface(shape = CircleShape, shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Hint(tr("app_menu") + " (F10)") {
                        IconButton(onClick = { screen.menuOpen = true }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Menu, tr("app_menu"))
                        }
                    }
                }
                // профиль — кнопка с его значком; выбор из списка
                if (screen.panel == null && s.shows(osmand.app.ScreenElement.PROFILE)) ProfileButton(s.profile, ::switchProfile)
                // поиск, как в OsmAnd, — отдельной кнопкой на карте (и Ctrl+F)
                if (screen.panel == null && s.shows(osmand.app.ScreenElement.SEARCH)) Surface(shape = CircleShape, shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Hint(tr("shared_string_search") + " (Ctrl+F)") {
                        IconButton(onClick = { screen.panel = Panel.SEARCH }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Search, tr("shared_string_search"))
                        }
                    }
                }
                // быстрые кнопки (Ctrl+L): что видно на карте, вид
                if (screen.panel == null && s.shows(osmand.app.ScreenElement.QUICK_BAR)) Box {
                    Surface(shape = CircleShape, shadowElevation = 3.dp,
                        color = if (screen.quickOpen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Hint(tr("app_quick") + " (Ctrl+L)") {
                            IconButton(onClick = { screen.quickOpen = !screen.quickOpen }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.Layers, tr("app_quick"))
                            }
                        }
                    }
                    if (screen.quickOpen) androidx.compose.ui.window.Popup(offset = androidx.compose.ui.unit.IntOffset(0, (56 * density.density).toInt()),
                        onDismissRequest = { screen.quickOpen = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
                        TrackPopup()
                        QuickPanel(s, onChange = { f -> settings.value = f(settings.value) },
                            onLanguage = { screen.quickOpen = false; screen.panel = Panel.CONFIGURE_MAP },
                            onLayers = { screen.quickOpen = false; screen.panel = Panel.LAYERS },
                            onConfigure = { screen.quickOpen = false; screen.panel = Panel.CONFIGURE_SCREEN })
                    }
                }
                // маршрут
                if (screen.panel == null && s.shows(osmand.app.ScreenElement.ROUTE)) Surface(shape = CircleShape, shadowElevation = 3.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Hint(tr("app_route")) {
                        IconButton(onClick = { screen.panel = Panel.ROUTE }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Directions, tr("app_route"))
                        }
                    }
                }
                // линейка (Ctrl+M)
                if (screen.panel == null && s.shows(osmand.app.ScreenElement.MEASURE)) Surface(shape = CircleShape, shadowElevation = 3.dp,
                    color = if (screen.measure.active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest) {
                    Hint(tr("app_measure") + " (Ctrl+M)") {
                        IconButton(onClick = screen.measure::toggle, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Straighten, tr("app_measure"))
                        }
                    }
                }
                    // запись трека: пока пишем — плашка со временем и длиной
                    if (screen.panel == null && (s.shows(osmand.app.ScreenElement.RECORD) || recState.active)) Box {
                    RecordButton(recState, s, screen.recordOpen) { screen.recordOpen = !screen.recordOpen }
                    if (screen.recordOpen) androidx.compose.ui.window.Popup(offset = androidx.compose.ui.unit.IntOffset(0, (56 * density.density).toInt()),
                        onDismissRequest = { screen.recordOpen = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
                        TrackPopup()
                        RecordPopup(recState, s, locationOn = s.location.kind != osmand.app.location.LocationKind.OFF && loc.fix != null,
                            onStart = { record.start() }, onPause = { record.pause() }, onResume = { record.resume() },
                            onStop = { save, name -> record.stop(save, name); screen.recordOpen = false },
                            onChange = { f -> settings.value = f(settings.value) },
                            onLocationSettings = { screen.recordOpen = false; open(Panel.LOCATION) })
                    }
                }
            }

            recState.savedName?.let { n ->
                RecordSavedBar(n, visitsState.suggestions.count { it.trackId == recState.savedId },
                    onShow = {
                        recState.savedId?.let { id ->
                            settings.value = settings.value.copy(visibleTracks = settings.value.visibleTracks + id)
                            screen.places.pointId = null
                            screen.places.trackId = id
                            screen.panel = Panel.MY_PLACES
                        }
                        record.dismissSaved()
                    },
                    onVisits = { screen.cleanup.tab = 0; screen.panel = Panel.VISITS; record.dismissSaved() },
                    onClose = { record.dismissSaved() },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = if (screen.panel != null) panelWidth else 0.dp).padding(bottom = 110.dp))
            }

            noteDraft?.let { (la, lo, txt) ->
                OsmNoteDialog(la, lo, txt, onSave = { text -> osmNotes.add(la, lo, text); noteDraft = null; screen.notice = noteQueuedText },
                    onDismiss = { noteDraft = null })
            }
            // объезжаемые дороги: красная пунктирная линия и знак «проезд закрыт»
            LaunchedEffect(s.avoidRoads, avoidLines.toMap()) {
                val dens = 24
                map.setLayer("avoid-roads", s.avoidRoads.mapNotNull { r -> avoidLines[r.id] }.mapIndexed { i, r ->
                    osmand.bridge.MapTrackLine(985000 + i, IntArray(r.lats.size) { osmand.bridge.MercatorMath.x31(r.lons[it]) },
                        IntArray(r.lats.size) { osmand.bridge.MercatorMath.y31(r.lats[it]) }, 0xF0D32F2F.toInt(), 6f, dashPx = doubleArrayOf(14.0, 8.0))
                }, s.avoidRoads.mapIndexed { i, r ->
                    osmand.bridge.MapPointMarker(986000 + i, r.lat, r.lon,
                        osmand.app.places.MarkerIcons.marker("barrier_block", 0xFFD32F2F.toInt(), "circle", (dens * 1.5).toInt(), osmand.app.places.MarkerIcons.Look.INVERTED))
                }, osmand.bridge.LayerOrder.TARGETS)
            }
            screen.notice?.let { msg ->
                LaunchedEffect(msg) { kotlinx.coroutines.delay(3500); if (screen.notice == msg) screen.notice = null }
                Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 4.dp) {
                    Text(msg, color = MaterialTheme.colorScheme.inverseOnSurface, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }

            // слой «Википедия»: самые важные статьи в видимой области; щелчок — карточка статьи
            val wikiHits by search.wiki.hits.collectAsState()
            val wikiDensity = androidx.compose.ui.platform.LocalDensity.current.density
            val wikiFiles = remember(active) { active.filter { it.kind == osmand.bridge.maps.MapKind.WIKI }.map { it.file } }
            val wikiLang = LocalStrings.current.locale.language
            LaunchedEffect(s.wikiLayer, wikiFiles, wikiLang) {
                if (!s.wikiLayer) { search.wiki.clear(); return@LaunchedEffect }
                map.camera.debounce(500).collect {
                    map.visibleArea { b -> if (b != null) search.wiki.query(b.minLat, b.minLon, b.maxLat, b.maxLon, wikiFiles, wikiLang) }
                }
            }
            LaunchedEffect(wikiHits, s.wikiLayer) {
                val size = (24 * wikiDensity).toInt()
                map.setLayer("wiki", emptyList(), if (!s.wikiLayer) emptyList() else wikiHits.mapIndexed { i, h ->
                    osmand.bridge.MapPointMarker(970000 + i, h.lat, h.lon,
                        osmand.app.places.MarkerIcons.marker("wiki_place", 0xFF37474F.toInt(), "circle", size, osmand.app.places.MarkerIcons.Look.INVERTED))
                }, osmand.bridge.LayerOrder.POI)
            }
            wikiShown?.let { h ->
                WikiCard(h, search.wiki, wikiLang,
                    onTarget = { settings.value = settings.value.copy(targets = (settings.value.targets + osmand.app.TargetPoint(h.lat, h.lon, h.title)).takeLast(5)) },
                    onAddPoint = { screen.places.newPoint(h.lat, h.lon, h.title); screen.panel = Panel.MY_PLACES; wikiShown = null },
                    onClose = { wikiShown = null },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = if (screen.panel != null) panelWidth else 0.dp).padding(bottom = 96.dp, start = 16.dp, end = 16.dp))
            }

            // Викимапия: названия и контуры видимой области — по своему ключу
            LaunchedEffect(wantWm, s.wikimapiaKey, s.onlineOffline, wikiLang) {
                if (!wantWm) { search.wikimapia.clear(); wmHover = null; wmShown = null; return@LaunchedEffect }
                map.camera.debounce(700).collect { c ->
                    map.visibleArea { b -> if (b != null) search.wikimapia.query(b.minLat, b.minLon, b.maxLat, b.maxLon, c.zoom.toFloat(), s.wikimapiaKey, wikiLang, s.onlineOffline) }
                }
            }
            val wmLit = wmShown?.first ?: wmHover
            LaunchedEffect(wmLit?.id) {
                map.setLayer("wikimapia-place", listOfNotNull(wmLit?.let { w ->
                    osmand.bridge.MapTrackLine(810000, w.xs + w.xs.first(), w.ys + w.ys.first(), PICKED_LINE_COLOR, 3f * wikiDensity)
                }), emptyList(), osmand.bridge.LayerOrder.SELECTED_TRACK + 1000)
            }
            wmShown?.let { (w, lat, lon) ->
                WikimapiaCard(w, { done -> search.wikimapia.info(w.id, s.wikimapiaKey, wikiLang, s.onlineOffline) { i -> uiScope.launch { done(i) } } }, wikiLang,
                    onTarget = { settings.value = settings.value.copy(targets = (settings.value.targets + osmand.app.TargetPoint(lat, lon, w.name)).takeLast(5)) },
                    onAddPoint = { screen.places.newPoint(lat, lon, w.name); screen.panel = Panel.MY_PLACES; wmShown = null },
                    onClose = { wmShown = null },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = if (screen.panel != null) panelWidth else 0.dp).padding(bottom = 96.dp, start = 16.dp, end = 16.dp))
            }

            screen.highlight.card?.let { h ->
                val name = h.hit.name.ifBlank { h.wd?.name.orEmpty() }.ifBlank { h.wm?.name.orEmpty() }.ifBlank { osmand.app.search.SearchService.poiName(wikiLang, h.hit.key) }
                HighlightCard(h, search.highlight, { id, done -> search.wikimapia.info(id, s.wikimapiaKey, wikiLang, s.onlineOffline) { i -> uiScope.launch { done(i) } } }, wikiLang, s.onlineOffline,
                    onTarget = { settings.value = settings.value.copy(targets = (settings.value.targets + osmand.app.TargetPoint(h.hit.lat, h.hit.lon, name)).takeLast(5)) },
                    onAddPoint = { screen.places.newPoint(h.hit.lat, h.hit.lon, name); screen.panel = Panel.MY_PLACES; screen.highlight.card = null },
                    onClose = { screen.highlight.card = null },
                    // справа: выбранное из списка место — в середине карты, закрывать его нельзя
                    modifier = Modifier.align(Alignment.BottomEnd).padding(start = if (screen.panel != null) panelWidth else 0.dp).padding(bottom = 40.dp, start = 16.dp, end = 76.dp))
            }

            // выбранная щелчком линия карты (река, тропа): подсветка и карточка
            val picked by search.lines.state.collectAsState()
            val lineDensity = androidx.compose.ui.platform.LocalDensity.current.density
            LaunchedEffect(picked.line) {
                val l = picked.line
                map.setLayer("picked-line", l?.chains.orEmpty().mapIndexed { i, (xs, ys) ->
                    osmand.bridge.MapTrackLine(800000 + i, xs, ys, PICKED_LINE_COLOR, 7f * lineDensity, outlineArgb = 0xE0202020.toInt())
                }, emptyList(), osmand.bridge.LayerOrder.SELECTED_TRACK + 1000)
            }
            picked.line?.let { l ->
                LinePickCard(l, s.units, s.labels.locale, s.labels.transliterate,
                    onFit = { lineBounds(l).let { b -> map.showArea(b[0], b[1], b[2], b[3]) } },
                    onSave = { name -> uiScope.launch { saveLinePlan(l, name, places) } },
                    onClose = { search.lines.clear() },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(start = if (screen.panel != null) panelWidth else 0.dp).padding(bottom = 96.dp, start = 16.dp, end = 16.dp))
            }

            // закреплённые быстрые переключатели — у левого края, один щелчок
            val hereCountry by maps.currentCountry.collectAsState()
            if (screen.panel == null) Column(Modifier.align(Alignment.CenterStart).padding(start = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.shows(osmand.app.ScreenElement.QUICK_BAR)) QuickBar(s, onChange = { f -> settings.value = f(settings.value) })
                if (s.shows(osmand.app.ScreenElement.HIGHLIGHT) || screen.highlight.active)
                    HighlightButton(screen.highlight, search.highlight, s, hereCountry, onChange = { f -> settings.value = f(settings.value) }, onList = { open(Panel.HIGHLIGHT) })
            }

            // Правый край: компас и зум
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val rotated = abs(camera.azimuth) > 0.5f && abs(camera.azimuth - 360f) > 0.5f || camera.elevation < 89.5f
                val compass = when (s.compass) {
                    osmand.app.CompassMode.ALWAYS -> true
                    osmand.app.CompassMode.ROTATED -> rotated
                    osmand.app.CompassMode.HIDDEN -> false
                }
                // режим 3D: наклон карты (и правой кнопкой мыши, тянуть вверх-вниз)
                if (s.shows(osmand.app.ScreenElement.MODE_3D)) Mode3dButton(tilted = camera.elevation < 89.5f, onClick = map::toggle3d)
                if (compass) CompassButton(camera, onClick = map::resetNorth)
                if (s.zoomButtons) ZoomButtons(onZoomIn = { map.zoomBy(1f) }, onZoomOut = { map.zoomBy(-1f) })
                // «Моя позиция»: вернуть карту к своему месту и вести за ним
                if (s.location.kind != osmand.app.location.LocationKind.OFF && s.shows(osmand.app.ScreenElement.MY_LOCATION)) MyLocationButton(loc, screen.following) {
                    loc.fix?.let { f -> screen.following = true; map.showPoint(f.lat, f.lon, 15f) }
                }
            }

            // Виджеты: панели OsmAnd; верх и низ — по центру видимой части карты (правее боковой панели)
            val inset = if (screen.panel != null) panelWidth else 0.dp
            // высота центра карты — только если такой виджет включён; не чаще, чем раз в 150 мс
            var centerHeight by remember { mutableStateOf<Float?>(null) }
            val wantHeight = s.widgets.any { it.kind == osmand.app.WidgetKind.ALTITUDE_CENTER }
            LaunchedEffect(wantHeight, camera.lat, camera.lon) {
                if (!wantHeight) return@LaunchedEffect
                delay(150)
                centerHeight = elevation.height(camera.lat, camera.lon)
            }
            val wd = WidgetData(camera, cursor, loc, centerHeight,
                onToggleCenterMark = { settings.value = settings.value.copy(centerMark = !settings.value.centerMark) })
            // отметка центра карты: крестик (центр окна карты — точка, куда смотрит камера)
            if (s.centerMark || screen.pointMove.active) CenterMark(night, Modifier.align(Alignment.Center))
            if (screen.areaSelect) AreaSelectOverlay(
                onCancel = { screen.areaSelect = false },
                onArea = { a, b ->
                    // углы прямоугольника → широты/долготы (при наклоне карты — все четыре угла)
                    val corners = listOf(a, Offset(a.x, b.y), b, Offset(b.x, a.y))
                    val got = java.util.Collections.synchronizedList(ArrayList<Pair<Double, Double>>())
                    var left = corners.size
                    for (c in corners) map.locate(c.x, c.y) { ll, _ ->
                        if (ll != null) got += ll
                        uiScope.launch {
                            if (--left > 0) return@launch
                            screen.areaSelect = false
                            val cat = (maps.catalogState.value as? osmand.app.CatalogState.Loaded)?.maps ?: return@launch
                            if (got.isEmpty()) return@launch
                            maps.selectArea(got.minOf { it.first }, got.minOf { it.second }, got.maxOf { it.first }, got.maxOf { it.second }, cat)
                            screen.panel = Panel.MAPS
                        }
                    }
                })
            WidgetPanelColumn(s, osmand.app.WidgetPanel.TOP, wd,
                Modifier.align(Alignment.TopCenter).padding(start = inset).padding(top = 12.dp))
            WidgetPanelColumn(s, osmand.app.WidgetPanel.BOTTOM, wd,
                Modifier.align(Alignment.BottomCenter).padding(start = inset).padding(bottom = 12.dp))
            WidgetPanelColumn(s, osmand.app.WidgetPanel.LEFT, wd,
                Modifier.align(Alignment.TopStart).padding(start = inset).padding(start = 12.dp, top = 72.dp))
            WidgetPanelColumn(s, osmand.app.WidgetPanel.RIGHT, wd,
                Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 12.dp))

            // цели: флажки и пунктир от своего места (или центра) до первой; плашка с расстояниями
            val fix = loc.fix?.takeIf { loc.status == osmand.app.location.LocationStatus.OK }
            val from = fix?.let { it.lat to it.lon } ?: (camera.lat to camera.lon)
            val tgDensity = androidx.compose.ui.platform.LocalDensity.current.density
            LaunchedEffect(s.targets, if (s.targets.isEmpty()) null else from.let { (a, b) -> (a * 2000).toInt() to (b * 2000).toInt() }) {
                val dots = s.targets.mapIndexed { i, tg ->
                    osmand.bridge.MapPointMarker(980000 + i, tg.lat, tg.lon, osmand.app.places.MarkerIcons.pin((30 * tgDensity).toInt(), TARGET_COLORS[i % TARGET_COLORS.size]))
                }
                val line = s.targets.firstOrNull()?.let { tg ->
                    osmand.bridge.MapTrackLine(981000, intArrayOf(osmand.bridge.MercatorMath.x31(from.second), osmand.bridge.MercatorMath.x31(tg.lon)),
                        intArrayOf(osmand.bridge.MercatorMath.y31(from.first), osmand.bridge.MercatorMath.y31(tg.lat)), TARGET_COLORS[0], 3f * tgDensity,
                        dashPx = doubleArrayOf(14.0 * tgDensity, 8.0 * tgDensity))
                }
                map.setLayer("targets", listOfNotNull(line), dots, osmand.bridge.LayerOrder.TARGETS)
            }
            TargetsBar(s, from, fix != null, onShow = { tg -> map.showPoint(tg.lat, tg.lon) },
                onRemove = { tg -> settings.value = settings.value.copy(targets = settings.value.targets - tg) },
                modifier = Modifier.align(Alignment.TopCenter).padding(start = inset).padding(top = 60.dp))

            // круги-радиусы вокруг своего места (или центра карты); шаг — по масштабу
            val ringStep = niceStep(metersPerPixel * 110)
            LaunchedEffect(s.rings, ringStep, if (s.rings) from.let { (a, b) -> (a * 5000).toInt() to (b * 5000).toInt() } else null) {
                map.setLayer("rings", if (!s.rings) emptyList() else (1..5).map { k ->
                    val (xs, ys) = circle31(from.first, from.second, ringStep * k)
                    osmand.bridge.MapTrackLine(982000 + k, xs, ys, 0xE0283593.toInt(), 3f * tgDensity, dashPx = doubleArrayOf(10.0 * tgDensity, 6.0 * tgDensity))
                }, emptyList(), osmand.bridge.LayerOrder.CIRCLES)
            }
            if (s.rings) Surface(Modifier.align(Alignment.BottomStart).padding(start = inset).padding(start = 16.dp, bottom = 56.dp),
                shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f)) {
                Text(LocalStrings.current("app_rings_step", formatLength(LocalStrings.current, ringStep, s.units)),
                    style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }

            // сетка UTM/MGRS: шаг — чтобы клетка была не меньше ~90 пикселей
            val gridStep = listOf(100.0, 1000.0, 10_000.0, 100_000.0).firstOrNull { it >= metersPerPixel * 90 } ?: 100_000.0
            LaunchedEffect(s.utmGrid, gridStep) {
                if (!s.utmGrid) { map.setLayer("utm-grid", emptyList(), emptyList(), osmand.bridge.LayerOrder.CIRCLES + 10000); return@LaunchedEffect }
                map.camera.debounce(250).collect {
                    map.visibleArea { b ->
                        if (b == null) return@visibleArea
                        val dLat = (b.maxLat - b.minLat) * 0.2; val dLon = (b.maxLon - b.minLon) * 0.2
                        val lines = osmand.bridge.UtmGrid.lines(b.minLat - dLat, b.minLon - dLon, b.maxLat + dLat, b.maxLon + dLon, gridStep)
                        map.setLayer("utm-grid", lines.mapIndexed { i, (la, lo) ->
                            osmand.bridge.MapTrackLine(983000 + i, IntArray(lo.size) { osmand.bridge.MercatorMath.x31(lo[it]) },
                                IntArray(la.size) { osmand.bridge.MercatorMath.y31(la[it]) }, 0xA0000000.toInt(), 1.5f * tgDensity, outlineArgb = 0)
                        }, emptyList(), osmand.bridge.LayerOrder.CIRCLES + 10000)
                    }
                }
            }
            if (s.utmGrid) Surface(Modifier.align(Alignment.BottomStart).padding(start = inset).padding(start = 16.dp, bottom = if (s.rings) 84.dp else 56.dp),
                shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f)) {
                Text(LocalStrings.current("app_utm_grid_step", formatLength(LocalStrings.current, gridStep, s.units),
                    s.coordFormat.format(camera.lat, camera.lon).takeIf { s.coordFormat == osmand.app.CoordFormat.MGRS || s.coordFormat == osmand.app.CoordFormat.UTM }
                        ?: osmand.app.CoordFormat.MGRS.format(camera.lat, camera.lon)),
                    style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }

            // перенос своей точки: плашка и пунктир от старого места до крестика
            val moving = screen.pointMove.point
            LaunchedEffect(moving?.id) { if (moving != null) map.showPoint(moving.lat, moving.lon, 0f) }
            LaunchedEffect(moving, if (moving != null) camera.lat to camera.lon else null) {
                if (moving != null) delay(80)
                map.setLayer("point-move-center", if (moving == null) emptyList() else listOf(osmand.bridge.MapTrackLine(995001,
                    intArrayOf(osmand.bridge.MercatorMath.x31(moving.lon), osmand.bridge.MercatorMath.x31(camera.lon)),
                    intArrayOf(osmand.bridge.MercatorMath.y31(moving.lat), osmand.bridge.MercatorMath.y31(camera.lat)),
                    0xE02E6B4F.toInt(), 3f * tgDensity, dashPx = doubleArrayOf(8.0 * tgDensity, 6.0 * tgDensity))),
                    emptyList(), osmand.bridge.LayerOrder.TARGETS)
            }
            if (moving != null) PointMoveBar(moving, camera.lat, camera.lon, s,
                onCancel = { screen.cancelPointMove() }, onApply = { screen.applyPointMove(places, map) },
                Modifier.align(Alignment.BottomCenter).padding(start = inset).padding(bottom = 64.dp))

            // плашка линейки — над нижней панелью виджетов
            if (screen.measure.active) MeasureBar(screen.measure, s, elevation,
                Modifier.align(Alignment.BottomCenter).padding(start = inset).padding(bottom = 64.dp))

            // Низ: линейка и отладка
            if (s.scaleBar) ScaleBar(metersPerPixel, s.units, night, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 14.dp)
                .padding(start = inset))
            MapCredit(s, Modifier.align(Alignment.BottomEnd).padding(start = inset))
            if (s.showDebug) {
                DebugStats(stats, camera, Modifier.align(Alignment.BottomEnd).padding(12.dp))
            }

            // Первый запуск: видеокарта компилирует шейдеры, карта пока пустая
            WarmupNotice(map, Modifier.align(Alignment.TopCenter).padding(start = inset).padding(top = 64.dp))

            // Правки не уходят на сервер: ошибка, нужно решение или обмен выключен
            val unsent = syncState.status?.takeIf { it.remote != null }?.ahead ?: 0
            val syncStuck = !syncState.running && (syncState.needsDecision ||
                (unsent > 0 && (!s.autoSync || syncState.result is osmand.model.store.SyncResult.Failed)))
            var syncOffHidden by remember { mutableStateOf(false) }
            // при запуске: сам не обменивается — данные могли устареть (до «Включить» или крестика)
            val syncOff = !s.autoSync && syncState.status?.remote != null && !syncState.needsDecision
            if ((if (syncOff) !syncOffHidden else syncStuck) && installed.isNotEmpty() && screen.panel == null && !screen.pointMove.active && !screen.measure.active) {
                Surface(
                    Modifier.align(Alignment.BottomCenter).padding(start = inset).padding(bottom = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 4.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                    Row(Modifier.padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text(when {
                                syncState.needsDecision -> tr("app_sync_needs_you")
                                syncOff -> tr("app_sync_off_notice")
                                else -> tr("app_sync_unsent", unsent)
                            }, style = MaterialTheme.typography.bodyMedium)
                            if (syncOff && unsent > 0) Text(tr("app_sync_unsent", unsent), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.width(8.dp))
                        if (syncOff) {
                            FilledTonalButton(onClick = { settings.value = settings.value.copy(autoSync = true) }) { Text(tr("app_sync_turn_on")) }
                            IconButton(onClick = { syncOffHidden = true }) { Icon(Icons.Filled.Close, tr("shared_string_close")) }
                        } else androidx.compose.material3.TextButton(onClick = { screen.panel = Panel.SYNC }) { Text(tr("app_sync")) }
                    }
                }
            }

            // Нет карт — подсказка
            if (installed.isEmpty() && screen.panel == null && !screen.pointMove.active) {
                Surface(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 4.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                    Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("app_no_maps"), style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.width(16.dp))
                        FilledTonalButton(onClick = { screen.panel = Panel.MAPS }) { Text(tr("welmode_download_maps")) }
                    }
                }
            }

            // Ошибка ядра
            (startError ?: coreError)?.let { err ->
                Surface(
                    Modifier.align(Alignment.Center).padding(24.dp).width(520.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shadowElevation = 6.dp,
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Text(tr("app_core_failed"), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(err, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            tr("app_core_failed_descr"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            // Боковая панель
            androidx.compose.animation.AnimatedVisibility(
                visible = screen.panel != null,
                enter = slideInHorizontally { -it },
                exit = slideOutHorizontally { -it },
            ) {
                val p = screen.panel ?: Panel.MAPS
                // в карточке своей точки или трека — один заголовок, карточки
                val card = p == Panel.MY_PLACES && screen.places.let { it.draft != null || it.pointId != null || it.trackId != null }
                // «назад» в панели — обратно в меню, как в OsmAnd
                SidePanel(tr(p.titleKey) + if (p.perProfile) " · " + tr(s.profile.titleKey) else "", onClose = { screen.panel = null; if (p != Panel.SEARCH) screen.menuOpen = true }, showHeader = !card,
                    width = panelWidth,
                    onResize = ::resizeSide, onResizeEnd = ::resizeSideEnd) {
                    when (p) {
                        Panel.SEARCH -> SearchPanel(search, screen.search, map, s, active.map { it.file }, onAddPoint = { f ->
                            screen.places.newPoint(f.lat, f.lon, f.name)
                            screen.panel = Panel.MY_PLACES
                        })
                        Panel.HIGHLIGHT -> {
                            val here by maps.currentCountry.collectAsState()
                            HighlightPanel(screen.highlight, search.highlight, search.wikimapia, map, places, s, here, onChange = { f -> settings.value = f(settings.value) })
                        }
                        Panel.OFFLINE -> OfflinePanel(screen.offline, screen.route, s, map, places)
                        Panel.VISITS -> CleanupPanel(places, map, s, screen.visits, screen.cleanup, onSettings = { f -> settings.value = f(settings.value) })
                        Panel.MAPS -> MapsPanel(maps, s.mapsOff, onOff = { n -> settings.value = settings.value.toggleMap(n) }, onSelectArea = { screen.areaSelect = true; screen.panel = null }, onSelectMine = {
                            uiScope.launch {
                                val cat = (maps.catalogState.value as? osmand.app.CatalogState.Loaded)?.maps ?: return@launch
                                val locs = places.coverage()
                                withContext(Dispatchers.Default) { maps.selectPlaces(locs, cat) }
                            }
                        }, footer = {
                            HorizontalDivider()
                            MapsFolder(s, installed.size, onMapsDir = { dir ->
                                settings.value = settings.value.copy(mapsDir = dir)
                                maps.setMapsDir(dir)
                                map.setMapsDir(dir)
                                routes.mapsChanged(dir)
                                uiScope.launch { elevation.setDir(dir) }
                            })
                        })
                        Panel.ROUTE -> RoutePanel(screen.route, routes, s, elevation,
                            onChange = { f -> settings.value = f(settings.value) },
                            onSave = { name ->
                                val plan = screen.route
                                uiScope.launch {
                                    val id = savePlan(plan, name, s.routeProfile, places, elevation)
                                    plan.editingTrackId = id
                                    settings.value = settings.value.copy(visibleTracks = settings.value.visibleTracks + id)
                                }
                            },
                            onShowPoint = { map.showPoint(it.first, it.second) },
                            extra = {
                                val obf = remember(active) { active.filter { it.kind == osmand.bridge.maps.MapKind.MAP }.map { it.file } }
                                RouteAlongSection(screen.route, search.poi, obf, map, s)
                            })
                        Panel.MY_PLACES -> MyPlacesPanel(places, map, s, screen.places,
                            pointActions = PointCardActions(
                                onRoute = { routeTo(it.lat to it.lon) },
                                onTarget = { addTarget(it.lat, it.lon, it.name) },
                                onMove = ::movePoint,
                            ),
                            onEditPlan = { tr ->
                                uiScope.launch {
                                    val f = places.trackFile(tr.id) ?: return@launch
                                    val got = withContext(Dispatchers.IO) { runCatching { f.inputStream().buffered().use { osmand.model.gpx.GpxWriter.readPlanPoints(it) } }.getOrNull() }
                                        ?: return@launch
                                    screen.route.points = got.second
                                    screen.route.editingTrackId = tr.id
                                    screen.route.name = tr.name
                                    got.first?.takeIf { p -> ROUTE_PROFILES.any { it.first == p } }?.let { p -> settings.value = settings.value.copy(routeProfile = p) }
                                    // сам план на карте не нужен — его рисует маршрут
                                    settings.value = settings.value.copy(visibleTracks = settings.value.visibleTracks - tr.id)
                                    screen.panel = Panel.ROUTE
                                }
                            },
                            onSnap = { pts, name ->
                                // привязка к дорогам: опорные точки трека — в планировщик (профиль — текущий, «по прямой» → пешком)
                                screen.route.points = pts
                                screen.route.editingTrackId = null
                                screen.route.name = name
                                if (s.routeProfile == STRAIGHT) settings.value = settings.value.copy(routeProfile = "pedestrian")
                                screen.panel = Panel.ROUTE
                            },
                            onSettings = { f -> settings.value = f(settings.value) }, onImport = { screen.importOpen = true }, elevation = elevation)
                        Panel.CONFIGURE_SCREEN -> ConfigureScreenPanel(s, onChange = { f -> settings.value = f(settings.value) })
                        Panel.LAYERS -> LayersPanel(s, map, search.wikimapia, installed.filter { it.own }, onChange = { f -> settings.value = f(settings.value) }, onMaps = { screen.panel = Panel.MAPS })
                        Panel.CONFIGURE_MAP -> {
                            val country by maps.labelCountry.collectAsState()
                            ConfigureMapPanel(s, styles, onChange = { f -> settings.value = f(settings.value) }, country = country,
                                countries = { maps.regions.value?.countries().orEmpty() }, regionName = { id -> maps.regions.value?.byId(id)?.name ?: id }, onLayers = { screen.panel = Panel.LAYERS })
                        }
                        Panel.POINTS_SETTINGS -> PointsSettingsPanel(s, onChange = { f -> settings.value = f(settings.value) })
                        Panel.OSM_NOTES -> OsmNotesPanel(osmNotes, map)
                        Panel.SHARED -> SharedPanel(places, s, onChange = { f -> settings.value = f(settings.value) })
                        Panel.SYNC -> SyncPanel(places, s, onChange = { f -> settings.value = f(settings.value) })
                        Panel.LOCATION -> LocationPanel(s, placesData.tracks, loc, onChange = { f -> settings.value = f(settings.value) })
                        Panel.SETTINGS -> SettingsPanel(s, onChange = { f -> settings.value = f(settings.value) })
                    }
                }
            }
        }
    }

    if (report) ReportDialog(places, s, onClose = { report = false })
    if (about) {
        TrackPopup()
        AlertDialog(
            onDismissRequest = { about = false },
            title = { Text(tr("app_name")) },
            text = {
                Text(tr("app_about_text"))
            },
            confirmButton = { TextButton(onClick = { about = false }) { Text(tr("shared_string_close")) } },
        )
    }
}

/**
 * Боковая панель; правый край тянется мышью ([onResize] — сдвиг в dp, [onResizeEnd] — отпустили;
 * двойной щелчок по краю — ширина по умолчанию).
 */
@Composable
private fun SidePanel(
    title: String, onClose: () -> Unit, showHeader: Boolean = true,
    width: androidx.compose.ui.unit.Dp, onResize: (Float) -> Unit, onResizeEnd: (reset: Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxHeight().width(width)) {
        Surface(
            Modifier.fillMaxSize(),
            shadowElevation = 8.dp,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            Column {
                if (showHeader) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("shared_string_back")) }
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
                }
                content()
            }
        }
        ResizeEdge(Modifier.align(Alignment.CenterEnd), onResize, onResizeEnd)
    }
}

/** Правый край меню и панелей: тянется мышью, двойной щелчок — обычная ширина; полоска видна при наведении. */
@Composable
private fun ResizeEdge(modifier: Modifier, onResize: (Float) -> Unit, onResizeEnd: (reset: Boolean) -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    // жест живёт дольше одной отрисовки: звать нынешние обработчики, а не первые
    val move by androidx.compose.runtime.rememberUpdatedState(onResize)
    val end by androidx.compose.runtime.rememberUpdatedState(onResizeEnd)
    val hover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    Box(
        modifier.fillMaxHeight().width(8.dp)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR)))
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { end(true) }) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false; end(false) },
                    onDragCancel = { dragging = false; end(false) },
                ) { ch, dx -> ch.consume(); move(dx / density) }
            }
            .background(if (hovered || dragging) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else Color.Transparent),
    )
}

/**
 * Ширина левой колонки (dp) в окне [window]: [both] — закреплённое меню и панель рядом, тогда обе
 * одинаково сужаются, чтобы карте осталось место.
 */
internal fun sideWidth(wanted: Float, window: Float, both: Boolean): Float =
    if (!both) wanted else minOf(wanted, maxOf((window - 360f) / 2, 280f))

/** Плашка «готовлю карту», если первый кадр не готов дольше 1,5 с (тёплый старт укладывается в ~0,6 с). */
@Composable
private fun WarmupNotice(map: MapController, modifier: Modifier) {
    val ready by map.firstFrameReady.collectAsState()
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(1500)
        slow = true
    }
    AnimatedVisibility(!ready && slow, modifier) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 4.dp,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(tr("app_warmup"), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        tr("app_warmup_descr"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}


@Composable
private fun ProfileButton(current: osmand.app.AppProfile, onSelect: (osmand.app.AppProfile) -> Unit) {
    // профилей два — переключатель в один щелчок (без меню); значок — текущий профиль
    fun iconOf(p: osmand.app.AppProfile) = when (p) {
        osmand.app.AppProfile.BROWSE -> Icons.Filled.Map
        osmand.app.AppProfile.MOVING -> Icons.Filled.Navigation
    }
    val list = osmand.app.AppProfile.entries
    val next = list[(list.indexOf(current) + 1) % list.size]
    Surface(shape = CircleShape, shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Hint(tr(current.titleKey) + " → " + tr(next.titleKey) + " (Ctrl+P)") {
            IconButton(onClick = { onSelect(next) }, modifier = Modifier.size(48.dp)) {
                Icon(iconOf(current), tr(current.titleKey), tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun MyLocationButton(st: osmand.app.location.LocationState, following: Boolean, onClick: () -> Unit) {
    val ok = st.status == osmand.app.location.LocationStatus.OK
    Surface(shape = CircleShape, shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Hint(tr("shared_string_my_location")) {
            IconButton(onClick = onClick, enabled = st.fix != null, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (st.fix == null) Icons.Filled.LocationDisabled else if (following) Icons.Filled.MyLocation else Icons.Filled.LocationSearching,
                    tr("shared_string_my_location"),
                    tint = if (ok) androidx.compose.ui.graphics.Color(osmand.app.places.MarkerIcons.LOCATION_COLOR) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}


@Composable
private fun MenuSection(title: String) = Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 28.dp, top = 12.dp, bottom = 2.dp))

/** Пункт главного меню; [hint] — что внутри или горячая клавиша, всплывает при наведении. */
@Composable
private fun MenuItem(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, hint: String? = null, badge: String? = null,
                     selected: Boolean = false, onClick: () -> Unit) {
    val item = @Composable {
        NavigationDrawerItem(label = { Text(title, maxLines = 1) }, icon = { Icon(icon, null) }, badge = badge?.let { { Text(it) } }, selected = selected,
            onClick = onClick, modifier = Modifier.padding(horizontal = 12.dp).height(42.dp))
    }
    if (hint == null) item() else Hint(hint) { item() }
}

@Composable
private fun Mode3dButton(tilted: Boolean, onClick: () -> Unit) {
    Surface(shape = CircleShape, shadowElevation = 3.dp,
        color = if (tilted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest) {
        Hint(tr("map_3d_mode_action") + " · " + tr("app_3d_hint")) {
            IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
                Text(if (tilted) "2D" else "3D", style = MaterialTheme.typography.titleSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** Крестик в центре карты: светлая подложка и тёмные линии (днём), наоборот — ночью. */
@Composable
private fun CenterMark(night: Boolean, modifier: Modifier) {
    val fg = if (night) Color(0xFFF0F0F0) else Color(0xFF202124)
    val bg = if (night) Color(0xCC000000) else Color(0xCCFFFFFF)
    androidx.compose.foundation.Canvas(modifier.size(36.dp)) {
        val c = size.width / 2
        val gap = size.width * 0.14f
        for ((color, w) in listOf(bg to 5.dp.toPx(), fg to 2.dp.toPx())) {
            drawLine(color, androidx.compose.ui.geometry.Offset(0f, c), androidx.compose.ui.geometry.Offset(c - gap, c), w)
            drawLine(color, androidx.compose.ui.geometry.Offset(c + gap, c), androidx.compose.ui.geometry.Offset(size.width, c), w)
            drawLine(color, androidx.compose.ui.geometry.Offset(c, 0f), androidx.compose.ui.geometry.Offset(c, c - gap), w)
            drawLine(color, androidx.compose.ui.geometry.Offset(c, c + gap), androidx.compose.ui.geometry.Offset(c, size.height), w)
        }
        drawCircle(bg, radius = 3.dp.toPx(), center = androidx.compose.ui.geometry.Offset(c, c))
        drawCircle(fg, radius = 1.6.dp.toPx(), center = androidx.compose.ui.geometry.Offset(c, c))
    }
}

/** Цвет линейки — оранжевый, как у измерения в OsmAnd. */
const val MEASURE_COLOR = 0xFFF57C00.toInt()

/** Выделение прямоугольника мышью поверх карты (для «скачать всё, что задевает»). */
@Composable
private fun AreaSelectOverlay(onCancel: () -> Unit, onArea: (Offset, Offset) -> Unit) {
    var start by remember { mutableStateOf<Offset?>(null) }
    var end by remember { mutableStateOf<Offset?>(null) }
    val color = MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxSize().pointerHoverIcon(PointerIcon.Crosshair).pointerInput(Unit) {
        detectDragGestures(
            onDragStart = { start = it; end = it },
            onDrag = { ch, d -> ch.consume(); end = (end ?: return@detectDragGestures) + d },
            onDragEnd = {
                val a = start; val b = end
                start = null; end = null
                if (a != null && b != null && (a - b).getDistance() > 8f)
                    onArea(Offset(minOf(a.x, b.x), minOf(a.y, b.y)), Offset(maxOf(a.x, b.x), maxOf(a.y, b.y)))
            },
            onDragCancel = { start = null; end = null },
        )
    }) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            drawRect(Color.Black.copy(alpha = 0.12f))
            val a = start; val b = end
            if (a != null && b != null) {
                val tl = Offset(minOf(a.x, b.x), minOf(a.y, b.y))
                val sz = androidx.compose.ui.geometry.Size(kotlin.math.abs(a.x - b.x), kotlin.math.abs(a.y - b.y))
                drawRect(color.copy(alpha = 0.18f), tl, sz)
                drawRect(color, tl, sz, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
        Surface(Modifier.align(Alignment.TopCenter).padding(top = 64.dp), shape = RoundedCornerShape(12.dp), shadowElevation = 4.dp,
            color = MaterialTheme.colorScheme.surfaceContainerLowest) {
            Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CropFree, null, tint = MaterialTheme.colorScheme.primary)
                Text(tr("app_select_area_tip"), Modifier.padding(horizontal = 10.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, tr("shared_string_cancel")) }
            }
        }
    }
}

/** Теги объекта карты, которые стоит показать: тип и подробности (часы, телефон, сайт…). */
fun poiInfo(tags: Map<String, String>, lang: String): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    val typeKeys = listOf("amenity", "tourism", "shop", "natural", "historic", "leisure", "man_made", "place", "railway",
        "aeroway", "office", "craft", "sport", "emergency", "healthcare", "waterway", "mountain_pass", "highway", "building")
    tags.entries.firstOrNull { it.key in typeKeys }?.let { (k, v) ->
        val phrases = osmand.app.search.SearchService.phrases(lang)
        val name = phrases["poi_$v"] ?: phrases["poi_${k}_$v"] ?: osmand.app.search.SearchService.poiName(lang, v)
        out += "type" to name.substringBefore(';')
    }
    for (k in listOf("ele", "opening_hours", "phone", "contact:phone", "website", "contact:website", "cuisine", "operator",
        "description", "wikipedia", "addr:street", "addr:housenumber")) tags[k]?.let { out += k to it }
    return out
}


/** Подпись линии карты (река, дорога, тропа), а не значок точки. */
fun isLineLabel(tags: Map<String, String>): Boolean {
    val point = setOf("bus_stop", "traffic_signals", "crossing", "stop", "milestone", "waterfall", "motorway_junction", "turning_circle",
        "mini_roundabout", "street_lamp", "give_way", "speed_camera", "elevator", "station", "halt", "tram_stop", "platform",
        "level_crossing", "rapids", "dam", "weir", "lock_gate", "spring")
    val lineTags = osmand.bridge.search.LinePicker.LINE_TAGS
    return tags.any { (k, v) -> k in lineTags && v !in point } &&
        tags.keys.none { it in setOf("amenity", "tourism", "shop", "natural", "historic", "leisure", "place") }
}

/** Сохранить план маршрута треком-планом в хранилище (перезаписать открытый); id трека. */
suspend fun savePlan(plan: RoutePlanState, name: String, profile: String, places: osmand.app.places.PlacesController,
                     elevation: osmand.app.ElevationService): String {
    val legs = plan.legs.mapIndexed { i, l ->
        l?.let { it.lats to it.lons } ?: (doubleArrayOf(plan.points[i].first, plan.points[i + 1].first) to doubleArrayOf(plan.points[i].second, plan.points[i + 1].second))
    }
    // высоты по файлам высот (в картах маршрута их обычно нет)
    val withEle = legs.map { (la, lo) ->
        val h = elevation.heights(la.indices.map { la[it] to lo[it] })
        Triple(la, lo, if (h.all { it != null }) DoubleArray(h.size) { h[it]!!.toDouble() } else null)
    }
    val id = plan.editingTrackId ?: osmand.model.newId()
    val gpx = withContext(Dispatchers.IO) {
        val f = java.io.File(osmand.app.AppPaths.cacheDir, "plan-$id.gpx")
        osmand.model.gpx.GpxWriter.writePlan(osmand.model.gpx.RoutePlanGpx(name, profile, plan.points, withEle), f)
        f
    }
    places.savePlanTrack(id, name, gpx)
    return id
}
