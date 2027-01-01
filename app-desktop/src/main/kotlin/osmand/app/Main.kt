package osmand.app

import osmand.model.shape
import java.io.File
import androidx.compose.ui.graphics.toComposeImageBitmap

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import osmand.app.ui.AppTheme
import osmand.app.ui.MainScreen
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import androidx.compose.runtime.Composable
import osmand.app.ui.OpenPopups
import osmand.app.ui.Panel
import osmand.app.ui.ScreenState
import kotlinx.coroutines.delay
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.bridge.Camera
import osmand.bridge.NativeExit
import osmand.bridge.OsmAndCoreRuntime
import osmand.bridge.style.MapStyles

/** Размер окна по умолчанию: 1280×820 в масштабе интерфейса, но не больше 90 % экрана. */
/** Клавиша команд: Ctrl, на macOS ещё и ⌘. */
private val androidx.compose.ui.input.key.KeyEvent.isCommandKey: Boolean
    get() = isCtrlPressed || AppPaths.isMac && isMetaPressed

private fun defaultWindowSize(scale: Float): DpSize {
    // без панели задач: иначе низ окна уходит под неё
    val screen = runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull()
    val w = (1280 * scale).coerceAtMost((screen?.width ?: 99999) * 0.9f)
    val h = (820 * scale).coerceAtMost((screen?.height ?: 99999) * 0.9f)
    return DpSize(w.dp, h.dp)
}

/** Ночь ли сейчас для карты: по настройке или, в режиме «авто», по Солнцу в центре карты. */
fun isNight(s: AppSettings, camera: Camera): Boolean = when (s.dayNight) {
    DayNight.DAY -> false
    DayNight.NIGHT -> true
    DayNight.AUTO -> SunPosition.isNight(camera.lat, camera.lon)
}

/** Записать необработанную ошибку в ~/.local/state/rumb/crash.log (новые — в конец, файл до ~1 МБ). */
fun logCrash(where: String, e: Throwable) {
    runCatching {
        val f = java.io.File(AppPaths.stateDir, "crash.log")
        f.parentFile.mkdirs()
        if (f.length() > 1_000_000) f.writeText("")
        val sw = java.io.StringWriter(); e.printStackTrace(java.io.PrintWriter(sw))
        f.appendText("=== ${java.time.LocalDateTime.now().withNano(0)} · $where\n$sw\n")
    }
    osmand.model.log.Log.e("crash", where, e)
}

/**
 * Всё, что приложение пишет в stderr (ошибки синхронизации, карт, хранилища), — ещё и в
 * ~/.local/state/rumb/rumb.log, с временем; журнал прошлого запуска — rumb.log.1.
 * Нативное ядро пишет мимо Java — его строки остаются только в консоли.
 */
private fun teeStderrToLog() = runCatching {
    val f = java.io.File(AppPaths.stateDir, "rumb.log")
    val cut = osmand.app.diag.LastRun.cutShort(f)
    // Windows не переименовывает поверх существующего файла — только с заменой
    if (f.exists()) runCatching { java.nio.file.Files.move(f.toPath(), java.io.File(AppPaths.stateDir, "rumb.log.1").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
    val file = java.io.FileOutputStream(f, true)
    val orig = System.err
    val stamp = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")
    var lineStart = true
    var written = 0L
    val tee = object : java.io.OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        @Synchronized override fun write(b: ByteArray, off: Int, len: Int) {
            val full = written > osmand.app.diag.LastRun.MAX_LOG // не забивать диск, если что-то сыплет без конца
            // на Windows и stderr — файл (core.log)
            if (!full || !AppPaths.isWindows) orig.write(b, off, len)
            if (full) return
            for (i in off until off + len) {
                if (lineStart) { val t = (java.time.LocalTime.now().format(stamp) + " ").toByteArray(); file.write(t); written += t.size }
                file.write(b[i].toInt()); written++
                lineStart = b[i] == '\n'.code.toByte()
            }
        }
        @Synchronized override fun flush() { orig.flush(); file.flush() }
    }
    System.setErr(java.io.PrintStream(tee, true, Charsets.UTF_8))
    osmand.app.diag.Diagnostics.startup()
    if (cut) osmand.app.diag.LastRun.report(AppPaths.stateDir)
}

fun main() {
    Thread.setDefaultUncaughtExceptionHandler { t, e -> logCrash("поток ${t.name}", e) }
    runCatching { AppPaths.stateDir.mkdirs() } // туда же JVM пишет отчёт о падении ядра (-XX:ErrorFile)
    teeStderrToLog()
    // Интерфейс рисуем программно: попытка Skiko создать свой OpenGL-контекст (даже неудачная)
    // ломает отрисовку ядра — карта выходит пустой. Карта и так приходит готовой картинкой.
    // Поэкспериментировать: -Dskiko.renderApi=OPENGL (или ./gradlew :app-desktop:run -PskikoApi=OPENGL).
    // На macOS интерфейс рисует Metal: OpenGL ядра он не трогает.
    if (!AppPaths.isMac && System.getProperty("skiko.renderApi") == null) System.setProperty("skiko.renderApi", "SOFTWARE")
    // первый запуск под именем Rumb: данные из папок osmand-desktop переезжают
    runCatching { LegacyMigration.run() }.onFailure { osmand.model.log.Log.e("app", "переезд не удался", it) }
    osmand.app.diag.UiLog.install()
    val settings = MutableStateFlow(AppSettings.load())
    AppProxy.apply(settings.value.proxy)
    val stylesDir = OsmAndCoreRuntime.defaultStylesDir()
    val styles = stylesDir?.let(::MapStyles)
    tidyMaps(settings.value.mapsDir)
    // Ядро запускаем и ждём ДО создания окна: иначе OpenGL-контекст интерфейса мешает его запуску
    val map = MapController(settings.value, settings.value.mapLook(styles, isNight(settings.value, settings.value.camera)), stylesDir)
    val startError = map.awaitReady()?.let { it.message ?: it.toString() }
    lateinit var elevation: ElevationService
    lateinit var routes: osmand.app.route.RouteService
    val maps = MapsManager(settings.value.mapsDir, onMapsChanged = { kinds ->
        if (kinds.any { it == osmand.bridge.maps.MapKind.MAP || it == osmand.bridge.maps.MapKind.ROADS }) routes.mapsChanged()
        // Википедия на отрисовку не влияет; рельеф — только если менялись файлы высот
        val heights = osmand.bridge.maps.MapKind.HEIGHTMAP in kinds
        val obf = kinds.any { it != osmand.bridge.maps.MapKind.HEIGHTMAP && it != osmand.bridge.maps.MapKind.WIKI }
        if (obf || heights) map.rescanMaps(obf, heights)
        if (heights) kotlinx.coroutines.runBlocking { elevation.setDir(settings.value.mapsDir) }
    })
    elevation = ElevationService(settings.value.mapsDir)
    routes = osmand.app.route.RouteService(settings.value.mapsDir) { maps.regions.value }
    // журнал ввода карты (поиск «слишком чувствительной мыши»): ~/.cache/rumb/map-input.log
    osmand.bridge.MapInputLog.file = java.io.File(AppPaths.cacheDir, "map-input.log")
    val places = PlacesController(settings.value.storeDir, settings.value.autoSync)
    places.elevation = elevation
    val search = osmand.app.search.SearchService()
    val location = osmand.app.location.LocationService(places::trackFile)
    val record = osmand.app.record.RecordService(location, places)

    runApp(settings, map, maps, startError, styles, places, search, location, elevation, routes, record)
    record.close()

    // Освобождение нативных ресурсов ядра при выходе роняет драйвер — выходим без деструкторов,
    // сохранив настройки и положение карты
    settings.value.copy(camera = map.camera.value).save()
    NativeExit.now(0)
}

@OptIn(FlowPreview::class)
private fun runApp(
    settings: MutableStateFlow<AppSettings>,
    map: MapController,
    maps: MapsManager,
    startError: String?,
    styles: MapStyles?,
    places: PlacesController,
    search: osmand.app.search.SearchService,
    location: osmand.app.location.LocationService,
    elevation: ElevationService,
    routes: osmand.app.route.RouteService,
    record: osmand.app.record.RecordService,
) = application(exitProcessOnExit = false) {
    val screen = remember { ScreenState() }
    // Выход — только так: Compose после закрытия окна вызвал бы System.exit, а он запускает
    // деструкторы ядра и драйвера NVIDIA — те падают, и система минутами пишет дамп памяти.
    fun quit() {
        osmand.model.log.Log.i("app", osmand.app.diag.LastRun.EXIT)
        // окно — сразу, а неотправленные правки уходят на сервер уже без него
        java.awt.Window.getWindows().forEach { it.isVisible = false }
        record.close()
        map.stop()
        settings.value.copy(camera = map.camera.value).save()
        places.syncOnExit()
        NativeExit.now(0)
    }

    // Сохранение настроек при изменении и положения карты — раз в пару секунд, пока её двигают
    LaunchedEffect(Unit) {
        settings.drop(1).debounce(300).collect { AppProxy.apply(it.proxy); it.save() }
    }
    LaunchedEffect(Unit) {
        map.camera.drop(1).debounce(2000).collect { cam -> settings.value.copy(camera = cam).save() }
    }

    // Ночной режим: «авто» — пересчёт раз в минуту по центру карты
    val s by settings.collectAsState()
    // карты-картинки из папки: при запуске, при переходе между страницами, а пока открыта «Что на карте» — следим
    LaunchedEffect(screen.panel) {
        while (true) {
            withContext(Dispatchers.IO) { TileMaps.own.scan(settings.value.customLayers) }
            if (screen.panel != osmand.app.ui.Panel.LAYERS) break
            delay(3000)
        }
    }
    LaunchedEffect(Unit) {
        TileMaps.own.found.collect { f -> if (f.maps != settings.value.folderMaps) settings.value = settings.value.copy(folderMaps = f.maps) }
    }
    LaunchedEffect(s.autoSync) { places.autoSync = s.autoSync }
    var night by remember { mutableStateOf(isNight(s, map.camera.value)) }
    LaunchedEffect(s.dayNight) {
        while (true) {
            night = isNight(settings.value, map.camera.value)
            if (settings.value.dayNight != DayNight.AUTO) break
            delay(60_000)
        }
    }
    // Вид карты следует за настройками
    // язык подписей — по стране, которой на экране больше: ищем, когда карта остановилась
    val regionsLoaded by maps.regions.collectAsState()
    LaunchedEffect(regionsLoaded) {
        kotlinx.coroutines.flow.combine(map.camera, map.settled) { c, _ -> c }.debounce(700).collect { c ->
            withContext(Dispatchers.Default) { maps.updateCenter(c.lat, c.lon) }
            val grid = kotlinx.coroutines.CompletableDeferred<List<List<Pair<Double, Double>?>>>()
            map.screenGrid { grid.complete(it) }
            val g = grid.await()
            withContext(Dispatchers.Default) { maps.updateLabels(weighSamples(g)) }
        }
    }
    val chain by maps.labelChain.collectAsState()
    val labelsNow = s.labelsFor(chain)
    // пока места подсвечены, остальные значки карты спрятаны (сами настройки не меняются)
    val dim = screen.highlight.active && screen.highlight.dimOthers
    LaunchedEffect(s, night, labelsNow, dim) {
        map.setLook(s.copy(labels = labelsNow, styleValues = if (dim) s.styleValues + ("hideIcons" to "true") else s.styleValues).mapLook(styles, night))
    }
    val terrain = s.terrain()
    LaunchedEffect(terrain) { map.setTerrain(terrain) }
    val layers = s.mapLayers()
    val mapLabels = s.osmandLabels()
    LaunchedEffect(mapLabels) { map.setMapLabels(mapLabels) }
    LaunchedEffect(s.mapsOff) { maps.setOff(s.mapsOff); map.setMapsOff(s.mapsOff); routes.mapsChanged(off = s.mapsOff) }
    LaunchedEffect(layers, s.onlineOffline) { map.setLayers(layers, s.onlineOffline) }
    val strings = remember(s.uiLanguage) { Strings.load(s.uiLanguage) }
    val dark = when (s.theme) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.MAP -> night
    }

    val uiScope = rememberCoroutineScope()
    val appIcon = remember {
        Thread.currentThread().contextClassLoader.getResourceAsStream("icon/app.png")?.use {
            androidx.compose.ui.graphics.painter.BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap())
        }
    }
    val windowState = rememberWindowState(
        placement = if (s.window?.maximized == true) WindowPlacement.Maximized else WindowPlacement.Floating,
        position = s.window?.let { WindowPosition(it.x.dp, it.y.dp) } ?: WindowPosition.PlatformDefault,
        size = s.window?.let { DpSize(it.width.dp, it.height.dp) } ?: defaultWindowSize(s.effectiveScale),
    )
    // Положение и размер окна запоминаем (Java здесь в масштабе 1: dp окна = пиксели экрана)
    LaunchedEffect(windowState) {
        snapshotFlow { Triple(windowState.position, windowState.size, windowState.placement) }
            .drop(1).debounce(1000).collect { (pos, size, placement) ->
                val old = settings.value.window
                val maximized = placement == WindowPlacement.Maximized
                val w = if (maximized || pos !is WindowPosition.Absolute) old?.copy(maximized = maximized)
                else osmand.app.WindowPlacement(pos.x.value.toInt(), pos.y.value.toInt(),
                    size.width.value.toInt(), size.height.value.toInt(), false)
                if (w != null && w != old) settings.value = settings.value.copy(window = w)
            }
    }
    fun scaleBy(step: Int) {
        val cur = settings.value.effectiveScale
        val list = UiScale.choices
        val i = list.indexOfFirst { it >= cur - 0.01f }.let { if (it < 0) list.lastIndex else it }
        val next = list[(i + step).coerceIn(0, list.lastIndex)]
        settings.value = settings.value.copy(uiScale = next)
    }
    // macOS: ⌘Q и «Завершить» в меню системы — тем же путём, что закрытие окна
    if (AppPaths.isMac) LaunchedEffect(Unit) {
        runCatching {
            java.awt.Desktop.getDesktop().setQuitHandler { _, response -> response.cancelQuit(); quit() }
        }
    }
    Window(
        onCloseRequest = ::quit,
        title = strings("app_name"),
        // значок — роза ветров (scripts/make-icon.py); PNG: SVG в значке окна X11 не берётся
        icon = appIcon,
        state = windowState,
        onKeyEvent = { e ->
            if (e.type != KeyEventType.KeyDown) return@Window false
            when {
                e.isCommandKey && e.key == Key.Q -> { quit(); true }
                // Масштаб интерфейса: Ctrl + / Ctrl − / Ctrl 0 (как в браузере)
                e.isCommandKey && (e.key == Key.Equals || e.key == Key.Plus || e.key == Key.NumPadAdd) -> { scaleBy(1); true }
                e.isCommandKey && (e.key == Key.Minus || e.key == Key.NumPadSubtract) -> { scaleBy(-1); true }
                e.isCommandKey && (e.key == Key.Zero || e.key == Key.NumPad0) -> {
                    settings.value = settings.value.copy(uiScale = 0f); true
                }
                // F10 — меню (и когда его кнопка скрыта)
                e.key == Key.F10 -> { if (!screen.menuOpen) screen.openMenu() else { screen.menuOpen = false; if (settings.value.menuPinned) settings.value = settings.value.copy(menuPinned = false) }; true }
                e.key == Key.F3 -> { settings.value = settings.value.copy(showDebug = !settings.value.showDebug); true }
                // Открыто меню или диалог — Escape закрывает только его
                e.key == Key.Escape && OpenPopups.count > 0 -> false
                e.key == Key.Escape && screen.menuOpen && !settings.value.menuPinned -> { screen.menuOpen = false; true }
                // линейка: Esc — закрыть, Backspace / Ctrl+Z — убрать последнюю точку
                e.key == Key.Escape && screen.areaSelect -> { screen.areaSelect = false; true }
                e.key == Key.Escape && screen.pointMove.active -> { screen.cancelPointMove(); true }
                (e.key == Key.Enter || e.key == Key.NumPadEnter) && screen.pointMove.active && screen.panel == null && OpenPopups.count == 0 -> { screen.applyPointMove(places, map); true }
                e.key == Key.Escape && screen.measure.active -> { screen.measure.close(); true }
                screen.measure.active && (e.key == Key.Backspace || e.isCommandKey && e.key == Key.Z) -> { screen.measure.undo(); true }
                screen.panel == Panel.ROUTE && e.isCommandKey && e.key == Key.Z -> { screen.route.undo(); true }
                e.isCommandKey && e.key == Key.M -> { screen.measure.toggle(); true }
                e.isCommandKey && e.key == Key.L -> { screen.toggle(Panel.LAYERS); true }
                e.key == Key.Escape && screen.highlight.card != null -> { screen.highlight.card = null; true }
                e.key == Key.Escape && screen.panel != null -> { screen.back(); true } // то же, что «←»
                e.key == Key.Escape && screen.highlight.active -> { screen.highlight.clear(); true }
                e.isCommandKey && e.key == Key.F -> { screen.toggle(Panel.SEARCH); true }
                // Ctrl+P — следующий профиль (как переключатель профилей OsmAnd)
                e.isCommandKey && e.key == Key.P -> {
                    val list = osmand.app.AppProfile.entries
                    val next = list[(list.indexOf(settings.value.profile) + 1) % list.size]
                    settings.value = settings.value.switchProfile(next)
                    screen.following = next == osmand.app.AppProfile.MOVING && settings.value.location.kind != osmand.app.location.LocationKind.OFF
                    true
                }
                e.isCommandKey && e.key == Key.Comma -> {
                    screen.toggle(Panel.SETTINGS)
                    true
                }
                // Клавиши карты — только когда не открыта панель (там могут вводить текст)
                screen.panel != null || screen.menuTyping -> false
                e.key == Key.Plus || e.key == Key.Equals || e.key == Key.NumPadAdd -> { map.zoomBy(1f); true }
                e.key == Key.Minus || e.key == Key.NumPadSubtract -> { map.zoomBy(-1f); true }
                e.key == Key.N -> { map.resetNorth(); true }
                else -> false
            }
        },
    ) {
        val base = LocalDensity.current
        val density = remember(base, s.effectiveScale) { Density(base.density * s.effectiveScale, base.fontScale) }
        CompositionLocalProvider(LocalStrings provides strings, LocalDensity provides density) {
            AppTheme(dark) {
                MainScreen(map, maps, settings, screen, startError, styles, night, places, search, location, elevation, routes, record)
                osmand.app.diag.UiStateLog(screen, s)
                osmand.app.diag.UiDump(window, screen, s, strings, styles, map, startError)
                PlacesOnMap(places, map, s, screen)
                PoiLayerOnMap(search.poi, places, maps, map, if (dim) s.copy(poiLayerOn = false, anyZoom = false) else s)
                val installed by maps.active.collectAsState()
                val mapFiles = remember(installed) { installed.filter { it.kind == osmand.bridge.maps.MapKind.MAP }.map { it.file } }
                osmand.app.ui.PeaksOnMap(search.peaks, map, mapFiles, s.copy(labels = labelsNow)) // названия — на языке карты
                osmand.app.ui.BordersOnMap(search.borders, map, mapFiles, s)
                osmand.app.ui.HighlightOnMap(screen.highlight, search.highlight, map, mapFiles, s)
                RecordingOnMap(record, map, s)
                LocationOnMap(location, map, s, screen)
            }
        }
    }
}

/**
 * Своё место на карте и ведение карты за ним: центр (или ниже центра), поворот по курсу,
 * автомасштаб по скорости; экран не гаснет, пока карта ведётся (если так в профиле).
 */
@Composable
private fun LocationOnMap(location: osmand.app.location.LocationService, map: MapController, s: AppSettings, screen: ScreenState) {
    LaunchedEffect(s.location) { location.configure(s.location) }
    // запуск в «Автомобиле» — сразу ведём за местом
    LaunchedEffect(Unit) {
        if (s.profile == osmand.app.AppProfile.MOVING && s.location.kind != osmand.app.location.LocationKind.OFF) screen.following = true
    }
    val st by location.state.collectAsState()
    val px = LocalDensity.current.density
    val fix = st.fix
    LaunchedEffect(fix, st.status, px) {
        if (fix == null || st.status == osmand.app.location.LocationStatus.OFF) { map.setLocation(null); return@LaunchedEffect }
        val moving = st.status == osmand.app.location.LocationStatus.OK && fix.bearing != null
        map.setLocation(osmand.bridge.LocationMarker(
            fix.lat, fix.lon, fix.bearing?.toFloat()?.takeIf { moving }, fix.accuracy,
            MarkerIcons.locationDot((22 * px).toInt()), MarkerIcons.locationArrow((34 * px).toInt()),
        ))
    }
    LaunchedEffect(fix, screen.following, s.mapOrientation, s.markerLow, s.autoZoom) {
        if (!screen.following || fix == null) return@LaunchedEffect
        val az = when (s.mapOrientation) {
            osmand.app.MapOrientation.BEARING -> fix.bearing?.toFloat()
            osmand.app.MapOrientation.NORTH -> 0f
        }
        val zoom = if (s.autoZoom) fix.speed?.let { autoZoomFor(it) } else null
        map.follow(fix.lat, fix.lon, az, zoom, s.markerLow)
    }
    // экран не гаснет, пока карта ведётся за местом (systemd-inhibit, на macOS caffeinate)
    val keepOn = s.keepScreenOn && screen.following && st.status != osmand.app.location.LocationStatus.OFF
    androidx.compose.runtime.DisposableEffect(keepOn) {
        val proc = if (keepOn) runCatching {
            if (AppPaths.isMac) ProcessBuilder("caffeinate", "-di", "-w", ProcessHandle.current().pid().toString()).start()
            else ProcessBuilder("systemd-inhibit", "--what=idle:sleep", "--who=Rumb", "--why=Карта ведётся за местом",
                // держится, пока жив процесс приложения: при падении или жёстком выходе не остаётся висеть
                "--mode=block", "tail", "--pid=${ProcessHandle.current().pid()}", "-f", "/dev/null").redirectErrorStream(true).start()
        }.getOrNull() else null
        onDispose { proc?.destroy() }
    }
}

/**
 * Запись трека: фильтры из настроек, автозапуск в «В движении», линия записи на карте
 * (не чаще раза в 2 с — запись растёт каждые несколько секунд).
 */
@Composable
private fun RecordingOnMap(record: osmand.app.record.RecordService, map: MapController, s: AppSettings) {
    LaunchedEffect(s.record) { record.config = s.record }
    LaunchedEffect(s.profile, s.recordAutoStart) {
        if (s.recordAutoStart && s.profile == osmand.app.AppProfile.MOVING && s.location.kind != osmand.app.location.LocationKind.OFF
            && !record.state.value.active) record.start()
    }
    val st by record.state.collectAsState()
    val px = LocalDensity.current.density
    LaunchedEffect(st.revision, px) {
        delay(300)
        val lines = st.segments.filter { it.size >= 2 }.mapIndexed { i, seg ->
            osmand.bridge.MapTrackLine(i + 1, IntArray(seg.size) { osmand.bridge.MercatorMath.x31(seg[it].lon) },
                IntArray(seg.size) { osmand.bridge.MercatorMath.y31(seg[it].lat) }, osmand.app.ui.RECORDING_COLOR, 5f * px)
        }
        map.setLayer("recording", lines, emptyList(), osmand.bridge.LayerOrder.RECORDING)
        delay(1700)
    }
}

/** Автомасштаб по скорости (м/с), как ступени OsmAnd: пешком — 17, город — 16, трасса — 14–13. */
private fun autoZoomFor(speed: Double): Float = when {
    speed < 2 -> 17f
    speed < 8 -> 16f
    speed < 17 -> 15f
    speed < 25 -> 14f
    else -> 13f
}

/** Свои точки и треки на карте: следуют за данными, видимостью и масштабом интерфейса. */
/**
 * Места на любом масштабе — все или выбранных типов: ищутся в картах в видимой области (после остановки
 * карты) и рисуются своими значками поверх карты.
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
private fun PoiLayerOnMap(poi: osmand.app.search.PoiService, places: PlacesController, maps: MapsManager, map: MapController, s: AppSettings) {
    val installed by maps.active.collectAsState()
    val files = remember(installed) { installed.filter { it.kind == osmand.bridge.maps.MapKind.MAP }.map { it.file } }
    val px = LocalDensity.current.density
    val sets = if (s.poiLayerOn) s.poiLayer else emptySet()
    val all = s.anyZoom && osmand.app.ui.QuickToggle.MAP_POI.isOn(s)
    LaunchedEffect(sets, all, files, s.placeSets) {
        if (!all && sets.isEmpty()) { poi.clear(); return@LaunchedEffect }
        map.camera.debounce(500).collect { cam ->
            map.visibleArea { b -> if (b != null) poi.query(b.minLat, b.minLon, b.maxLat, b.maxLon, sets, files, allAtZoom = if (all) cam.zoom.toInt() else null, sets = s.placeSets) }
        }
    }
    val st by poi.state.collectAsState()
    val data by places.data.collectAsState()
    LaunchedEffect(st.hits, px, s.ownMarks, if (osmand.app.OwnMark.HIDE_DUPES in s.ownMarks && s.showPoints) data.revision else -1) {
        val marks = s.ownMarks
        val invert = osmand.app.OwnMark.INVERT_POI in marks
        val size = ((if (invert) 19 else 22) * px).toInt()
        val look = when {
            invert -> osmand.app.places.MarkerIcons.Look.INVERTED
            osmand.app.OwnMark.BOLD_OWN in marks -> osmand.app.places.MarkerIcons.Look.FLAT
            else -> osmand.app.places.MarkerIcons.Look.NORMAL
        }
        val dots = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            // свои точки по клеткам ~30 м: место слоя рядом со своей точкой не рисуем
            val own = if (osmand.app.OwnMark.HIDE_DUPES in marks && s.showPoints) data.points.mapTo(HashSet()) { cell(it.lat, it.lon) } else emptySet()
            fun dupe(lat: Double, lon: Double): Boolean {
                if (own.isEmpty()) return false
                val (a, b) = cell(lat, lon)
                for (da in -1..1) for (db in -1..1) if ((a + da) to (b + db) in own) {
                    if (data.points.any { p -> kotlin.math.abs(p.lat - lat) < 0.0003 && kotlin.math.abs(p.lon - lon) < 0.0003 / kotlin.math.cos(Math.toRadians(lat)) }) return true
                    return false
                }
                return false
            }
            st.hits.filter { (h, _) -> !dupe(h.lat, h.lon) }.mapIndexed { i, (h, p) ->
                val icon = osmand.app.places.MarkerIcons.poiIcon(h.icon, h.category?.let { "${it}_${h.subtype}" }, h.subtype)
                osmand.bridge.MapPointMarker(900000 + i, h.lat, h.lon, osmand.app.places.MarkerIcons.marker(icon, p?.color ?: osmand.app.search.PoiPreset.OTHER_COLOR, "circle", size, look))
            }
        }
        map.setLayer("poi", emptyList(), dots, osmand.bridge.LayerOrder.POI)
    }
}

/** Трек, раскрашенный по высоте, уклону или скорости (не больше ~6000 точек на сегмент); нет данных — null. */
private suspend fun coloredTrack(places: PlacesController, id: String, how: osmand.app.TrackColoring, widthPx: Float): List<osmand.bridge.MapTrackLine>? {
    val p = places.profile(id) ?: return null
    val v = when (how) {
        osmand.app.TrackColoring.ELEVATION -> p.smoothEle()
        osmand.app.TrackColoring.SLOPE -> p.slope()
        osmand.app.TrackColoring.SPEED -> p.speed()
        else -> return null
    }
    val finite = v.filter { !it.isNaN() }.sorted()
    if (finite.isEmpty()) return null
    // уклон — симметрично (−20…+20 %), прочее — 5-й…95-й процентиль, чтобы выбросы не съедали шкалу
    val (lo, hi) = if (how == osmand.app.TrackColoring.SLOPE) -20.0 to 20.0
        else finite[(finite.size * 0.05).toInt()] to finite[((finite.size - 1) * 0.95).toInt()]
    val ends = p.segStart.toList() + p.size
    return (0 until ends.size - 1).mapNotNull { k ->
        val a = ends[k]; val b = ends[k + 1]
        if (b - a < 2) return@mapNotNull null
        val step = maxOf(1, (b - a) / 6000)
        val idx = (a until b step step).toMutableList().also { if (it.last() != b - 1) it += b - 1 }
        osmand.bridge.MapTrackLine(700000 + k,
            IntArray(idx.size) { osmand.bridge.MercatorMath.x31(p.lon[idx[it]]) }, IntArray(idx.size) { osmand.bridge.MercatorMath.y31(p.lat[idx[it]]) },
            0xFF000000.toInt(), widthPx, colors = IntArray(idx.size) { osmand.model.gpx.TrackProfile.gradient(v[idx[it]], lo, hi) },
            outlineArgb = 0xE0202020.toInt())
    }
}

/** Клетка ~30 м для поиска своих точек рядом. */
private fun cell(lat: Double, lon: Double): Pair<Int, Int> = (lat / 0.0003).toInt() to (lon / 0.0004).toInt()

@Composable
private fun PlacesOnMap(places: PlacesController, map: MapController, s: AppSettings, screen: ScreenState) {
    val data by places.data.collectAsState()
    val px = LocalDensity.current.density
    // с какого масштаба показывать точки: перерисовываем только при переходе порога
    val camera by map.camera.collectAsState()
    val zoomOk = s.anyZoom || camera.zoom >= s.pointsMinZoom
    val ownLook = if (osmand.app.OwnMark.BOLD_OWN in s.ownMarks) MarkerIcons.Look.BOLD else MarkerIcons.Look.NORMAL
    val ownPin = osmand.app.OwnMark.PIN_OWN in s.ownMarks
    LaunchedEffect(data.revision, s.hiddenGroups, px, s.showPoints, s.pointStatuses, s.pointSize, zoomOk, s.ownMarks, s.pointNames) {
        map.setMarkers(if (!s.showPoints || !zoomOk) emptyList() else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            places.markers(data, s.hiddenGroups, (s.pointSize * px).toInt(), s.pointStatuses, ownLook, ownPin, namePx = if (s.pointNames) 13f * px else 0f)
        })
    }
    var linesRev by remember { mutableStateOf(0) }
    LaunchedEffect(data.revision, s.visibleTracks, px, s.showTracks) {
        map.setLines(if (!s.showTracks) emptyList() else places.lines(data, s.visibleTracks, 5f * px))
        linesRev++
    }
    // выбранный трек — поверх остальных, толще и с тёмной обводкой
    val selTrack = (screen.places.trackId ?: screen.places.focus?.takeIf { id -> screen.places.pointId == null && data.tracks.any { it.id == id } })
        ?.takeIf { screen.panel == Panel.MY_PLACES }
    // в «Разборе данных» на вкладке «Треки» — выбранные треки (план и запись по нему)
    val cleanupTracks = screen.cleanup.tracksShown.takeIf { screen.panel == Panel.VISITS && screen.cleanup.tab == 4 }.orEmpty()
    LaunchedEffect(selTrack, cleanupTracks, linesRev, px, s.trackColoring) {
        val colored = if (selTrack != null && s.trackColoring != osmand.app.TrackColoring.NONE) coloredTrack(places, selTrack, s.trackColoring, 8f * px) else null
        val lines = colored ?: (listOfNotNull(selTrack) + cleanupTracks).flatMap { places.shownTrackLines(it) }.map {
            osmand.bridge.MapTrackLine(it.id, it.x31, it.y31, it.argb, maxOf(8f * px, it.widthPx * 1.4f), outlineArgb = 0xE0202020.toInt())
        }
        // начало и конец — понятными значками: зелёный «▶» и клетчатый финиш
        val ends = (listOfNotNull(selTrack) + cleanupTracks).withIndex().flatMap { (k, id) ->
            val ls = places.shownTrackLines(id).filter { it.x31.isNotEmpty() }
            val a = ls.firstOrNull() ?: return@flatMap emptyList()
            val b = ls.last()
            val size = (22 * px).toInt()
            listOf(
                osmand.bridge.MapPointMarker(980000 + 2 * k + 1, osmand.bridge.MercatorMath.lat(b.y31.last()), osmand.bridge.MercatorMath.lon(b.x31.last()),
                    osmand.app.places.MarkerIcons.trackFinish(size)),
                osmand.bridge.MapPointMarker(980000 + 2 * k, osmand.bridge.MercatorMath.lat(a.y31[0]), osmand.bridge.MercatorMath.lon(a.x31[0]),
                    osmand.app.places.MarkerIcons.trackStart(size)),
            )
        }
        map.setLayer("selected-track", lines, ends, osmand.bridge.LayerOrder.SELECTED_TRACK)
    }
    LaunchedEffect(s.visits) { places.visitConfig = s.visits }
    LaunchedEffect(s.sharedRepos) { places.setSharedRepos(s.sharedRepos) }
    LaunchedEffect(s.newPointStatus) { screen.places.newStatus = s.newPointStatus }
    // выбранная точка или новая, ещё не сохранённая; в поиске — найденное место
    val selected = (screen.places.draft ?: screen.places.pointId?.let { id -> data.points.firstOrNull { it.id == id } ?: data.ignored?.points?.firstOrNull { it.id == id } })
        ?.takeIf { screen.panel == Panel.MY_PLACES }
    val found = screen.search.selected?.takeIf { screen.panel == Panel.SEARCH }
    // в «Был тут?» — точка из выбранного предложения
    val visit = screen.visits.shown?.takeIf { screen.panel == Panel.VISITS && screen.cleanup.tab == 0 }?.let { v -> data.points.firstOrNull { it.id == v.pointId } }
    // в «Стоянках» — место выбранной стоянки
    val stop = screen.cleanup.stopShown?.takeIf { screen.panel == Panel.VISITS && screen.cleanup.tab == 3 }
    // показанная из списка точек (без карточки) — только кольцо, тащить её нельзя
    val focused = screen.places.focus?.takeIf { selected == null && screen.places.trackId == null && screen.panel == Panel.MY_PLACES }?.let { id -> data.points.firstOrNull { it.id == id } }
    // у булавок кольцо — вокруг головки, а не на острие (как в MarkerIcons.render: головка на 0.95 размера выше)
    val ringLift = if (ownPin) (s.pointSize * px * 0.95f).toInt() else 0
    // выбранную точку можно тащить мышью; пока не сохранили — кольцо на новом месте и пунктир от старого
    val moved = screen.places.moved?.takeIf { selected != null }
    LaunchedEffect(selected?.id, selected?.lat, selected?.lon, moved) {
        map.grabPoint = selected?.let { moved ?: (it.lat to it.lon) }
        val sel = selected
        map.setLayer("point-move", if (sel == null || moved == null) emptyList() else listOf(osmand.bridge.MapTrackLine(995000,
            intArrayOf(osmand.bridge.MercatorMath.x31(sel.lon), osmand.bridge.MercatorMath.x31(moved.second)),
            intArrayOf(osmand.bridge.MercatorMath.y31(sel.lat), osmand.bridge.MercatorMath.y31(moved.first)),
            0xE02E6B4F.toInt(), 3f, dashPx = doubleArrayOf(8.0, 6.0))), emptyList(), osmand.bridge.LayerOrder.TARGETS)
    }
    // в «Дублях» — обе точки выбранной пары поверх всего (их группа может быть скрыта на карте)
    val dupes = screen.cleanup.dupShown?.takeIf { screen.panel == Panel.VISITS && screen.cleanup.tab == 1 }
    val dupFocus = dupes?.toList()?.firstOrNull { it.id == screen.cleanup.dupFocus }
    LaunchedEffect(dupes, px, data.revision, s.pointSize, s.ownMarks) {
        val dots = dupes?.toList().orEmpty().mapIndexed { i, p ->
            osmand.bridge.MapPointMarker(996000 + i, p.lat, p.lon, places.markerIcon(data, p, (s.pointSize * px).toInt(), ownLook, ownPin))
        }
        map.setLayer("cleanup-dupes", emptyList(), dots, osmand.bridge.LayerOrder.TARGETS)
    }
    LaunchedEffect(selected?.id, selected?.lat, selected?.lon, moved, focused, found, visit?.id, stop, dupFocus?.id, px, ringLift) {
        when {
            selected != null -> (moved ?: (selected.lat to selected.lon)).let { (la, lo) ->
                map.setHighlight(la, lo, MarkerIcons.ring((44 * px).toInt(), 0xFF2E6B4F.toInt(), if (moved != null) 0 else ringLift))
            }
            focused != null -> map.setHighlight(focused.lat, focused.lon, MarkerIcons.ring((44 * px).toInt(), 0xFF2E6B4F.toInt(), ringLift))
            visit != null -> map.setHighlight(visit.lat, visit.lon, MarkerIcons.ring((44 * px).toInt(), 0xFFD84315.toInt(), ringLift))
            found != null -> map.setHighlight(found.lat, found.lon, MarkerIcons.pin((30 * px).toInt(), 0xFFD84315.toInt()))
            stop != null -> map.setHighlight(stop.first, stop.second, MarkerIcons.pin((30 * px).toInt(), 0xFFD84315.toInt()))
            dupFocus != null -> map.setHighlight(dupFocus.lat, dupFocus.lon, MarkerIcons.ring((44 * px).toInt(), 0xFFD84315.toInt(), ringLift))
            else -> map.setHighlight(null, null, null)
        }
    }
}
