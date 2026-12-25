package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.AppPaths
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import java.io.File

/** Папка карт — внизу «Загрузки регионов»: одной строкой, поле — по «Изменить». */
@Composable
fun MapsFolder(settings: AppSettings, installedCount: Int, onMapsDir: (File) -> Unit) {
    val t = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("app_maps_folder"), style = MaterialTheme.typography.bodyMedium)
                Text(settings.mapsDir.absolutePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { open = !open }) { Text(t(if (open) "shared_string_close" else "app_sync_change")) }
        }
        if (!open) return@Column
        var path by remember(settings.mapsDir) { mutableStateOf(settings.mapsDir.absolutePath) }
        val dir = File(path.trim())
        val changed = dir.absoluteFile != settings.mapsDir.absoluteFile
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                singleLine = true,
                label = { Text(t("app_path")) },
                supportingText = {
                    Text(
                        when {
                            !changed -> t("app_maps_in_folder", installedCount)
                            dir.isDirectory -> t("app_folder_exists_apply")
                            else -> t("app_folder_will_be_created")
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { dir.mkdirs(); onMapsDir(dir) }, enabled = changed && path.isNotBlank()) {
                    Text(t("shared_string_apply"))
                }
                TextButton(onClick = { path = AppPaths.defaultMapsDir.absolutePath }) { Text(t("shared_string_default")) }
            }
        }
    }
}

/** Хранилище точек и треков — в «Синхронизации». */
@Composable
fun StoreFolder(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    SectionTitle(t("app_store_folder"))
    var store by remember(settings.storeDir) { mutableStateOf(settings.storeDir.absolutePath) }
    val storeChanged = File(store.trim()).absoluteFile != settings.storeDir.absoluteFile
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = store, onValueChange = { store = it }, singleLine = true,
            label = { Text(t("app_path")) },
            supportingText = { Text(t(if (storeChanged) "app_store_after_restart" else "app_store_descr")) },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onChange { it.copy(storeDir = File(store.trim()).absoluteFile) } }, enabled = storeChanged && store.isNotBlank()) {
                Text(t("shared_string_apply"))
            }
            TextButton(onClick = { store = AppPaths.defaultStoreDir.absolutePath }) { Text(t("shared_string_default")) }
        }
    }
}
