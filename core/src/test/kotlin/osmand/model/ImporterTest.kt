package osmand.model

import osmand.model.importer.OsmAndImporter
import osmand.model.store.DataStore
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImporterTest {
    private fun backup(): File {
        val root = Files.createTempDirectory("osm").toFile()
        File(root, "favorites").mkdirs()
        File(root, "favorites/favorites-Plans_%_Сванети.gpx").writeText(
            """<?xml version='1.0' encoding='UTF-8'?>
            <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1" xmlns:osmand="https://osmand.net">
              <wpt lat="43.0" lon="42.7"><time>2025-06-01T10:00:00Z</time><name>Ушба. Подход</name><type>Plans/Сванети</type>
                <desc>заметка</desc>
                <extensions><osmand:icon>special_star</osmand:icon><osmand:background>circle</osmand:background>
                <osmand:color>#EECC22</osmand:color><osmand:address>Местиа</osmand:address><osmand:amenity_type>natural</osmand:amenity_type></extensions>
              </wpt>
              <wpt lat="43.1" lon="42.8"><name>Без типа</name>
                <extensions><osmand:background>square</osmand:background></extensions></wpt>
              <extensions><osmand:points_groups>
                <group name="Plans/Сванети" color="#EECC22" icon="special_star" background="circle" pinned="false"/>
              </osmand:points_groups></extensions>
            </gpx>""")
        File(root, "tracks/Планирование").mkdirs()
        File(root, "tracks/Покатушки").mkdirs()
        File(root, "tracks/.stversions").mkdirs()
        val trk = """<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
            <trkpt lat="41" lon="44"><time>2024-01-01T10:00:00Z</time></trkpt><trkpt lat="41.001" lon="44"><time>2024-01-01T10:01:00Z</time></trkpt>
            </trkseg></trk></gpx>"""
        File(root, "tracks/Покатушки/2024-01-01 Круг по городу.gpx").writeText(trk.replace("<trk>", "<wpt lat=\"41.0005\" lon=\"44\"><name>Родник</name></wpt><trk>"))
        File(root, "tracks/Планирование/Сванети план.gpx").writeText(trk.replace("44\"", "45\"").replace(Regex("<time>.*?</time>"), ""))
        File(root, "tracks/.stversions/old.gpx").writeText(trk)
        return root
    }

    @Test
    fun importIntoSubfolderOfImport() {
        val root = backup()
        DataStore.open(Files.createTempDirectory("store").toFile()).use { s ->
            OsmAndImporter(s).import(root, into = "Телефон Васи")
            assertEquals("Импорт/Телефон Васи/Plans/Сванети", s.group(s.allPoints.first { it.name == "Ушба. Подход" }.groupId!!)!!.name)
            val ride = s.allTracks.first { it.name == "2024-01-01 Круг по городу" }
            assertEquals("Импорт/Телефон Васи/Покатушки", ride.folder)
            assertEquals(TrackKind.PLAN, s.allTracks.first { it.folder.endsWith("Планирование") }.kind)
            val spring = s.allPoints.first { it.name == "Родник" }
            assertEquals("Импорт/Телефон Васи", s.group(spring.groupId!!)!!.name)
            assertEquals("Трек › Покатушки", spring.source?.from)
        }
    }

    @Test
    fun importsFavoritesAndTracksOnce() {
        val root = backup()
        DataStore.open(Files.createTempDirectory("store").toFile()).use { s ->
            val r = OsmAndImporter(s).import(root)
            assertEquals(emptyList(), r.errors)
            assertEquals(3, r.pointsAdded)
            assertEquals(2, r.tracksAdded)
            assertEquals(2, r.groupsAdded)

            val p = s.allPoints.first { it.name == "Ушба. Подход" }
            assertEquals("Plans/Сванети", s.group(p.groupId!!)!!.name)
            assertEquals(PointStatus.PLANNED, p.status)
            assertEquals("special_star", p.icon)
            assertEquals("Местиа", p.address)
            assertEquals("заметка", p.description)
            assertEquals(mapOf("amenity_type" to "natural"), p.extensions)
            // Точка без <type> — в группу по имени файла
            assertEquals("Plans/Сванети", s.group(s.allPoints.first { it.name == "Без типа" }.groupId!!)!!.name)
            assertEquals(PointStatus.VERIFIED, s.allPoints.first { it.name == "Без типа" }.status)

            val plan = s.allTracks.first { it.folder == "Планирование" }
            assertEquals(TrackKind.PLAN, plan.kind)
            val ride = s.allTracks.first { it.folder == "Покатушки" }
            assertEquals("2024-01-01 Круг по городу", ride.name)
            assertEquals(TrackKind.RECORDED, ride.kind)
            assertEquals(2, ride.stats.points)
            assertTrue(ride.stats.lengthMeters in 100.0..120.0, "длина ${ride.stats.lengthMeters}")
            // путевая точка трека — точка со ссылкой на трек, в «Импорт»
            val spring = s.allPoints.first { it.name == "Родник" }
            assertEquals(ride.id, spring.source?.trackId)
            assertEquals("Трек › Покатушки", spring.source?.from)
            assertEquals("Импорт", s.group(spring.groupId!!)!!.name)

            // Повторный импорт — без дубликатов и без нового коммита
            val commits = s.history().size
            val again = OsmAndImporter(s).import(root)
            assertEquals(0, again.pointsAdded + again.tracksAdded + again.groupsAdded)
            assertEquals(2, again.pointsSkipped)
            assertEquals(2, again.tracksSkipped)
            assertEquals(commits, s.history().size)
        }
    }

    /** Имя папки вида не задаёт: решает сам трек или человек. */
    @Test
    fun kindComesFromTrackOrPersonNotFolder() {
        fun kinds(kind: TrackKind?): Map<String, TrackKind> {
            val root = backup(); val dir = Files.createTempDirectory("store").toFile()
            val timed = File(root, "tracks/Покатушки/2024-01-01 Круг по городу.gpx")
            timed.copyTo(File(root, "tracks/Планирование/Чужая запись.gpx")).appendText("<!-- другой файл -->")
            try {
                return DataStore.open(dir).use { s -> OsmAndImporter(s).import(root, kind = kind); s.allTracks.associate { it.name to it.kind } }
            } finally { root.deleteRecursively(); dir.deleteRecursively() }
        }
        assertEquals(mapOf("2024-01-01 Круг по городу" to TrackKind.RECORDED, "Чужая запись" to TrackKind.RECORDED, "Сванети план" to TrackKind.PLAN), kinds(null))
        for (k in TrackKind.entries) assertEquals(setOf(k), kinds(k).values.toSet())
    }
}
