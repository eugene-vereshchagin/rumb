package osmand.app.ui

import osmand.app.i18n.Strings
import java.text.DateFormat
import java.util.Date

/** Размер файла: «286 МБ», «1,2 ГБ» на языке интерфейса. */
fun Strings.formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> this("app_size_gb", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> this("app_size_mb", bytes / (1L shl 20).toDouble())
    else -> this("app_size_kb", bytes / 1024.0)
}

fun Strings.formatDate(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(millis))
