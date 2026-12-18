package osmand.app.places

/** Поиск по своим данным по-русски и латиницей: «svaneti» находит «Сванети», «Казбеги» — «Kazbegi». */
object Translit {
    private val map = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e", 'ж' to "zh", 'з' to "z",
        'и' to "i", 'й' to "i", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r",
        'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "sch",
        'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya",
    )

    /** Нижний регистр, кириллица → латиница, частые латинские варианты сведены (kh→h, w→v, y→i). */
    fun key(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (ch in s.lowercase()) sb.append(map[ch] ?: ch.toString())
        return sb.toString().replace("kh", "h").replace("w", "v").replace("y", "i").replace("j", "i")
    }

    /** Для имён репозиториев: латиница, цифры и «-» («Сванети 2027» → «svaneti-2027»). */
    fun slug(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) sb.append(map[ch] ?: ch.toString())
        return sb.toString().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "trip" }.take(60)
    }

    /** Совпадает ли [text] с запросом [query] (уже приведённым через [key]) хоть как. */
    fun matches(text: String, query: String, queryKey: String): Boolean =
        text.contains(query, ignoreCase = true) || key(text).contains(queryKey)
}
