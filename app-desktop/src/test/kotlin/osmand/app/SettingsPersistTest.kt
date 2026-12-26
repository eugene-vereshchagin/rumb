package osmand.app

import java.io.File
import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Каждая настройка переживает перезапуск: поле меняется на значение не по умолчанию,
 * сохраняется, читается заново — и должно совпасть. Простые поля (да/нет, числа, строки,
 * перечисления) — перебором; составные — перечислены в [complex] и проверяются отдельно.
 */
class SettingsPersistTest {
    private val base = AppSettings(mapsDir = File("/tmp/claude-maps"))
    private val props = AppSettings::class.memberProperties.associateBy { it.name }

    private fun alternatives(v: Any?, type: KClass<*>?): List<Any?> = when {
        v is Boolean -> listOf(!v)
        v is Int -> listOf(v + 1, v - 1, v + 10, 1)
        v is Long -> listOf(v + 1, v - 1)
        v is Float -> listOf(v + 0.25f, v - 0.25f, 0.5f, 1.5f)
        v is Double -> listOf(v + 0.25, v - 0.25, 0.5)
        v is String -> listOf(v + "x", "abc")
        v is Enum<*> -> v.javaClass.enumConstants.filter { it != v }
        v == null && type == String::class -> listOf("abc")
        else -> emptyList()
    }

    @Test
    fun everySimpleSettingSurvivesRestart() {
        val ctor = AppSettings::class.primaryConstructor!!
        val dir = kotlin.io.path.createTempDirectory("settings").toFile()
        val failed = mutableListOf<String>(); val complex = mutableListOf<String>()
        try {
            for (param in ctor.parameters) {
                val name = param.name!!
                if (name in setOf("mapsDir", "folderMaps")) continue
                val cur = props[name]!!.get(base)
                val alts = alternatives(cur, param.type.classifier as? KClass<*>)
                if (alts.isEmpty()) { complex += name; continue }
                var ok = false; var last: Any? = null
                for (alt in alts) {
                    val args = ctor.parameters.associateWith { p: KParameter -> props[p.name!!]!!.get(base) }.toMutableMap()
                    args[param] = alt
                    val changed = runCatching { ctor.callBy(args) }.getOrNull() ?: continue
                    val f = File(dir, "$name.properties")
                    changed.save(f)
                    last = props[name]!!.get(AppSettings.load(f))
                    if (last == alt) { ok = true; break }
                }
                if (!ok) failed += "$name: ставили ${alts.first()}, после перезапуска $last"
            }
        } finally { dir.deleteRecursively() }
        println("Составные (проверяются отдельно): ${complex.joinToString()}")
        assertTrue(failed.isEmpty(), "Не сохраняются при перезапуске:\n" + failed.joinToString("\n"))
    }
}

/** Необязательно: настоящий файл настроек (`-Drumb.settingsSample=…`) переживает «прочитать → записать → прочитать». */
class SettingsSampleTest {
    @Test
    fun realFileRoundTrip() {
        val path = System.getProperty("rumb.settingsSample") ?: System.getenv("RUMB_SETTINGS_SAMPLE")
        org.junit.jupiter.api.Assumptions.assumeTrue(path != null, "нужен RUMB_SETTINGS_SAMPLE")
        val src = File(path!!).also { require(it.isFile) { "нет файла $path" } }
        val dir = kotlin.io.path.createTempDirectory("sample").toFile()
        try {
            val a = AppSettings.load(src)
            val f1 = File(dir, "1.properties"); a.save(f1)
            val b = AppSettings.load(f1)
            val f2 = File(dir, "2.properties"); b.save(f2)
            val diff = AppSettings::class.memberProperties.filter { it.get(a) != it.get(b) }.map { it.name }
            assertTrue(diff.isEmpty(), "Меняются после перезапуска: $diff")
            fun keys(f: File) = java.util.Properties().apply { f.inputStream().use { load(it) } }.keys.map { it.toString() }.toSet()
            val lost = keys(src) - keys(f2)
            println("Ключи из исходного файла, которых нет после записи: $lost")
        } finally { dir.deleteRecursively() }
    }
}
