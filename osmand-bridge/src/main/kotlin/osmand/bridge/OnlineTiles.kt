package osmand.bridge

import net.osmand.core.jni.AlphaChannelPresence
import net.osmand.core.jni.IMapTiledDataProvider
import net.osmand.core.jni.MapStubStyle
import net.osmand.core.jni.SWIGTYPE_p_QByteArray
import net.osmand.core.jni.ZoomLevel
import net.osmand.core.jni.interface_ImageMapLayerProvider
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

/** Источник онлайн-тайлов: адрес с {z}/{x}/{y} (и {s} — поддомен из [subdomains]). */
data class TileSource(
    val id: String, val url: String,
    val minZoom: Int = 1, val maxZoom: Int = 19, val subdomains: List<String> = emptyList(),
    /** Прозрачный слой (линии и знаки): прозрачность его картинок сохраняется. */
    val transparent: Boolean = false,
    /** Сторона картинки в пикселях. */
    val tilePx: Int = 256,
    /** Карта из файла на диске: в сеть за ней не ходим. */
    val file: TileFileSpec? = null,
    /** Откуда брать картинку, которой в этом источнике нет: та же карта на другие места. */
    val fallback: TileSource? = null,
) {
    /** Адрес тайла; {-y} — счёт строк снизу (TMS), {w} — номер сервера Викимапии. */
    fun urlOf(z: Int, x: Int, y: Int): String = url.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")
        .replace("{-y}", "${(1 shl z) - 1 - y}")
        .replace("{w}", "${x % 4 + y % 4 * 4}")
        .replace("{s}", if (subdomains.isEmpty()) "a" else subdomains[(x + y) % subdomains.size])

    companion object {
        /** Похоже ли на адрес тайлов: http(s) и все три места для номера. */
        fun validUrl(url: String) = Regex("https?://[^/\\s]+/\\S+").matches(url) && "{z}" in url && "{x}" in url && ("{y}" in url || "{-y}" in url)
    }
}

/** Кэш тайлов источника (и запасных, у каждого своя папка) на диске; ядро карты не нужно. */
class TileCache(private val source: TileSource, private val cacheDir: File) {
    private val next = source.fallback?.let { TileCache(it, cacheDir) }
    /** Сколько тайлов скачано и сколько не удалось (для подсказки в интерфейсе). */
    val downloaded = AtomicLong(); val failed = AtomicLong()

    fun file(z: Int, x: Int, y: Int) = File(cacheDir, "${source.id}/$z/$x/$y.tile")

    /** Свежий ответ уже в кэше (в том числе «такой картинки нет»). */
    fun cached(z: Int, x: Int, y: Int) = file(z, x, y).let { it.isFile && System.currentTimeMillis() - it.lastModified() < FRESH_MS }

    /** Байты тайла: из кэша или из сети; пустой файл в кэше — на сервере такого тайла нет. */
    fun bytes(z: Int, x: Int, y: Int, cacheOnly: Boolean): ByteArray? {
        val f = file(z, x, y)
        val old = if (f.isFile) runCatching { f.readBytes() }.getOrNull() else null
        val fresh = old != null && System.currentTimeMillis() - f.lastModified() < FRESH_MS
        val b = if (fresh || cacheOnly) old else OnlineTileProvider.fetch(source.urlOf(z, x, y))?.also { b ->
            downloaded.incrementAndGet()
            runCatching {
                f.parentFile.mkdirs()
                val tmp = File.createTempFile("tile", ".part", f.parentFile)
                tmp.writeBytes(b)
                if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) tmp.delete() }
            }
        } ?: old.also { failed.incrementAndGet() }
        // пусто — здесь такой картинки нет; не получилось скачать (null) — к запасному не идём, иначе карта пойдёт пятнами
        return if (b != null && b.isEmpty()) next?.bytes(z, x, y, cacheOnly) else b
    }

    companion object {
        /** Старше — при случае перекачать; без сети годится и старый. */
        private const val FRESH_MS = 30L * 24 * 3600 * 1000
    }
}

/**
 * Тайлы из сети с кэшем на диске (`<cacheDir>/<id>/<z>/<x>/<y>`): ядро просит тайл — берём из
 * кэша, нет — качаем (если [offline] не включён). Как TileSourceProxyProvider в OsmAnd для Android.
 */
class OnlineTileProvider(private val source: TileSource, private val cacheDir: File, @Volatile var offline: Boolean) :
    interface_ImageMapLayerProvider(), AutoCloseable {

    private val cache = TileCache(source, cacheDir)
    private var opened: TileFile? = null
    private var retryAt = 0L
    private var closed = false

    /** Файл карты; не открылся (флешку вынули) — пробуем снова не чаще раза в 5 с. */
    @Synchronized
    private fun tileFile(spec: TileFileSpec): TileFile? {
        if (opened == null && !closed && System.currentTimeMillis() >= retryAt) {
            opened = runCatching { TileFile.open(File(spec.path), cacheDir) }.getOrNull()
            if (opened == null) retryAt = System.currentTimeMillis() + 5000
        }
        return opened
    }

    @Synchronized
    override fun close() { closed = true; opened?.close(); opened = null }

    override fun getDesiredStubsStyle(): MapStubStyle = MapStubStyle.Unspecified
    // исключение здесь роняет всю программу: зовёт ядро карты
    override fun getMinZoom(): ZoomLevel = ZoomLevel.swigToEnum(source.minZoom.coerceIn(0, TileFileSpec.MAX_ZOOM))
    override fun getMaxZoom(): ZoomLevel = ZoomLevel.swigToEnum(source.maxZoom.coerceIn(source.minZoom.coerceIn(0, TileFileSpec.MAX_ZOOM), TileFileSpec.MAX_ZOOM))
    override fun getMinVisibleZoom(): ZoomLevel = minZoom
    override fun getMaxVisibleZoom(): ZoomLevel = ZoomLevel.swigToEnum(21)
    override fun supportsNaturalObtainData() = true
    override fun supportsObtainImage() = false
    override fun supportsNaturalObtainDataAsync() = true
    override fun getTileSize(): Long = source.tilePx.toLong()
    override fun getTileDensityFactor(): Float = 1f
    override fun getAlphaChannelPresence(): AlphaChannelPresence =
        if (source.transparent) AlphaChannelPresence.Present else AlphaChannelPresence.NotPresent

    override fun obtainImageData(request: IMapTiledDataProvider.Request, out: SWIGTYPE_p_QByteArray): Long {
        val z = request.zoom.swigValue(); val x = request.tileId.x; val y = request.tileId.y
        val spec = source.file
        val img = if (spec != null) runCatching { tileFile(spec)?.image(z, x, y, spec) }.getOrNull() ?: return 0
        else {
            val b = cache.bytes(z, x, y, offline || request.cacheOnly) ?: return 0
            TileFile.decode(b) ?: return 0
        }
        val w = img.width; val h = img.height
        // сырые пиксели RGBA (как Bitmap.copyPixelsToBuffer в Android)
        val px = ByteArray(w * h * 4)
        val argb = img.getRGB(0, 0, w, h, null, 0, w)
        for (i in argb.indices) {
            val c = argb[i]
            // прозрачность — уже умноженная на цвет, как у Bitmap в Android
            val a = if (source.transparent) c ushr 24 else 255
            px[i * 4] = ((c shr 16 and 255) * a / 255).toByte(); px[i * 4 + 1] = ((c shr 8 and 255) * a / 255).toByte()
            px[i * 4 + 2] = ((c and 255) * a / 255).toByte(); px[i * 4 + 3] = a.toByte()
        }
        net.osmand.core.jni.OsmAndCoreJNI.SwigUtilities_appendToQByteArray(QBYTES_PTR.getLong(out), px)
        return (h.toLong() shl 32) or w.toLong()
    }

    companion object {
        /** Общий заголовок для серверов тайлов (правила OSM требуют назвать приложение). */
        const val USER_AGENT = "Rumb (+https://rumb.dmesg.online)"
        private val EMPTY = ByteArray(0)
        /** Указатель на QByteArray: в нашей сборке ядра нет обёртки SwigUtilities, только сама функция. */
        private val QBYTES_PTR = SWIGTYPE_p_QByteArray::class.java.getDeclaredField("swigCPtr").apply { isAccessible = true }
        private val http: HttpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10)).build()

        /** Картинка с сервера; пусто — её там нет (404); null — не получилось. */
        fun fetch(url: String): ByteArray? = fetch(url, 20)

        fun fetch(url: String, seconds: Long): ByteArray? = runCatching {
            val r = http.send(HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(seconds)).header("User-Agent", USER_AGENT).build(),
                HttpResponse.BodyHandlers.ofByteArray())
            when (r.statusCode()) { 200 -> r.body(); 204, 404 -> EMPTY; else -> null }
        }.getOrNull()

        /** Размер кэша, байт. */
        fun cacheSize(cacheDir: File): Long = cacheDir.walk().filter { it.isFile }.sumOf { it.length() }
    }
}

/** Слой над картой: картинки из сети ([tiles]) или рельеф из файлов высот ([terrain]); [opacity] — 0…1. */
data class MapLayer(val id: String, val opacity: Float, val tiles: TileSource? = null, val terrain: TerrainOverlay? = null)
