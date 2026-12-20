package osmand.model.gpx

import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.Closeable
import java.io.InputStream

/**
 * Потоковое чтение XML на XmlPullParser (kxml2): на Android он встроен, StAX (`javax.xml.stream`)
 * там нет. На ПК — тот же kxml2 из зависимостей.
 *
 * Пространства имён не обрабатываются: префикс у имён элементов и атрибутов отбрасывается
 * (`osmand:color` → `color`), так что файл с необъявленным префиксом тоже читается.
 * DTD и внешние сущности kxml2 не загружает.
 */
internal class XmlReader(input: InputStream) : Closeable {
    private val p = KXmlParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        // кодировка — из BOM или объявления <?xml?>, по умолчанию UTF-8
        setInput(input, null)
    }

    /** Есть ли ещё события (как в StAX: после [END_DOCUMENT] — нет). */
    fun hasNext(): Boolean = p.eventType != XmlPullParser.END_DOCUMENT

    private var rootClosed = false

    /**
     * Следующее событие: [START_ELEMENT], [END_ELEMENT], [CHARACTERS] или [END_DOCUMENT]. Ошибка
     * разбора — [XmlError]. Что-то кроме пробелов после конца корневого элемента — тоже ошибка, как
     * в StAX (kxml2 читал бы дальше): лишний «</gpx>» посреди трека — битый хвост.
     */
    fun next(): Int = guard {
        val e = p.next()
        if (rootClosed && e != XmlPullParser.END_DOCUMENT && !(e == XmlPullParser.TEXT && p.isWhitespace)) {
            throw XmlPullParserException("content after the root element", p, null)
        }
        if (e == XmlPullParser.END_TAG && p.depth == 1) rootClosed = true
        when (e) {
            XmlPullParser.START_TAG -> START_ELEMENT
            XmlPullParser.END_TAG -> END_ELEMENT
            XmlPullParser.TEXT -> CHARACTERS
            XmlPullParser.END_DOCUMENT -> END_DOCUMENT
            else -> OTHER
        }
    }

    /** Имя текущего элемента без префикса. */
    val localName: String get() = p.name.substringAfter(':')

    /** Текст текущего события [CHARACTERS] (CDATA и сущности уже слиты в него). */
    val text: String get() = p.text

    fun attr(name: String): String? {
        for (i in 0 until p.attributeCount) if (p.getAttributeName(i).substringAfter(':') == name) return p.getAttributeValue(i)
        return null
    }

    fun attrs(): Map<String, String> =
        (0 until p.attributeCount).associate { p.getAttributeName(it).substringAfter(':') to p.getAttributeValue(it) }

    /** Текст простого элемента (стоим на его начале); после вызова стоим на его конце. */
    fun elementText(): String = guard { p.nextText() }

    override fun close() {}

    private inline fun <T> guard(block: () -> T): T =
        try { block() } catch (e: XmlPullParserException) { throw XmlError(e) }

    companion object {
        const val START_ELEMENT = 1
        const val END_ELEMENT = 2
        const val CHARACTERS = 3
        const val END_DOCUMENT = 4
        const val OTHER = 0
    }
}

/** Битый XML (в том числе оборванный хвост). */
class XmlError(cause: Throwable) : java.io.IOException(cause.message, cause)
