package osmand.model

import osmand.model.tags.TagFilter
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TagFilterTest {
    @Test fun andOr() {
        val t = listOf("Рыбалка", "Карелия", "Россия")
        assertTrue(TagFilter.matches(t, setOf("рыбалка", "Карелия"), all = true))
        assertFalse(TagFilter.matches(t, setOf("Рыбалка", "Пещеры"), all = true))
        assertTrue(TagFilter.matches(t, setOf("Пещеры", "Карелия"), all = false))
        assertFalse(TagFilter.matches(t, setOf("Пещеры", "Вулканы"), all = false))
    }
}
