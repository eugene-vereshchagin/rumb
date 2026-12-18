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
    tracks: List<osmand.model.Track> = emptyList(),
    location: osmand.app.location.LocationState = osmand.app.location.LocationState(),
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
        // свои у профиля: здесь — ведение за местом; стиль, виджеты, единицы — тоже свои у профиля
        SectionTitle(t("app_profile_section", t(settings.profile.titleKey)))
        Text(t("app_profile_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
        ChoiceRow(t("rotate_map_to"), osmand.app.MapOrientation.entries.map { Choice(it, t(it.titleKey)) }, settings.mapOrientation) { v ->
            onChange { it.copy(mapOrientation = v) }
        }
        ChoiceRow(t("app_marker_position"), listOf(Choice(false, t("position_on_map_center")), Choice(true, t("position_on_map_bottom"))),
            settings.markerLow) { v -> onChange { it.copy(markerLow = v) } }
        SwitchRow(t("auto_zoom_map"), t("app_auto_zoom_descr"), checked = settings.autoZoom) { v -> onChange { it.copy(autoZoom = v) } }
        SwitchRow(t("keep_screen_on"), t("app_keep_screen_descr"), checked = settings.keepScreenOn) { v -> onChange { it.copy(keepScreenOn = v) } }

        SectionDivider()
        SectionTitle(t("location_source"))
        val lc = settings.location
        ChoiceRow(t("location_source"), osmand.app.location.LocationKind.entries.map { Choice(it, t(it.titleKey)) }, lc.kind) { k ->
            onChange { it.copy(location = it.location.copy(kind = k,
                address = if (k == it.location.kind) it.location.address else osmand.app.location.LocationConfig.defaultAddress(k))) }
        }
        when (lc.kind) {
            osmand.app.location.LocationKind.GPSD, osmand.app.location.LocationKind.NMEA_TCP, osmand.app.location.LocationKind.NMEA_DEVICE,
            osmand.app.location.LocationKind.ADB -> {
                var addr by remember(lc.kind, lc.address) { mutableStateOf(lc.address) }
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(addr, { addr = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text(t(when (lc.kind) {
                            osmand.app.location.LocationKind.NMEA_DEVICE -> "app_location_device"
                            osmand.app.location.LocationKind.ADB -> "app_location_adb_serial"
                            else -> "app_location_address"
                        })) },
                        supportingText = { Text(t(when (lc.kind) {
                            osmand.app.location.LocationKind.GPSD -> "app_location_gpsd_descr"
                            osmand.app.location.LocationKind.NMEA_TCP -> "app_location_nmea_tcp_descr"
                            osmand.app.location.LocationKind.ADB -> "app_location_adb_descr"
                            else -> "app_location_nmea_device_descr"
                        })) })
                    OutlinedButton(onClick = { onChange { it.copy(location = it.location.copy(address = addr.trim())) } },
                        enabled = addr.trim() != lc.address && (addr.isNotBlank() || lc.kind == osmand.app.location.LocationKind.ADB)) { Text(t("shared_string_apply")) }
                }
            }
            osmand.app.location.LocationKind.SIMULATION -> {
                val recorded = tracks.filter { it.kind == osmand.model.TrackKind.RECORDED && it.stats.points > 1 }
                    .sortedByDescending { it.stats.start ?: "" }
                ChoiceRow(t("app_location_sim_track"), listOf(Choice<String?>(null, t("app_location_sim_none"))) +
                    recorded.map { Choice<String?>(it.id, it.name) }, lc.simTrackId) { id ->
                    onChange { it.copy(location = it.location.copy(simTrackId = id)) }
                }
                ChoiceRow(t("app_location_sim_speed"), listOf(1, 2, 5, 10, 30).map { Choice(it, "×$it") }, lc.simSpeedup) { v ->
                    onChange { it.copy(location = it.location.copy(simSpeedup = v)) }
                }
            }
            osmand.app.location.LocationKind.OFF -> {}
        }
        if (lc.kind != osmand.app.location.LocationKind.OFF) {
            val f = location.fix
            val line = when (location.status) {
                osmand.app.location.LocationStatus.OFF -> t("shared_string_off")
                osmand.app.location.LocationStatus.CONNECTING -> t("app_location_connecting")
                osmand.app.location.LocationStatus.NO_FIX -> t("app_location_no_fix")
                osmand.app.location.LocationStatus.ERROR -> t("app_location_error") + ": " + (location.message ?: "")
                osmand.app.location.LocationStatus.OK -> settings.coordFormat.format(f!!.lat, f.lon) +
                    (f.accuracy?.let { " · ±%.0f %s".format(t.locale, it, t("m")) } ?: "") +
                    (f.satellites?.let { " · " + t("app_location_sats", it) } ?: "")
            }
            Text(line, style = MaterialTheme.typography.bodySmall,
                color = if (location.status == osmand.app.location.LocationStatus.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        }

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
