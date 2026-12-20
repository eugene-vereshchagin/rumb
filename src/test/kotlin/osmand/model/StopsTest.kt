package osmand.model

import osmand.model.gpx.TrackTimeline
import osmand.model.visits.StopFinder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StopsTest {
    private val min = 60_000L

    /** Трек: идёт на север по 100 м в минуту, стоит, разрыв на ночь, идёт дальше. */
    private fun track(): TrackTimeline {
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>(); val time = ArrayList<Long>()
        var t = 0L; var y = 41.0
        fun add() { lat += y; lon += 44.0; time += t }
        repeat(10) { add(); y += 100 / 111_320.0; t += min }          // 10 минут ходьбы
        repeat(50) { add(); t += min }                                 // 50 минут стоит
        repeat(10) { add(); y += 100 / 111_320.0; t += min }
        add(); t += 9 * 60 * min; add()                                // запись выключена 9 часов на месте
        repeat(5) { y += 100 / 111_320.0; t += min; add() }
        return TrackTimeline(lat.toDoubleArray(), lon.toDoubleArray(), time.toLongArray())
    }

    @Test
    fun findsStopsAndNight() {
        val stops = StopFinder.find("t", track(), minMillis = 30 * min)
        assertEquals(2, stops.size)
        assertTrue(stops[0].duration >= 50 * min)
        assertTrue(stops[1].duration >= 9 * 60 * min)
        // порог 2 часа — только ночь
        assertEquals(1, StopFinder.find("t", track(), minMillis = 120 * min).size)
        // без времени — ничего
        val tl = track()
        assertTrue(StopFinder.find("t", TrackTimeline(tl.lat, tl.lon, LongArray(tl.size) { TrackTimeline.NO_TIME })).isEmpty())
    }

    @Test
    fun pointsAndPlaces() {
        val stops = StopFinder.find("t", track(), minMillis = 30 * min)
        val first = stops[0]
        // точка в 100 м от первой стоянки — она убирается
        val left = StopFinder.withoutPoints(stops, listOf(first.lat + 100 / 111_320.0 to first.lon))
        assertEquals(listOf(stops[1]), left)
        // та же ночёвка с другого трека — одно место, долгие первыми
        val other = stops[1].copy(trackId = "u", start = 0, end = 60 * min)
        val places = StopFinder.places(stops + other)
        assertEquals(2, places.size)
        assertEquals(2, places[0].stops.size)
        assertEquals(stops[1].duration, places[0].longest)
    }
}
