package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import osmand.app.LengthUnits
import osmand.app.ThemeMode
import osmand.app.UiScale
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.i18n.UiLanguage
import java.io.File

/** Настройки приложения (язык интерфейса, единицы, тема, папка карт); вид карты — в [ConfigureMapPanel]. */
@Composable
fun SettingsPanel(
    settings: AppSettings,
    installedCount: Int,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onMapsDir: (File) -> Unit,
) {
    val t = LocalStrings.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        SectionTitle(t("general_settings_2"))
        val system = Strings.systemTag()
        ChoiceRow(
            t("preferred_locale"),
            listOf(Choice("", t("system_locale"), UiLanguage(system).nativeName)) +
                Strings.available.map { Choice(it.tag, it.nativeName, t.mapLanguageName(it.tag).takeIf { n -> n != it.nativeName }, languageKeywords(it.tag)) },
            settings.uiLanguage,
        ) { v -> onChange { it.copy(uiLanguage = v) } }
        ChoiceRow(
            t("app_ui_scale"),
            listOf(Choice(0f, t("app_ui_scale_system", (UiScale.system * 100).toInt()))) +
                UiScale.choices.map { Choice(it, "${(it * 100).toInt()} %") },
            settings.uiScale,
        ) { v -> onChange { it.copy(uiScale = v) } }
        ChoiceRow(
            t("daynight_mode_app_theme"),
            listOf(
                Choice(ThemeMode.LIGHT, t("light_theme")),
                Choice(ThemeMode.DARK, t("dark_theme")),
                Choice(ThemeMode.MAP, t("app_theme_like_map"), t("app_theme_like_map_descr")),
            ),
            settings.theme,
        ) { v -> onChange { it.copy(theme = v) } }
        SectionDivider()
        SectionTitle(t("units_and_formats"))
        ChoiceRow(
            t("coordinates_format"),
            osmand.app.CoordFormat.entries.map { f ->
                // пример — центр Тбилиси, чтобы было видно, как выглядит формат
                Choice(f, t(f.titleKey), f.format(41.69411, 44.80149))
            },
            settings.coordFormat,
        ) { v -> onChange { it.copy(coordFormat = v) } }
        ChoiceRow(
            t("unit_of_length"),
            listOf(
                Choice(LengthUnits.KM_M, t("si_km_m")),
                Choice(LengthUnits.MI_FT, t("si_mi_feet")),
                Choice(LengthUnits.MI_YD, t("si_mi_yard")),
                Choice(LengthUnits.MI_M, t("si_mi_meters")),
                Choice(LengthUnits.NM_M, t("si_nm_mt")),
            ),
            settings.units,
        ) { v -> onChange { it.copy(units = v) } }

        SectionDivider()
        SectionTitle(t("app_maps_folder"))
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

        SectionDivider()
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

        SectionDivider()
        SectionTitle(t("proxy_pref_title"))
        var proxy by remember(settings.proxy) { mutableStateOf(settings.proxy) }
        val proxyOk = proxy.isBlank() || osmand.app.AppProxy.parse(proxy) != null
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = proxy, onValueChange = { proxy = it }, singleLine = true, isError = !proxyOk,
                label = { Text(t("app_proxy_address")) }, placeholder = { Text("127.0.0.1:8118") },
                supportingText = { Text(t(if (proxyOk) "app_proxy_descr" else "app_proxy_invalid")) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = { onChange { it.copy(proxy = proxy.trim()) } }, enabled = proxyOk && proxy.trim() != settings.proxy) {
                Text(t("shared_string_apply"))
            }
        }

        SectionDivider()
        SectionTitle(t("app_for_developers"))
        SwitchRow(t("app_fps_counter"), t("app_fps_counter_descr"), settings.showDebug) { v -> onChange { it.copy(showDebug = v) } }
        Spacer(Modifier.height(24.dp))
    }
}
