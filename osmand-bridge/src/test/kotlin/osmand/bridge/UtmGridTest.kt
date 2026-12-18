package osmand.bridge

import kotlin.test.Test
import kotlin.test.assertTrue

class UtmGridTest {
    @Test
    fun tbilisi() {
        // ~30×20 км вокруг Тбилиси, шаг 10 км: несколько линий каждого направления
        val l = UtmGrid.lines(41.6, 44.6, 41.8, 45.0, 10_000.0)
        assertTrue(l.size in 5..20, "линий ${l.size}")
        // шаг 1 км на всю Грузию — слишком много, пусто
        assertTrue(UtmGrid.lines(41.0, 40.0, 43.5, 46.7, 1000.0).isEmpty())
        // через границу зон 38/39 (48° в.д.): граница зоны есть
        assertTrue(UtmGrid.lines(41.0, 47.5, 41.5, 48.5, 10_000.0).any { it.second.all { x -> x == 48.0 } })
    }
}
