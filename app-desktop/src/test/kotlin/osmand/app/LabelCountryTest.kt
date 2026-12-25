package osmand.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LabelCountryTest {
    @Test
    fun foregroundWeighsMoreThanDistance() {
        // наклон: наверху шаг сетки вчетверо шире, над горизонтом пусто
        val flat = weighSamples(List(3) { r -> List(4) { c -> 42.0 - r to 45.0 + c * 0.1 } })
        assertTrue(flat.all { it.weight > 0.9 })
        val g = weighSamples(listOf(List(4) { null }, List(4) { c -> 44.0 to 45.0 + c * 0.4 }, List(4) { c -> 42.0 to 45.0 + c * 0.1 }))
        assertEquals(8, g.size)
        assertEquals(1.0, g.last().weight, 1e-9)
        assertTrue(g.first().weight in 0.01..0.02)
    }

    @Test
    fun languageDoesNotJumpAtBorder() {
        assertEquals("georgia", pickLabelCountry(mapOf("georgia" to 5.0, "russia" to 4.0), null))
        assertEquals("russia", pickLabelCountry(mapOf("georgia" to 4.2, "russia" to 4.0), "russia"))
        assertEquals("georgia", pickLabelCountry(mapOf("georgia" to 6.0, "russia" to 4.0), "russia"))
        assertEquals("georgia", pickLabelCountry(mapOf("georgia" to 1.0), "russia"))
        assertEquals(null, pickLabelCountry(emptyMap(), "russia"))
    }
}
