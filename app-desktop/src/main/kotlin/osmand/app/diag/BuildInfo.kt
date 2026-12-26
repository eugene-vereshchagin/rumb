package osmand.app.diag

import java.util.Properties

/** Из чего собрана программа: build.properties пишет сборка (VERSION, git, scripts/third-party.lock). */
class BuildInfo(private val p: Properties, os: String = System.getProperty("os.name"), arch: String = System.getProperty("os.arch")) {
    private fun value(key: String) = p.getProperty(key)?.takeIf { it.isNotBlank() }

    val version: String = value("version") ?: "dev"
    val commit: String? = value("commit")
    /** День коммита, из которого собрано. */
    val date: java.time.LocalDate? = value("date")?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
    val osmand: String? = value("OSMAND_REV")?.take(8)
    /** Ядро карты — для этой системы. */
    val core: String? = value("CORE_${platform(os, arch)}_ASSET")?.removePrefix("osmand-core-")?.removeSuffix(".zip")

    companion object {
        val current: BuildInfo by lazy {
            BuildInfo(Properties().apply { BuildInfo::class.java.getResourceAsStream("/build.properties")?.use { load(it) } })
        }

        private fun platform(os: String, arch: String) = when {
            os.startsWith("Windows") -> "WINDOWS"
            os.startsWith("Mac") -> if (arch == "aarch64") "MACOS_ARM64" else "MACOS_X64"
            else -> "LINUX"
        }
    }
}

/** Адреса проекта. */
object ProjectLinks {
    const val REPO = "https://github.com/eugene-vereshchagin/rumb"
    const val RELEASES = "$REPO/releases"
    const val LICENSES = "$REPO/blob/main/NOTICE.md"
    const val SITE = "https://rumb.dmesg.online"
    /** Руководство: по-русски или по-английски. */
    fun manual(lang: String) = if (lang == "ru") "$SITE/ru/docs/" else "$SITE/en/docs/"
}
