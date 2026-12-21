package osmand.model

import osmand.model.tags.AutoTags
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoTagsTest {
    @Test fun folderPathGivesTags() {
        assertEquals(listOf("Рыбалка", "Карелия"), AutoTags.ofFolder("Рыбалка/Карелия"))
        assertEquals(emptyList(), AutoTags.ofFolder("Импорт/Яндекс"))
        assertEquals(emptyList(), AutoTags.ofFolder(""))
        assertEquals(listOf("рыбалка", "Карелия", "Россия"), AutoTags.merge(listOf("рыбалка"), listOf("Рыбалка", "Карелия"), "Россия"))
    }

    @Test fun andOr() {
        val t = listOf("Рыбалка", "Карелия", "Россия")
        assertTrue(AutoTags.matches(t, setOf("рыбалка", "Карелия"), all = true))
        assertFalse(AutoTags.matches(t, setOf("Рыбалка", "Пещеры"), all = true))
        assertTrue(AutoTags.matches(t, setOf("Пещеры", "Карелия"), all = false))
        assertFalse(AutoTags.matches(t, setOf("Пещеры", "Вулканы"), all = false))
    }
}
