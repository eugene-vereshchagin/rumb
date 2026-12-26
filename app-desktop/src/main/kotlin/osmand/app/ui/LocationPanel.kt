package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings

/** «Местоположение и движение»: откуда берётся своё место (одно на все профили) и как карта за ним ведётся (своё у профиля). */
@Composable
fun LocationPanel(settings: AppSettings, tracks: List<osmand.model.Track>, location: osmand.app.location.LocationState,
                  onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        SectionTitle(t(PageRow.LOCATION_SOURCE.key))
        val lc = settings.location
        ChoiceRow(t(PageRow.LOCATION_SOURCE.key), osmand.app.location.LocationKind.offered(lc.kind).map { Choice(it, t(it.titleKey)) }, lc.kind) { k ->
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
                ChoiceRow(t(PageRow.SIM_TRACK.key), listOf(Choice<String?>(null, t("app_location_sim_none"))) +
                    recorded.map { Choice<String?>(it.id, it.name) }, lc.simTrackId) { id ->
                    onChange { it.copy(location = it.location.copy(simTrackId = id)) }
                }
                ChoiceRow(t(PageRow.SIM_SPEED.key), listOf(1, 2, 5, 10, 30).map { Choice(it, "×$it") }, lc.simSpeedup) { v ->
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
        SectionTitle(t("app_profile_section", t(settings.profile.titleKey)))
        Text(t("app_profile_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
        ChoiceRow(t(PageRow.ROTATE_MAP.key), osmand.app.MapOrientation.entries.map { Choice(it, t(it.titleKey)) }, settings.mapOrientation) { v ->
            onChange { it.copy(mapOrientation = v) }
        }
        ChoiceRow(t(PageRow.MARKER_POSITION.key), listOf(Choice(false, t("position_on_map_center")), Choice(true, t("position_on_map_bottom"))),
            settings.markerLow) { v -> onChange { it.copy(markerLow = v) } }
        SwitchRow(t(PageRow.AUTO_ZOOM.key), t("app_auto_zoom_descr"), checked = settings.autoZoom) { v -> onChange { it.copy(autoZoom = v) } }
        SwitchRow(t(PageRow.KEEP_SCREEN_ON.key), t("app_keep_screen_descr"), checked = settings.keepScreenOn) { v -> onChange { it.copy(keepScreenOn = v) } }
        Spacer(Modifier.height(24.dp))
    }
}
