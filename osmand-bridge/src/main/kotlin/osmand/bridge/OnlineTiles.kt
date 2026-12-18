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
    val id: String, val name: String, val url: String,
    val minZoom: Int = 1, val maxZoom: Int = 19, val subdomains: List<String> = emptyList(),
) {
    companion object {
        /** Встроенные источники (бесплатные, без ключа). */
        val BUILT_IN = listOf(
            TileSource("osm", "OpenStreetMap", "https://tile.openstreetmap.org/{z}/{x}/{y}.png", maxZoom = 19),
            TileSource("opentopo", "OpenTopoMap", "https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png", maxZoom = 17, subdomains = listOf("a", "b", "c")),
            TileSource("esri-sat", "Esri World Imagery", "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}", maxZoom = 19),
            TileSource("cyclosm", "CyclOSM", "https://{s}.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png", maxZoom = 18, subdomains = listOf("a", "b", "c")),
        )
    }
}

/**
 * Тайлы из сети с кэшем на диске (`<cacheDir>/<id>/<z>/<x>/<y>`): ядро просит тайл — берём из
 * кэша, нет — качаем (если [offline] не включён). Как TileSourceProxyProvider в OsmAnd для Android.
 */
class OnlineTileProvider(private val source: TileSource, private val cacheDir: File, @Volatile var offline: Boolean) :
    interface_ImageMapLayerProvider() {

    /** Сколько тайлов скачано и сколько не удалось (для подсказки в интерфейсе). */
    val downloaded = AtomicLong(); val failed = AtomicLong()

    override fun getDesiredStubsStyle(): MapStubStyle = MapStubStyle.Unspecified
    override fun getMinZoom(): ZoomLevel = ZoomLevel.swigToEnum(source.minZoom)
    override fun getMaxZoom(): ZoomLevel = ZoomLevel.swigToEnum(source.maxZoom)
    override fun getMinVisibleZoom(): ZoomLevel = minZoom
    override fun getMaxVisibleZoom(): ZoomLevel = ZoomLevel.swigToEnum(21)
    override fun supportsNaturalObtainData() = true
    override fun supportsObtainImage() = false
    override fun supportsNaturalObtainDataAsync() = true
    override fun getTileSize(): Long = 256
    override fun getTileDensityFactor(): Float = 1f
    override fun getAlphaChannelPresence(): AlphaChannelPresence = AlphaChannelPresence.NotPresent

    fun file(z: Int, x: Int, y: Int) = File(cacheDir, "${source.id}/$z/$x/$y.tile")

    /** Байты тайла: из кэша или из сети. */
    fun bytes(z: Int, x: Int, y: Int, cacheOnly: Boolean): ByteArray? {
        val f = file(z, x, y)
        if (f.isFile) return runCatching { f.readBytes() }.getOrNull()
        if (offline || cacheOnly) return null
        val sub = if (source.subdomains.isEmpty()) "" else source.subdomains[(x + y) % source.subdomains.size]
        val url = source.url.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y").replace("{s}", sub)
        return runCatching {
            val r = http.send(HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", USER_AGENT).build(),
                HttpResponse.BodyHandlers.ofByteArray())
            if (r.statusCode() != 200 || r.body().isEmpty()) null else r.body()
        }.getOrNull()?.also { b ->
            downloaded.incrementAndGet()
            runCatching { f.parentFile.mkdirs(); val tmp = File(f.path + ".part"); tmp.writeBytes(b); tmp.renameTo(f) }
        } ?: run { failed.incrementAndGet(); null }
    }

    override fun obtainImageData(request: IMapTiledDataProvider.Request, out: SWIGTYPE_p_QByteArray): Long {
        val z = request.zoom.swigValue(); val x = request.tileId.x; val y = request.tileId.y
        val b = bytes(z, x, y, request.cacheOnly) ?: return 0
        val img = runCatching { javax.imageio.ImageIO.read(b.inputStream()) }.getOrNull() ?: return 0
        val w = img.width; val h = img.height
        // сырые пиксели RGBA (как Bitmap.copyPixelsToBuffer в Android)
        val px = ByteArray(w * h * 4)
        val argb = img.getRGB(0, 0, w, h, null, 0, w)
        for (i in argb.indices) {
            val c = argb[i]
            px[i * 4] = (c shr 16).toByte(); px[i * 4 + 1] = (c shr 8).toByte(); px[i * 4 + 2] = c.toByte(); px[i * 4 + 3] = 0xFF.toByte()
        }
        net.osmand.core.jni.OsmAndCoreJNI.SwigUtilities_appendToQByteArray(QBYTES_PTR.getLong(out), px)
        return (h.toLong() shl 32) or w.toLong()
    }

    companion object {
        /** Общий заголовок для серверов тайлов (правила OSM требуют назвать приложение). */
        const val USER_AGENT = "Rumb/0.1 (desktop map app)"
        /** Указатель на QByteArray: в нашей сборке ядра нет обёртки SwigUtilities, только сама функция. */
        private val QBYTES_PTR = SWIGTYPE_p_QByteArray::class.java.getDeclaredField("swigCPtr").apply { isAccessible = true }
        private val http: HttpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10)).build()

        /** Размер кэша источника, байт. */
        fun cacheSize(cacheDir: File, id: String): Long = File(cacheDir, id).walk().filter { it.isFile }.sumOf { it.length() }
    }
}

/** Онлайн-подложка: источник, как показывать, прозрачность (для наложения), только из кэша. */
data class OnlineLayer(val source: TileSource?, val overlay: Boolean = false, val opacity: Float = 0.6f, val offline: Boolean = false)
