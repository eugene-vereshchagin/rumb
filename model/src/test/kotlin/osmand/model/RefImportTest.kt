package osmand.model

import osmand.model.importer.OsmAndImporter
import osmand.model.store.DataStore
import java.io.File
import kotlin.test.Test

/**
 * Опытный импорт настоящего архива (по умолчанию пропускается):
 * `./gradlew :model:test -PrefImport=<папка OSM>`; хранилище — в tmp/ref-import.
 * Печатает только счётчики (содержимое архива личное).
 */
class RefImportTest {
    @Test
    fun importRealArchive() {
        val src = System.getProperty("osmand.refImport")?.let(::File) ?: return
        val out = File(System.getProperty("osmand.refImportOut"))
        out.deleteRecursively()
        val t0 = System.currentTimeMillis()
        DataStore.open(out).use { s ->
            val r = OsmAndImporter(s).import(src)
            println("REF IMPORT: $r за ${(System.currentTimeMillis() - t0) / 1000} с")
            val again = OsmAndImporter(s).import(src)
            println("REF REIMPORT: added=${again.pointsAdded + again.tracksAdded} skipped p=${again.pointsSkipped} t=${again.tracksSkipped}")
            // Сверка полей каждой точки с исходными GPX
            val byKey = s.allPoints.groupBy { OsmAndImporter.pointKey(it.lat, it.lon, it.name, it.time) }
            var checked = 0; var mismatched = 0
            val fileGroups = HashSet<String>()
            File(src, "favorites").listFiles()!!.filter { it.name.endsWith(".gpx") }.forEach { f ->
                val fav = f.inputStream().use { osmand.model.gpx.GpxReader.readFavorites(it) }
                if (fav.waypoints.isEmpty()) println("REF EMPTY FILE: ${f.name}")
                fav.waypoints.forEach { w ->
                    fileGroups += w.type ?: OsmAndImporter.groupNameFromFile(f.name)
                    val e = OsmAndImporter.toPoint(w, null)
                    val ok = byKey[OsmAndImporter.pointKey(w.lat, w.lon, w.name, w.time)].orEmpty().any { p ->
                        p.copy(id = e.id, groupId = null) == e &&
                            s.group(p.groupId ?: "")?.name == (w.type?.takeIf { it.isNotBlank() } ?: OsmAndImporter.groupNameFromFile(f.name))
                    }
                    checked++; if (!ok) mismatched++
                }
            }
            println("REF CHECK: points checked=$checked mismatched=$mismatched distinctGroups=${fileGroups.size}")
            println("REF STORE: points=${s.allPoints.size} groups=${s.allGroups.size} tracks=${s.allTracks.size} plans=${s.allTracks.count { it.kind == TrackKind.PLAN }}")
        }
    }
}
