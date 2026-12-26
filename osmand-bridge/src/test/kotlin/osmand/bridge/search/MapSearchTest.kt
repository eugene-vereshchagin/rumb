package osmand.bridge.search

import osmand.bridge.requested
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertTrue

/** Поиск по настоящей карте — только если задана -Dosmand.searchObf=<папка с .obf>. */
class MapSearchTest {
    private fun phrases(lang: String): Map<String, String> {
        // те же названия, что в программе
        val f = File("../app-desktop/src/main/resources/i18n/phrases/$lang.txt.gz")
        return java.util.zip.GZIPInputStream(f.inputStream()).bufferedReader().useLines { l -> l.filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t') } }
    }

    @Test
    fun searchGeorgia() {
        val d = requested("osmand.searchObf")
        val s = MapSearch("ru", true, phrases("ru"), phrases("en"))
        val maps = s.setMaps(d.listFiles { f -> f.name.endsWith(".obf") }!!.sorted())
        println("карт: ${maps.size}")
        fun q(text: String): List<Found> {
            val fut = CompletableFuture<List<Found>>()
            val t0 = System.nanoTime()
            s.search(text, 41.6941, 44.8015) { fut.complete(it) }
            val r = fut.get(60, TimeUnit.SECONDS)
            println("«$text»: ${r.size} за ${(System.nanoTime() - t0) / 1_000_000} мс; " +
                r.take(5).joinToString(" | ") { "${it.kind} ${it.name} [${it.type ?: ""}] ${it.where ?: ""}" })
            return r
        }
        assertTrue(q("Батуми").any { it.kind == FoundKind.CITY })
        assertTrue(q("Руставели").any { it.kind == FoundKind.STREET })
        assertTrue(q("кафе").any { it.kind == FoundKind.POI_TYPE })
        q("кафе ")
        assertTrue(q("41.7 44.8").any { it.kind == FoundKind.LOCATION })
        q("Tbilisi")
        s.close()
    }
}
