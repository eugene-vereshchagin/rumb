package osmand.bridge

import net.osmand.core.jni.ElevationConfiguration
import net.osmand.core.jni.GeoTiffCollection
import net.osmand.core.jni.HeightRasterMapLayerProvider
import net.osmand.core.jni.HillshadeRasterMapLayerProvider
import net.osmand.core.jni.IMapLayerProvider
import net.osmand.core.jni.MapLayerConfiguration
import net.osmand.core.jni.SlopeRasterMapLayerProvider
import net.osmand.core.jni.SqliteHeightmapTileProvider
import net.osmand.core.jni.AreaI
import net.osmand.core.jni.AtlasMapRendererConfiguration
import net.osmand.core.jni.IMapRenderer
import net.osmand.core.jni.MapObjectsSymbolsProvider
import net.osmand.core.jni.MapPresentationEnvironment
import net.osmand.core.jni.MapPresentationEnvironment.LanguagePreference
import net.osmand.core.jni.MapPrimitivesProvider
import net.osmand.core.jni.MapPrimitiviser
import net.osmand.core.jni.MapRasterLayerProvider_Software
import net.osmand.core.jni.MapRendererClass
import net.osmand.core.jni.MapRendererSetupOptions
import net.osmand.core.jni.MapStylesCollection
import net.osmand.core.jni.ObfMapObjectsProvider
import net.osmand.core.jni.ObfsCollection
import net.osmand.core.jni.OsmAndCore
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QStringStringHash
import net.osmand.core.jni.ZoomLevel
import net.osmand.core.jni.FColorRGB
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL12.GL_BGRA
import org.lwjgl.opengl.GL30.*
import org.lwjgl.opengl.GL32.*
import java.io.File
import osmand.bridge.maps.MapFolders
import java.nio.ByteBuffer

/**
 * Подписи на карте — как «Язык карты» в OsmAnd: язык ([locale], пусто — местные названия),
 * «латиница, если нет названия» и «показывать местные названия» (MapRenderRepositories).
 */
data class MapLabels(
    val locale: String = "ru",
    val transliterate: Boolean = false,
    val showLocal: Boolean = false,
) {
    val preference: LanguagePreference
        get() = when {
            locale.isEmpty() -> LanguagePreference.NativeOnly
            !transliterate && !showLocal -> LanguagePreference.LocalizedOrNative
            showLocal && !transliterate -> LanguagePreference.LocalizedAndNative
            showLocal -> LanguagePreference.LocalizedOrTransliteratedAndNative
            else -> LanguagePreference.LocalizedOrTransliterated
        }
}

/**
 * Вид карты: стиль, его настройки (уже в виде для ядра, см. [osmand.bridge.style.styleSettingsFor]),
 * подписи, увеличение карты и размер текста (MAP_DENSITY и TEXT_SCALE в OsmAnd).
 */
data class MapLook(
    val style: String = "default",
    val styleSettings: Map<String, String> = emptyMap(),
    val labels: MapLabels = MapLabels(),
    val magnifier: Float = 1f,
    val textScale: Float = 1f,
    /** Плотность экрана (масштаб интерфейса): размер тайла, подписей и значков, как density в OsmAnd. */
    val density: Float = 1f,
)

/** Положение камеры. */
data class Camera(
    val lat: Double,
    val lon: Double,
    val zoom: Float,
    val azimuth: Float = 0f,
    val elevation: Float = 90f,
)

/**
 * Куда читать кадр, минуя массивы JVM: память интерфейса (например, пиксели Skia-картинки).
 * Кадр рисуется, только когда [canAccept]: интерфейс показал предыдущий и буфер свободен —
 * иначе кадры, которых никто не увидит, зря гоняли бы 32 МБ на кадр 4K.
 */
interface FrameTarget {
    /** Можно рисовать следующий кадр (предыдущий уже показан). */
    fun canAccept(): Boolean
    /** Адрес памяти под кадр width×height BGRA, строки сверху вниз (width*4 байт на строку). */
    fun acquire(width: Int, height: Int): Long
}

/**
 * Кадр карты: пиксели BGRA (порядок байт экранных картинок Skia на x86), строки сверху вниз.
 * Такой кадр интерфейс рисует простым копированием, без пересчёта каждого пикселя.
 */
class MapFrame(
    val width: Int,
    val height: Int,
    /** Пиксели; пусто, если кадр прочитан прямо в [FrameTarget]. */
    val bgra: ByteArray,
    val renderMs: Double,
    val readbackMs: Double,
    val idle: Boolean,
    /**
     * Ядро в покое, кадр нужен только ради обновления символов после правки слоёв ([idle] ещё false):
     * следующий хватит через интервал обновления символов, а не сразу.
     */
    val settlingOnly: Boolean,
    val frameNo: Long,
    val camera: Camera,
    /** Метров в экранном пикселе в центре карты (для масштабной линейки). */
    val metersPerPixel: Double,
) {
    /** Цвет пикселя 0xRRGGBB (для отладочных снимков). */
    fun rgb(x: Int, y: Int): Int {
        val i = (y * width + x) * 4
        return ((bgra[i + 2].toInt() and 255) shl 16) or ((bgra[i + 1].toInt() and 255) shl 8) or (bgra[i].toInt() and 255)
    }
}

/**
 * Сессия отрисовки нового ядра OsmAnd в свой framebuffer.
 * Все методы вызывать из одного потока, в котором текущий [EglOffscreenContext].
 */
class MapRenderSession(
    mapsDir: File,
    look: MapLook = MapLook(),
    /** Папка стилей OsmAnd (*.render.xml); без неё — только встроенный в ядро default. */
    stylesDir: File? = null,
    private val symbols: Boolean = true,
    /** Выключенные карты (имена папок). */
    private var mapsOff: Set<String> = emptySet(),
    /** Папка кэша индексов карт. */
    private val indexCacheDir: File = DEFAULT_INDEX_CACHE,
) : AutoCloseable {

    val tileSizePx: Float get() = 256f * look.density

    // Ссылки на объекты ядра держим, чтобы сборщик мусора не освободил их раньше рендерера.
    // Заменённые наборы поставщиков тоже не отпускаем: рендерер может ещё доделывать их задачи.
    private val styles = MapStylesCollection()
    private var obfs = ObfsCollection()
    private var providers: Providers
    /** Карты со своим стилем: у каждой свой набор поставщиков, рисуются над слоями. */
    private var ownObfs: List<Pair<String, ObfsCollection>> = emptyList()
    private var own: List<Providers> = emptyList()
    private val retired = ArrayList<Any>()
    // слои над картой, снизу вверх (см. setLayers)
    private var layers: List<MapLayer> = emptyList()
    private var mapLabels = true
    private var layerCache: File? = null
    private var layersOffline = false
    private class Tiles(val provider: OnlineTileProvider, val proxy: IMapLayerProvider)
    private val tiles = HashMap<TileSource, Tiles>()

    private val setupOptions = MapRendererSetupOptions()
    private val frameRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    private val frameRequestCallback = object : MapRendererSetupOptions.IFrameUpdateRequestCallback() {
        // вызывается из потоков ядра: только флаг, ничего не бросать
        override fun method(mapRenderer: IMapRenderer?) {
            frameRequested.set(true)
            if (DEBUG_FRAMES) System.err.println("core: frame requested")
        }
    }

    val renderer: IMapRenderer

    var mapsDir: File = mapsDir
        private set
    var look: MapLook = look
        private set

    // Сколько единиц 31-битной сетки в экранном пикселе — замер по ядру после кадра (учитывает
    // увеличение карты); между кадрами пересчитывается по зуму
    private var measuredUpp = 0.0
    /** То же по поверхности: с рельефом земля ближе к камере, чем уровень моря, и выглядит крупнее. */
    private var groundUpp = 0.0
    /** Расстояние от камеры до центра карты в экранных пикселях: от масштаба и наклона не зависит. */
    private var cameraPixels = 0.0
    private var measuredZoom = 0f

    private var fbo = 0
    private var colorRb = 0
    private var depthRb = 0
    // второй буфер: в него кадр копируется с отражением по вертикали (на GPU это почти даром),
    // чтобы читать строки сразу сверху вниз
    private var flipFbo = 0
    private var flipRb = 0
    var width = 0
        private set
    var height = 0
        private set
    private var readBuffer: ByteBuffer = BufferUtils.createByteBuffer(4)
    private var initialized = false
    private var frameNo = 0L

    var target31: PointI = PointI(MercatorMath.x31(44.8015), MercatorMath.y31(41.6941))
        private set
    var zoom: Float = 12f
        private set
    var azimuth: Float = 0f
        private set
    var elevation: Float = 90f
        private set

    private class Providers(
        val env: MapPresentationEnvironment,
        val primitiviser: MapPrimitiviser,
        val objects: ObfMapObjectsProvider,
        val primitives: MapPrimitivesProvider,
        val symbols: MapObjectsSymbolsProvider,
        val raster: MapRasterLayerProvider_Software,
    )

    init {
        if (stylesDir != null && stylesDir.isDirectory) {
            val catalog = osmand.bridge.style.MapStyles(stylesDir)
            (catalog.addonFiles + catalog.styleFilesForCore).forEach { styles.addStyleFromFile(it.absolutePath) }
        }
        loadObfs()
        providers = buildProviders()
        own = buildOwn()
        renderer = OsmAndCore.createMapRenderer(MapRendererClass.AtlasMapRenderer_OpenGL2plus)
            ?: error("Нет рендерера AtlasMapRenderer_OpenGL2plus")
        setupOptions.gpuWorkerThreadEnabled = false
        // Ядро само просит кадр, когда в фоне что-то догрузилось (символы слоёв, тайлы):
        // без этого новый значок на стоящей карте появился бы только при её сдвиге.
        // Как в Android (MapRendererView.RenderRequestCallback); ссылка держится сильной.
        frameRequestCallback.swigReleaseOwnership()
        setupOptions.setFrameUpdateRequestCallback(frameRequestCallback.binding)
        check(renderer.setup(setupOptions)) { "renderer.setup" }
        // По умолчанию 0: символы слоёв обновляются только при движении камеры.
        // OsmAnd (MapViewWithLayers) ставит интервал, чтобы они обновлялись и на стоящей карте.
        renderer.setSymbolsUpdateInterval(SYMBOLS_UPDATE_INTERVAL_MS)
        applyTileSize()
        renderer.setAzimuth(azimuth)
        renderer.setElevationAngle(elevation)
        renderer.setTarget(target31)
        renderer.setZoom(zoom)
        attachProviders()
        applyLookToRenderer()
    }

    /** Включённые карты: обычные — одним набором, карты со своим стилем — каждая своим. */
    private fun loadObfs() {
        val (styled, plain) = MapFolders.folders(mapsDir, mapsOff).filter { MapFolders.obfs(it).isNotEmpty() }
            .partition { it != mapsDir && MapFolders.styleOf(it) != null }
        indexCacheDir.mkdirs()
        obfs = collection("maps", plain)
        ownObfs = styled.map { folder ->
            // ядро различает стили по имени файла, а в разных папках они могут называться одинаково
            val name = "own ${folder.name}"
            val copy = File(indexCacheDir, name + MapFolders.STYLE)
            // через свой временный файл: рядом может работать вторая программа с тем же кэшем
            runCatching {
                val tmp = File.createTempFile("style", ".tmp", indexCacheDir)
                MapFolders.styleOf(folder)!!.copyTo(tmp, overwrite = true)
                java.nio.file.Files.move(tmp.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            styles.addStyleFromFile(copy.absolutePath, false)
            name to collection(name, listOf(folder))
        }
    }

    /** Набор из папок целиком: на отдельных файлах (`addFile`) ядро падает — кэш индексов оно заводит лишь для папок. */
    private fun collection(name: String, folders: List<File>) = ObfsCollection().apply {
        val cache = File(indexCacheDir, "$name.cache")
        // ядро узнаёт файл в кэше по имени и размеру; карту могли пересобрать
        if (folders.any { d -> MapFolders.obfs(d).any { it.lastModified() > cache.lastModified() } }) cache.delete()
        setIndexCacheFile(cache.absolutePath)
        folders.forEach { addDirectory(it.absolutePath, false) }
    }

    private fun buildOwn() = ownObfs.map { (style, files) -> buildProviders(style, files, background = false) }

    private fun reloadObfs() {
        retired += obfs
        retired.add(ownObfs)
        loadObfs()
        replaceProviders()
    }

    /** Включить и выключить карты: [off] — имена папок выключенных. */
    fun setMapsOff(off: Set<String>) {
        if (off == mapsOff) return
        mapsOff = off
        reloadObfs()
    }

    private fun buildProviders(styleName: String = look.style, obfs: ObfsCollection = this.obfs, background: Boolean = true): Providers {
        val style = styles.getResolvedStyleByName(styleName)
            ?: styles.getResolvedStyleByName(look.style) ?: styles.getResolvedStyleByName("default") ?: error("Стиль default не найден")
        val env = MapPresentationEnvironment(style, look.density, look.magnifier, look.textScale)
        env.setLocaleLanguageId(look.labels.locale.ifEmpty { "en" })
        env.setLanguagePreference(look.labels.preference)
        val hash = QStringStringHash()
        look.styleSettings.forEach { (k, v) -> hash.set(k, v) }
        env.setSettings(hash)
        val primitiviser = MapPrimitiviser(env)
        val objects = ObfMapObjectsProvider(obfs)
        // Как MapRendererContext.getRasterTileSize в OsmAnd
        val m = look.magnifier
        val rasterTileSize = (tileSizePx * (if (m > 2f) 2f else minOf(m, 1f))).toInt()
        // карта поверх других: без заливки суши и воды, иначе закроет всё под собой
        val primitives = if (background) MapPrimitivesProvider(objects, primitiviser, rasterTileSize.toLong())
            else MapPrimitivesProvider(objects, primitiviser, rasterTileSize.toLong(), MapPrimitivesProvider.Mode.WithoutSurface)
        val symbolsProvider = MapObjectsSymbolsProvider(primitives, rasterTileSize.toFloat())
        val raster = MapRasterLayerProvider_Software(primitives, background)
        return Providers(env, primitiviser, objects, primitives, symbolsProvider, raster)
    }

    private fun attachProviders() {
        if (symbols && mapLabels) renderer.addSymbolsProvider(providers.symbols)
        renderer.setMapLayerProvider(0, providers.raster)
        own.forEachIndexed { i, p ->
            if (symbols) renderer.addSymbolsProvider(p.symbols)
            renderer.setMapLayerProvider(OWN_LAYER + i, p.raster)
        }
        overlays?.reattach()
    }

    /**
     * Слои над картой, снизу вверх. Сама карта — всегда под ними (видна там, где тайла нет),
     * подписи, значки и свои точки — над ними. [cacheDir] — тайлы на диске, [offline] — ничего не качать.
     */
    fun setLayers(list: List<MapLayer>, cacheDir: File, offline: Boolean) {
        val old = layers
        val same = cacheDir == layerCache && old.map { it.copy(opacity = 1f) } == list.map { it.copy(opacity = 1f) }
        layers = list; layerCache = cacheDir; layersOffline = offline
        tiles.values.forEach { it.provider.offline = offline }
        if (same) list.forEachIndexed { i, l -> if (l.opacity != old[i].opacity) setOpacity(i, l) } else applyLayers(old.size)
    }

    /** Подписи и значки карты; не нужны, когда её закрывает слой со своими названиями. Сама карта остаётся под слоями. */
    fun setMapLabels(on: Boolean) {
        if (on == mapLabels) return
        mapLabels = on
        replaceProviders()
    }

    private fun setOpacity(i: Int, l: MapLayer) {
        renderer.setMapLayerConfiguration(FIRST_LAYER + i, MapLayerConfiguration().apply { setOpacityFactor(l.opacity) })
    }

    private fun applyLayers(was: Int) {
        for (i in 0 until maxOf(was, layers.size)) renderer.resetMapLayerProvider(FIRST_LAYER + i)
        val used = layers.mapNotNull { it.tiles }.toSet()
        tiles.keys.filter { it !in used }.forEach { k -> retired += tiles.remove(k)!!.also { it.provider.close() } }
        layers.forEachIndexed { i, l ->
            val p = l.tiles?.let(::tilesFor) ?: l.terrain?.let(::terrainLayer) ?: return@forEachIndexed
            renderer.setMapLayerProvider(FIRST_LAYER + i, p)
            setOpacity(i, l)
        }
    }

    private fun tilesFor(src: TileSource): IMapLayerProvider? {
        val cache = layerCache ?: return null
        return tiles.getOrPut(src) {
            val prov = OnlineTileProvider(src, cache, layersOffline)
            Tiles(prov, prov.instantiateProxy(true).also { prov.swigReleaseOwnership() })
        }.proxy
    }

    /** Цветной слой по файлам высот (как TerrainLayer.createGeoTiffLayerProvider). */
    private fun terrainLayer(kind: TerrainOverlay): IMapLayerProvider? {
        val pal = terrain.paletteDir ?: return null
        if (terrainCache == null) return null
        val geo = geoTiffs()
        fun f(name: String) = File(pal, name).absolutePath
        val layer: IMapLayerProvider = when (kind) {
            TerrainOverlay.HILLSHADE -> HillshadeRasterMapLayerProvider(geo, f("hillshade_main_default.txt"), f("hillshade_color_default.txt"))
            TerrainOverlay.SLOPE -> SlopeRasterMapLayerProvider(geo, f("slope_default.txt"))
            TerrainOverlay.HEIGHT -> HeightRasterMapLayerProvider(geo, f("height_altitude_default.txt"))
        }
        retired += layer
        return layer
    }

    // Рельеф: объёмный (поставщик высот) и цветной слой по файлам высот
    private var terrain = Terrain()
    private var terrainCache: File? = null
    private var geoTiffs: GeoTiffCollection? = null
    private var geoTiffsDir: File? = null

    /** Файлы высот всех карт, и выключенных тоже: у рельефа свой выключатель; при смене папки — новый набор (старый не отпускаем). */
    private fun geoTiffs(): GeoTiffCollection {
        val dir = mapsDir
        geoTiffs?.let { if (dir == geoTiffsDir) return it; retired += it }
        return GeoTiffCollection().also { c ->
            terrainCache?.let { it.mkdirs(); c.setLocalCache(it.absolutePath) }
            MapFolders.folders(dir).filter { MapFolders.heights(it).isNotEmpty() }.forEach { c.addDirectory(it.absolutePath, false) }
            geoTiffs = c
            geoTiffsDir = dir
        }
    }

    /** Включить или поменять рельеф; [cacheDir] — кэш тайлов высот ядра. */
    fun setTerrain(t: Terrain, cacheDir: File) {
        if (t == terrain && cacheDir == terrainCache && geoTiffs != null) return
        terrain = t
        terrainCache = cacheDir
        applyTerrain()
    }

    private fun applyTerrain() {
        val t = terrain
        if (terrainCache == null) return
        val geo = if (t.relief) geoTiffs() else null
        // объёмный рельеф (как MapRendererContext.recreateHeightmapProvider в OsmAnd)
        if (t.relief && geo != null) {
            val provider = SqliteHeightmapTileProvider(geo, renderer.elevationDataTileSize.toLong())
            retired += provider
            renderer.setElevationDataProvider(provider)
            val cfg = ElevationConfiguration()
            if (t.shadows) cfg.setVisualizationAlpha(0.6f) else cfg.setVisualizationStyle(ElevationConfiguration.VisualizationStyle.None)
            cfg.setZScaleFactor(t.exaggeration)
            renderer.setElevationConfiguration(cfg)
        } else {
            renderer.resetElevationDataProvider()
        }
        if (layers.any { it.terrain != null }) applyLayers(layers.size)
    }

    // Свои слои: точки и треки (см. MapOverlays)
    private var overlays: MapOverlays? = null
    private fun overlays() = overlays ?: MapOverlays(renderer).also { overlays = it }

    fun setMarkers(list: List<MapPointMarker>) { overlays().setMarkers(list); settleSymbols() }
    fun setLines(list: List<MapTrackLine>) { overlays().setLines(list); settleSymbols() }
    fun setLayer(key: String, lines: List<MapTrackLine>, dots: List<MapPointMarker>, order: Int) {
        overlays().setLayer(key, lines, dots, order); settleSymbols()
    }
    fun setHighlight(lat: Double?, lon: Double?, ring: MarkerIcon?) { overlays().setHighlight(lat, lon, ring); settleSymbols() }
    // сдвиг готовой метки ядро применяет само; выдержка для символов — только при новой метке
    // (иначе при местоположении раз в секунду карта не успокаивалась бы никогда)
    fun setLocation(m: LocationMarker?) { if (overlays().setLocation(m)) settleSymbols() }
    fun setRegions(list: List<Pair<FloatArray, Int>>) { overlays().setRegions(list); settleSymbols() }
    fun setMeasure(lats: DoubleArray, lons: DoubleArray, argb: Int, widthPx: Float, dot: MarkerIcon?) {
        overlays().setMeasure(lats, lons, argb, widthPx, dot); settleSymbols()
    }

    fun setRoute(lines: List<Pair<DoubleArray, DoubleArray>>, straight: List<Boolean>, argb: Int, widthPx: Float,
                 pLats: DoubleArray, pLons: DoubleArray, icons: List<MarkerIcon>) {
        overlays().setRoute(lines, straight, argb, widthPx, pLats, pLons, icons); settleSymbols()
    }

    /**
     * Вести карту за местом: центр на нём, сдвинутый вниз на [offsetPx] (дорога впереди
     * видна), поворот по курсу [azimuth], если задан, и масштаб [zoom], если задан.
     */
    /**
     * Своё место — в точку экрана: середина видимой части ([leftInsetPx] — панель слева),
     * ниже на [offsetPx]. Через setMapTarget ядра: оно учитывает высоту рельефа — простой
     * setTarget ставит центр на уровень моря, и в наклоне место уезжает от центра.
     */
    fun follow(lat: Double, lon: Double, azimuth: Float?, zoom: Float?, offsetPx: Float, leftInsetPx: Float = 0f) {
        azimuth?.let { setAzimuth(it) }
        zoom?.let { setZoomLevel(it) }
        val loc = PointI(MercatorMath.x31(lon), MercatorMath.y31(lat))
        val px = PointI(((width + leftInsetPx) / 2f).toInt(), (height / 2f + offsetPx).toInt())
        if (width > 0 && height > 0 && renderer.setMapTarget(px, loc)) {
            target31 = renderer.state.target31.let { PointI(it.x, it.y) }
        } else {
            setTarget(loc.x, loc.y)
            if (offsetPx != 0f) panBy(0f, offsetPx)
        }
    }

    /**
     * Обновление символов по интервалу случается только на рисуемом кадре, а стоящая карта
     * кадров не рисует: после смены слоя рисуем ещё немного, сколько бы ядро ни считало себя готовым.
     */
    private var busyUntilNanos = 0L
    private val pixelBufs = arrayOf(ByteArray(0), ByteArray(0))
    private fun settleSymbols() { busyUntilNanos = System.nanoTime() + SYMBOLS_SETTLE_NANOS }

    /** Ядро просило кадр с прошлой проверки (сбрасывает запрос). */
    fun takeFrameRequest(): Boolean = frameRequested.getAndSet(false)

    /** Только шаг ядра (догрузка, выгрузка в видеокарту) без отрисовки кадра. Опыты. */
    fun updateOnly(): Boolean = renderer.update()
    val coreIdle: Boolean get() = renderer.isIdle

    /** Значки под точкой экрана (в радиусе [radius] пикселей): свои и объекты карты. */
    fun pickAt(px: Float, py: Float, radius: Int): List<PickedSymbol> =
        runCatching { MapPicking.pick(renderer, px.toInt(), py.toInt(), radius) }.getOrElse { emptyList() }

    /** Координаты (широта, долгота) точки экрана или null, если она вне карты (над горизонтом). */
    /** Точка экрана для места (с учётом рельефа); null — за краем экрана. */
    fun screenOf(lat: Double, lon: Double): Pair<Float, Float>? {
        val out = PointI()
        val p = PointI(MercatorMath.x31(lon), MercatorMath.y31(lat))
        if (!renderer.obtainElevatedPointFromPosition(p, out, true) && !renderer.obtainScreenPointFromPosition(p, out, true)) return null
        return out.x.toFloat() to out.y.toFloat()
    }

    /** Место под точкой экрана — на поверхности рельефа, а не на уровне моря под ней. */
    fun locate(px: Float, py: Float): Pair<Double, Double>? {
        val out = PointI()
        if (!groundAt(px.toInt(), py.toInt(), out)) return null
        return MercatorMath.lat(out.y) to MercatorMath.lon(out.x)
    }

    private fun groundAt(px: Int, py: Int, out: PointI): Boolean {
        val p = PointI(px, py)
        return (terrain.relief && renderer.getLocationFromElevatedPoint(p, out)) || renderer.getLocationFromScreenPoint(p, out)
    }

    private fun replaceProviders() {
        renderer.removeAllSymbolsProviders()
        renderer.resetMapLayerProvider(0)
        own.indices.forEach { renderer.resetMapLayerProvider(OWN_LAYER + it) }
        retired += providers
        retired.add(own)
        providers = buildProviders()
        own = buildOwn()
        attachProviders()
    }

    /** Сменить вид карты: стиль, его настройки, подписи, увеличение, размер текста. */
    fun setLook(l: MapLook) {
        if (l == look) return
        look = l
        replaceProviders()
        applyLookToRenderer()
    }

    /** Увеличение карты (как OsmAnd: сдвиг визуального зума) и цвет фона из стиля. */
    private fun applyTileSize() {
        val cfg = AtlasMapRendererConfiguration.Casts.upcastFrom(renderer.configuration)
        if (cfg.referenceTileSizeOnScreenInPixels == tileSizePx) return
        cfg.referenceTileSizeOnScreenInPixels = tileSizePx
        renderer.setConfiguration(AtlasMapRendererConfiguration.Casts.downcastTo_MapRendererConfiguration(cfg))
    }

    private fun applyLookToRenderer() {
        applyTileSize()
        renderer.setVisualZoomShift(look.magnifier - 1f)
        measuredUpp = 0.0
        groundUpp = 0.0
        val c = providers.env.getDefaultBackgroundColor(ZoomLevel.ZoomLevel10)
        renderer.setBackgroundColor(FColorRGB(c.r / 255f, c.g / 255f, c.b / 255f))
    }

    /** Сменить папку карт или перечитать её (после скачивания или удаления карты). */
    /**
     * Папка карт. Та же папка с [force] — перечитать после скачивания: [obf] — карты,
     * [heights] — файлы высот (рельеф пересоздаётся, только если они менялись).
     */
    fun setMapsDir(dir: File, force: Boolean = false, obf: Boolean = true, heights: Boolean = true) {
        val same = dir == mapsDir
        if (same && !force) return
        mapsDir = dir
        if (!same || obf) {
            reloadObfs()
        }
        if (!same || heights) {
            geoTiffs?.let { retired += it }
            geoTiffs = null
            this.heights?.let { retired += it }
            this.heights = null
            applyTerrain()
        }
    }

    fun resize(w: Int, h: Int) {
        if (w == width && h == height || w <= 0 || h <= 0) return
        width = w
        height = h
        if (fbo == 0) {
            fbo = glGenFramebuffers()
            colorRb = glGenRenderbuffers()
            depthRb = glGenRenderbuffers()
            flipFbo = glGenFramebuffers()
            flipRb = glGenRenderbuffers()
        }
        glBindRenderbuffer(GL_RENDERBUFFER, flipRb)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, w, h)
        glBindFramebuffer(GL_FRAMEBUFFER, flipFbo)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, flipRb)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "FBO отражения не готов" }
        glBindRenderbuffer(GL_RENDERBUFFER, colorRb)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8, w, h)
        glBindRenderbuffer(GL_RENDERBUFFER, depthRb)
        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, w, h)
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, colorRb)
        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, depthRb)
        check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "FBO не готов" }
        readBuffer = BufferUtils.createByteBuffer(w * h * 4)
        renderer.setWindowSize(PointI(w, h))
        renderer.setViewport(AreaI(0, 0, h, w))
        if (!initialized) {
            check(renderer.initializeRendering(true)) { "initializeRendering" }
            initialized = true
        }
    }

    fun setTarget(x31: Int, y31: Int) {
        target31 = PointI(x31, y31)
        renderer.setTarget(target31)
    }

    fun setLatLon(lat: Double, lon: Double) = setTarget(MercatorMath.x31(lon), MercatorMath.y31(lat))

    fun setCamera(c: Camera) {
        setLatLon(c.lat, c.lon)
        setZoomLevel(c.zoom)
        setAzimuth(c.azimuth)
        setElevationAngle(c.elevation)
    }

    val camera: Camera
        get() = Camera(MercatorMath.lat(target31.y), MercatorMath.lon(target31.x), zoom, azimuth, elevation)

    /**
     * Сдвиг карты на (dx, dy) экранных пикселей — как при перетаскивании мышью.
     * С учётом поворота карты; при наклоне сдвиг приблизительный.
     */
    /** Единиц 31-битной сетки в экранном пикселе при текущем зуме. */
    fun unitsPerPixel(): Double = if (groundUpp > 0) groundUpp * MercatorMath.scale(measuredZoom) / MercatorMath.scale(zoom) else flatUnitsPerPixel()

    /** Масштаб на уровне моря (без рельефа совпадает с [unitsPerPixel]). */
    private fun flatUnitsPerPixel(): Double =
        if (measuredUpp > 0) measuredUpp * MercatorMath.scale(measuredZoom) / MercatorMath.scale(zoom) else plainUnitsPerPixel(zoom)

    private fun plainUnitsPerPixel(z: Float) = MercatorMath.unitsPerPixel(z, tileSizePx) / look.magnifier

    /** Каким масштабом видна поверхность в середине экрана: в горах с рельефом — крупнее [zoom]. */
    val groundZoom: Float get() = groundZoomFor(unitsPerPixel())

    /** Масштаб поверхности, при котором в пикселе [upp] единиц сетки. */
    fun groundZoomFor(upp: Double): Float = MercatorMath.zoomOf(MercatorMath.scale(zoom) * plainUnitsPerPixel(zoom) / upp)

    private var heights: Elevation? = null

    /**
     * Высота, на которой рисуется место, м (с учётом усиления рельефа); без рельефа — 0. Набор высот — свой,
     * со своим кэшем: у отрисовки другой размер тайла, и чужие тайлы в её кэше портят ядру память.
     */
    private fun drawnHeight(lat: Double, lon: Double): Double {
        val cache = terrainCache
        if (!terrain.relief || cache == null) return 0.0
        val e = heights ?: Elevation(File(cache, "points")).also { heights = it }
        e.setDir(mapsDir)
        return (e.height(lat, lon) ?: 0f).coerceAtLeast(0f).toDouble() * terrain.exaggeration
    }

    /**
     * Место — в середину видимой части (слева [leftInsetPx] закрыто панелью), поверхность — в масштабе
     * [ground]. Высоту берём из файлов: рельеф нового места ядро ещё не загрузило и считало бы её нулём.
     */
    fun showGround(lat: Double, lon: Double, ground: Float, leftInsetPx: Float = 0f) {
        val loc = PointI(MercatorMath.x31(lon), MercatorMath.y31(lat))
        // отпустить место, закреплённое ведением ([follow]): иначе смена масштаба вернёт карту к нему
        renderer.setMapTarget(PointI(-1, -1), loc)
        setTarget(loc.x, loc.y)
        val h = drawnHeight(lat, lon)
        var flat = ground
        if (h > 0) {
            // высота камеры над поверхностью в масштабе ground
            val cam = cameraPixels * plainUnitsPerPixel(ground) * MercatorMath.metersPerUnit31(lat) * Math.sin(Math.toRadians(elevation.toDouble()))
            if (cam > 0) flat = MercatorMath.zoomOf(MercatorMath.scale(ground) * cam / (cam + h))
        }
        setZoomLevel(flat)
        // дальше сдвиги в плоскости места: единиц сетки в пикселе — как у плоской карты в масштабе ground
        val upp = plainUnitsPerPixel(ground)
        val dx = leftInsetPx / 2 * upp
        // в наклоне поднятая точка видна выше своей проекции: центр — дальше от камеры
        val dy = if (elevation < 89.9f) h / Math.tan(Math.toRadians(elevation.toDouble())) / MercatorMath.metersPerUnit31(lat) else 0.0
        val a = Math.toRadians(azimuth.toDouble())
        val mx = dx * Math.cos(a) - dy * Math.sin(a)
        val my = dx * Math.sin(a) + dy * Math.cos(a)
        fun clamp(v: Double) = v.toLong().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        setTarget(clamp(loc.x - mx), clamp(loc.y - my))
        measuredUpp = 0.0; groundUpp = upp; measuredZoom = zoom
    }

    fun panBy(dxPx: Float, dyPx: Float) = panBy(dxPx, dyPx, unitsPerPixel())

    private fun panBy(dxPx: Float, dyPx: Float, upp: Double) {
        val expected = plainUnitsPerPixel(zoom)
        if (!terrain.relief && upp / expected !in 0.9..1.1) MapInputLog.anomaly("масштаб: upp=%.0f, расчётный %.0f (×%.2f), зум %.2f, замер при зуме %.2f, наклон %.1f"
            .format(upp, expected, upp / expected, zoom, measuredZoom, elevation))
        val a = Math.toRadians(azimuth.toDouble())
        val cos = Math.cos(a)
        val sin = Math.sin(a)
        // Экранный сдвиг → сдвиг на карте (поворот на азимут)
        val mx = dxPx * cos - dyPx * sin
        val my = dxPx * sin + dyPx * cos
        val x = (target31.x - mx * upp).toLong().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        val y = (target31.y - my * upp).toLong().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        setTarget(x, y)
    }

    fun setZoomLevel(z: Float) {
        zoom = z.coerceIn(MIN_ZOOM, MAX_ZOOM)
        renderer.setZoom(zoom)
    }

    /** Зум вокруг экранной точки (px, py): точка под курсором остаётся на месте. */
    fun zoomAround(newZoom: Float, px: Float, py: Float) {
        val nz = newZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        val k = 1.0 - MercatorMath.scale(zoom) / MercatorMath.scale(nz)
        // Сдвигаем центр к точке под курсором на долю k экранного расстояния
        panBy((-(px - width / 2f) * k).toFloat(), (-(py - height / 2f) * k).toFloat(), flatUnitsPerPixel())
        setZoomLevel(nz)
    }

    fun setAzimuth(deg: Float) {
        azimuth = ((deg % 360f) + 360f) % 360f
        renderer.setAzimuth(azimuth)
    }

    fun setElevationAngle(deg: Float) {
        elevation = deg.coerceIn(MIN_ELEVATION, 90f)
        renderer.setElevationAngle(elevation)
    }

    val isIdle: Boolean get() = renderer.isIdle

    /**
     * Один шаг: update + prepareFrame + renderFrame в свой framebuffer.
     * Если [readback], пиксели читаются в [MapFrame]; иначе возвращается кадр без пикселей.
     */
    /**
     * [gpuOnly] — кадр только ради шага ядра (догрузка уходит в видеокарту по кадрам): без чтения
     * и без glFinish, ждём видеокарту со сном (иначе очередь команд растёт).
     */
    fun renderFrame(readback: Boolean = true, target: FrameTarget? = null, gpuOnly: Boolean = false): MapFrame? {
        check(initialized) { "сначала resize()" }
        val t0 = System.nanoTime()
        overlays?.syncRegions(zoom)
        renderer.update()
        if (!renderer.prepareFrame()) return null
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glViewport(0, 0, width, height)
        renderer.renderFrame()
        if (gpuOnly) waitGpu() else if (target == null) glFinish() // с target ожидание — перед чтением
        val t1 = System.nanoTime()
        var pixels = EMPTY
        if (target != null) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo)
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, flipFbo)
            glBlitFramebuffer(0, 0, width, height, 0, height, width, 0, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            waitGpu()
            glBindFramebuffer(GL_READ_FRAMEBUFFER, flipFbo)
            glPixelStorei(GL_PACK_ALIGNMENT, 1)
            nglReadPixels(0, 0, width, height, GL_BGRA, GL_UNSIGNED_BYTE, target.acquire(width, height))
        } else if (readback) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo)
            glPixelStorei(GL_PACK_ALIGNMENT, 1)
            readBuffer.clear()
            glReadPixels(0, 0, width, height, GL_BGRA, GL_UNSIGNED_BYTE, readBuffer)
            // glReadPixels отдаёт строки снизу вверх — переворачиваем построчным копированием
            val stride = width * 4
            // два массива по очереди, а не новый на каждый кадр (6 МБ на 1600×1000): тот, кто
            // получил кадр, копирует пиксели сразу (Image.makeRaster копирует)
            val need = stride * height
            if (pixelBufs[frameNo.toInt() and 1].size != need) pixelBufs[frameNo.toInt() and 1] = ByteArray(need)
            pixels = pixelBufs[frameNo.toInt() and 1]
            for (y in 0 until height) readBuffer.get((height - 1 - y) * stride, pixels, y * stride, stride)
        }
        val t2 = System.nanoTime()
        measureScale()
        val mpp = unitsPerPixel() * MercatorMath.metersPerUnit31(MercatorMath.lat(target31.y))
        val coreIdle = renderer.isIdle
        val idle = coreIdle && System.nanoTime() > busyUntilNanos
        return MapFrame(width, height, pixels, (t1 - t0) / 1e6, (t2 - t1) / 1e6, idle, coreIdle && !idle, ++frameNo, camera, mpp)
    }

    /**
     * Ждёт видеокарту со сном: glReadPixels/glFinish у NVIDIA ждут, крутясь на процессоре
     * (на кадре 4K это было ~2/3 времени потока отрисовки впустую).
     */
    private fun waitGpu() {
        val fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        var st = glClientWaitSync(fence, GL_SYNC_FLUSH_COMMANDS_BIT, 0)
        while (st == GL_TIMEOUT_EXPIRED) {
            Thread.sleep(0, 500_000)
            st = glClientWaitSync(fence, 0, 0)
        }
        glDeleteSync(fence)
    }

    /** Замер масштаба по ядру: расстояние между точками карты под двумя экранными точками. */
    private fun measureScale() {
        val cx = width / 2
        val cy = height / 2
        val a = PointI()
        val b = PointI()
        if (renderer.getLocationFromScreenPoint(PointI(cx, cy), a) &&
            renderer.getLocationFromScreenPoint(PointI(cx + 100, cy), b)
        ) {
            val d = Math.hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) / 100.0
            if (d > 0) {
                measuredUpp = d
                measuredZoom = zoom
                groundUpp = d
                cameraPixels = renderer.cameraHeightInMeters / Math.sin(Math.toRadians(elevation.toDouble())) /
                    (d * MercatorMath.metersPerUnit31(MercatorMath.lat(target31.y)))
                if (terrain.relief && renderer.getLocationFromElevatedPoint(PointI(cx, cy), a) &&
                    renderer.getLocationFromElevatedPoint(PointI(cx + 100, cy), b)) {
                    val g = Math.hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()) / 100.0
                    if (g > 0) groundUpp = g
                }
            }
        }
    }

    /** Ничего не освобождает: см. [EglOffscreenContext.close] — освобождение роняет драйвер. */
    override fun close() {}

    companion object {
        /** Слои — над картой (слой 0). */
        const val FIRST_LAYER = 1
        val DEFAULT_INDEX_CACHE = File(System.getProperty("java.io.tmpdir"), "rumb-obf-index")
        /** Карты со своим стилем — выше всех слоёв. */
        const val OWN_LAYER = 500
        const val SYMBOLS_UPDATE_INTERVAL_MS = 300
        private const val SYMBOLS_SETTLE_NANOS = 1_500_000_000L
        private val DEBUG_FRAMES = System.getProperty("osmand.debugFrames") != null
        private val EMPTY = ByteArray(0)
        const val MIN_ZOOM = 2f
        const val MAX_ZOOM = 21.9f
        const val MIN_ELEVATION = 20f
    }
}
