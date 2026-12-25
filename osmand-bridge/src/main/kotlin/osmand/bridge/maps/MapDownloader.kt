package osmand.bridge.maps

import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

/**
 * Скачивание карты: архив .obf.zip → временный файл → распаковка .obf в папку региона
 * (файл высот .tif не упакован — просто переименовывается).
 * Готовый файл появляется в папке только целиком (переименованием), поэтому ядро
 * никогда не видит недокачанную карту.
 */
class MapDownloader {

    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(20))
        .followRedirects(HttpClient.Redirect.NORMAL)
        // прокси из настроек (системные свойства http(s).proxyHost, см. AppProxy)
        .proxy(java.net.ProxySelector.getDefault())
        .build()

    class Cancelled : IOException("отменено")

    /**
     * Скачивает и распаковывает [map] в папку карт [mapsDir] или на место уже установленного файла [target]. [progress] получает долю 0..1.
     * Блокирующий вызов; отмена — через [cancel]. Возвращает готовый файл .obf.
     */
    fun download(map: CatalogMap, mapsDir: File, cancel: AtomicBoolean, target: File = File(mapsDir, map.targetPath), progress: (Float) -> Unit): File {
        val dir = target.parentFile
        dir.mkdirs()
        val zipTmp = File(dir, ".${map.fileName}.part")
        val obfTmp = File(dir, ".${map.obfName}.part")
        try {
            val req = HttpRequest.newBuilder(URI(map.downloadUrl)).GET().build()
            val resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream())
            if (resp.statusCode() != 200) {
                resp.body().close()
                throw IOException("HTTP ${resp.statusCode()}")
            }
            val total = resp.headers().firstValueAsLong("content-length").orElse(map.sizeBytes).coerceAtLeast(1)
            resp.body().use { input ->
                zipTmp.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    var done = 0L
                    while (true) {
                        if (cancel.get()) throw Cancelled()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        progress(0.95f * done / total)
                    }
                }
            }
            if (!map.zipped) check(zipTmp.renameTo(obfTmp)) { "не удалось переименовать ${zipTmp.name}" }
            else ZipInputStream(zipTmp.inputStream().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: throw IOException("в архиве нет .obf")
                    if (!e.isDirectory && e.name.endsWith(".obf")) {
                        obfTmp.outputStream().use { zip.copyTo(it, 256 * 1024) }
                        break
                    }
                }
            }
            if (cancel.get()) throw Cancelled()
            if (target.exists()) target.delete() // обновление карты: старая версия заменяется новой
            check(obfTmp.renameTo(target)) { "не удалось переименовать ${obfTmp.name}" }
            // Время файла = время карты в каталоге: по нему потом видно, вышла ли новая версия
            if (map.timestamp > 0) target.setLastModified(map.timestamp)
            progress(1f)
            return target
        } finally {
            zipTmp.delete()
            obfTmp.delete()
        }
    }
}
