package osmand.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.AppPaths
import osmand.app.AppSettings
import osmand.app.diag.BuildInfo
import osmand.app.diag.Diagnostics
import osmand.app.diag.ProjectLinks
import osmand.app.i18n.LocalStrings
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** «О программе»: версия и сборка, система, где что лежит на диске, ссылки, лицензии. */
@Composable
fun AboutPanel(s: AppSettings, build: BuildInfo = BuildInfo.current) {
    val t = LocalStrings.current
    var copied by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        SelectionContainer {
            Column {
                Text("${t("app_name")} ${build.version}", Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), style = MaterialTheme.typography.headlineSmall)
                Text(t("app_about_what"), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
                SectionTitle(t("app_about_build"))
                Fact(t("app_about_commit"), listOfNotNull(build.commit, build.date).joinToString(", "))
                Fact(t("app_about_core"), build.core)
                Fact("OsmAnd", build.osmand)
                Fact(t("app_about_system"), listOf("os.name", "os.version", "os.arch").joinToString(" ") { System.getProperty(it) })
                Fact("Java", System.getProperty("java.version"))
            }
        }
        OutlinedButton(onClick = {
            copied = runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(Diagnostics.system()), null) }.isSuccess
        }, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { Text(t(if (copied) "app_about_copied" else "app_about_copy")) }

        SectionTitle(t("app_about_links"))
        for ((key, url) in listOf("app_about_manual" to ProjectLinks.manual(t.tag), "app_about_news" to ProjectLinks.RELEASES,
            "app_about_source" to ProjectLinks.REPO, "app_about_licenses" to ProjectLinks.LICENSES))
            LinkRow(t(key), url.removePrefix("https://")) { openInBrowser(url) }

        SectionTitle(t("app_about_folders"))
        for ((key, dir) in listOf("app_maps_folder" to s.mapsDir, "app_store_folder" to s.storeDir, "shared_string_settings" to AppPaths.configDir,
            "app_about_logs" to AppPaths.stateDir, "app_about_cache" to AppPaths.cacheDir))
            LinkRow(t(key), dir.path) { openFolderInSystem(dir) }

        SectionTitle(t("app_about_rights"))
        Text(t("app_about_text"), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Fact(name: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp)) {
        Text(name, Modifier.width(130.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
