package osmand.bridge.search

import osmand.bridge.MercatorMath
import osmand.bridge.requested
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Сшивание кусков и карта мира рядом с подробной — без карт. */
class BorderLinesTest {
    private fun line(vararg p: Pair<Int, Int>, kind: BorderKind = BorderKind.COUNTRY) =
        BorderLine(kind, p.map { it.first }.toIntArray(), p.map { it.second }.toIntArray())
    private fun BorderLine.points() = x31.zip(y31)

    @Test
    fun piecesAreJoinedInAnyDirection() {
        val r = joinBorders(listOf(line(100 to 0, 50 to 0, 0 to 0), line(100 to 0, 200 to 0), line(300 to 0, 200 to 0)), 1).single().points()
        assertEquals(listOf(0 to 0, 50 to 0, 100 to 0, 200 to 0, 300 to 0), if (r.first() == 0 to 0) r else r.reversed())
    }

    @Test
    fun forkAndOtherKindAreNotJoined() {
        assertEquals(3, joinBorders(listOf(line(0 to 0, 9 to 0), line(9 to 0, 20 to 5), line(9 to 0, 20 to -5)), 1).size)
        assertEquals(2, joinBorders(listOf(line(0 to 0, 9 to 0), line(9 to 0, 20 to 0, kind = BorderKind.REGION)), 1).size)
    }

    @Test
    fun ringEndsWhereItBegan() {
        val r = joinBorders(listOf(line(0 to 0, 9 to 0, 9 to 9), line(0 to 0, 0 to 9, 9 to 9)), 1).single().points()
        assertEquals(r.first(), r.last()); assertEquals(5, r.size)
    }

    @Test
    fun closePointsAreDroppedButEndsStay() =
        assertEquals(listOf(0 to 0, 10 to 0, 21 to 0), joinBorders(listOf(line(0 to 0, 3 to 0, 10 to 0, 20 to 0, 21 to 0)), 11 - 1).single().points().filter { it.first != 20 })

    @Test
    fun roughLineOnlyWhereNoExact() {
        val rough = line(0 to 0, 1000 to 0, 2000 to 0, 3000 to 0, 4000 to 0)
        val left = withoutNear(listOf(rough), listOf(line(0 to 20, 2000 to 20)), 6).single()
        assertEquals(listOf(3000 to 0, 4000 to 0), left.points())
        // граница региона рядом с границей страны её не заменяет
        assertEquals(1, withoutNear(listOf(rough), listOf(line(0 to 20, 4000 to 20, kind = BorderKind.REGION)), 6).size)
    }
}

/** Границы по настоящей карте Грузии — только по запросу: -PsearchObf=<папка с .obf>. */
class BorderFinderTest {
    @Test
    fun georgia() {
        val f = BorderFinder()
        val maps = requested("osmand.searchObf").listFiles { f -> f.name.endsWith(".obf") && !f.name.contains("srtm") && !f.name.contains("wiki") }!!.sorted()
        f.setMaps(maps)
        fun at(lat: Double, lon: Double, zoom: Int, tiles: Int): List<BorderLine> {
            val r = (tiles.toLong() shl (31 - zoom)).toInt()
            val x = MercatorMath.x31(lon); val y = MercatorMath.y31(lat)
            val t0 = System.nanoTime()
            val l = f.find(x - r, y - r, x + r, y + r, zoom, BorderKind.entries.toSet())!!
            println("$lat,$lon z$zoom ±$tiles: " + BorderKind.entries.joinToString { k -> "$k ${l.count { it.kind == k }}" } + ", точек ${l.sumOf { it.x31.size }}, ${(System.nanoTime() - t0) / 1_000_000} мс")
            return l
        }
        // Казбек: граница с Россией рядом; Гори — внутри страны, там границы краёв
        // мельче 9 подробная карта пустая — там границы даёт общая карта мира
        for (z in listOf(10, 12, 14) + if (maps.any { "basemap" in it.name }) listOf(6, 8) else emptyList()) assertTrue(at(42.70, 44.52, z, 16).any { it.kind == BorderKind.COUNTRY }, "граница страны у Казбека, z$z")
        assertTrue(at(41.98, 44.11, 11, 6).any { it.kind == BorderKind.REGION }, "граница края у Гори")
        assertTrue(at(41.98, 44.11, 14, 2).none { it.kind == BorderKind.COUNTRY }, "в Гори границы страны нет")
        f.close()
    }
}
