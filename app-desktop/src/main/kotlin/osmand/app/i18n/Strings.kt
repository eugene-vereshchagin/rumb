package osmand.app.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale
import java.util.Properties

/**
 * Строки интерфейса на выбранном языке.
 *
 * Два источника: свои строки приложения (`i18n/app/<язык>.properties`, ключи `app_…`) и строки
 * OsmAnd (`i18n/osmand/<язык>.properties`, ключи как в OsmAnd — переводы на ~90 языков;
 * обновляет scripts/import-osmand-strings.py). Поиск: язык → его основа (pt-BR → pt) → английский.
 */
class Strings private constructor(val tag: String, private val tables: List<Map<String, String>>) {

    val locale: Locale = Locale.forLanguageTag(tag)

    fun has(key: String) = tables.any { key in it }

    fun raw(key: String): String? = tables.firstNotNullOfOrNull { it[key] }

    /** Строка по ключу; аргументы — в стиле Android (`%1$s`, `%d`). Нет строки — сам ключ. */
    operator fun invoke(key: String, vararg args: Any?): String {
        val s = raw(key) ?: return key
        return if (args.isEmpty()) s else runCatching { String.format(locale, s, *args) }.getOrDefault(s)
    }

    /** Строка или [fallback], если ключа нет ни в одном языке. */
    fun or(key: String, fallback: String): String = raw(key) ?: fallback

    companion object {
        private val cache = HashMap<String, Strings>()

        /** Языки интерфейса: переведено не меньше 60% строк OsmAnd, которые берёт приложение. */
        val available: List<UiLanguage> by lazy {
            val idx = Strings::class.java.getResourceAsStream("/i18n/osmand/index.txt")?.bufferedReader()?.readLines().orEmpty()
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { it.split(' ').let { (t, n) -> t to n.toInt() } }
            val full = idx.firstOrNull { it.first == "en" }?.second ?: 1
            idx.filter { it.second >= full * 0.6 }.map { (t, _) -> UiLanguage(t) }.sortedBy { it.nativeName.lowercase() }
        }

        /** Язык системы, если он есть среди доступных, иначе английский. */
        fun systemTag(): String {
            val sys = Locale.getDefault()
            val tags = available.map { it.tag }.toSet()
            return listOf(sys.toLanguageTag(), sys.language).firstOrNull { it in tags } ?: "en"
        }

        @Synchronized
        fun load(tag: String): Strings {
            val t = tag.ifEmpty { systemTag() }
            return cache.getOrPut(t) {
                val chain = LinkedHashSet<String>().apply {
                    add(t)
                    add(t.substringBefore('-'))
                    add("en")
                }
                Strings(t, chain.flatMap { listOf(read("app", it), read("osmand", it)) }.filter { it.isNotEmpty() })
            }
        }

        private fun read(dir: String, tag: String): Map<String, String> {
            val stream = Strings::class.java.getResourceAsStream("/i18n/$dir/$tag.properties") ?: return emptyMap()
            val p = Properties()
            stream.reader(Charsets.UTF_8).use { p.load(it) }
            return p.stringPropertyNames().associateWith { p.getProperty(it) }
        }
    }
}

/** Язык интерфейса: тег и название на самом этом языке («Русский», «Deutsch»). */
data class UiLanguage(val tag: String) {
    val nativeName: String
        get() {
            val l = Locale.forLanguageTag(tag)
            return l.getDisplayName(l).replaceFirstChar { it.titlecase(l) }
        }
}

val LocalStrings = staticCompositionLocalOf { Strings.load("en") }

/** Строка интерфейса на текущем языке. */
@Composable
fun tr(key: String, vararg args: Any?): String = LocalStrings.current(key, *args)
