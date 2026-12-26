package osmand.bridge

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File

/**
 * Данные, которых в репозитории нет: папка или файл из свойства [property] (в Gradle — `-PsearchObf=…`).
 * Не задано — тест в отчёте «пропущен», а не «пройден»; задано, но такого пути нет — ошибка.
 */
fun requested(property: String): File {
    val path = System.getProperty(property)
    assumeTrue(path != null, "нужно свойство $property")
    return File(path).also { require(it.exists()) { "$property: нет $path" } }
}
