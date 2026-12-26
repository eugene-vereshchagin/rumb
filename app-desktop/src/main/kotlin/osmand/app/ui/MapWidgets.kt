package osmand.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.LocationDisabled
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import osmand.app.AppSettings
import osmand.app.SunPosition
import osmand.app.WidgetKind
import osmand.app.WidgetPanel
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.bridge.Camera
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Что показывают виджеты: центр карты, координаты под курсором и т. п. */
class WidgetData(
    val camera: Camera, val cursor: Pair<Double, Double>?,
    val location: osmand.app.location.LocationState = osmand.app.location.LocationState(),
    /** Высота центра карты по файлам высот (null — нет данных). */
    val centerHeight: Float? = null,
    /** Включить/выключить отметку центра карты (значок в плашке координат центра). */
    val onToggleCenterMark: () -> Unit = {},
)

/** Виджеты одной панели (OsmAnd: левая, правая, верхняя, нижняя). */
@Composable
fun WidgetPanelColumn(s: AppSettings, panel: WidgetPanel, data: WidgetData, modifier: Modifier = Modifier) {
    val kinds = s.widgets.filter { it.panel == panel }.map { it.kind }
    if (kinds.isEmpty() || !s.shows(osmand.app.ScreenElement.panel(panel))) return
    val now by rememberMinuteClock()
    // боковые панели — одной ширины, по самому широкому виджету (как в OsmAnd)
    val side = panel == WidgetPanel.LEFT || panel == WidgetPanel.RIGHT
    Column(
        if (side) modifier.width(IntrinsicSize.Max) else modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = when (panel) {
            WidgetPanel.LEFT -> Alignment.Start
            WidgetPanel.RIGHT -> Alignment.End
            else -> Alignment.CenterHorizontally
        },
    ) {
        for (k in kinds) Widget(k, s, data, now)
    }
}

@Composable
private fun Widget(k: WidgetKind, s: AppSettings, data: WidgetData, now: Instant) {
    val t = LocalStrings.current
    val cam = data.camera
    when (k) {
        // мышь не над картой — центр карты (со своим значком), чтобы полоса не пустовала
        WidgetKind.COORDS_CURSOR -> if (data.cursor != null) CoordsWidget(Icons.Filled.Mouse, data.cursor, s)
            else CoordsWidget(Icons.Filled.CenterFocusStrong, cam.lat to cam.lon, s, data.onToggleCenterMark)
        WidgetKind.COORDS_CENTER -> CoordsWidget(Icons.Filled.CenterFocusStrong, cam.lat to cam.lon, s, data.onToggleCenterMark)
        WidgetKind.TIME -> SmallWidget(t(k.titleKey), Icons.Filled.Schedule, timeOf(t, now), null, s)
        WidgetKind.SUNRISE, WidgetKind.SUNSET, WidgetKind.SUN_POSITION -> {
            val sun = rememberSun(cam.lat, cam.lon, now)
            when (k) {
                WidgetKind.SUNRISE -> SmallWidget(t(k.titleKey), Icons.Filled.WbTwilight, sun.rise?.let { timeOf(t, it) } ?: "—", null, s)
                WidgetKind.SUNSET -> SmallWidget(t(k.titleKey), Icons.Filled.NightsStay, sun.set?.let { timeOf(t, it) } ?: "—", null, s)
                else -> {
                    // ближайшее событие и сколько до него
                    val rising = sun.rise != null && (sun.set == null || sun.rise.isBefore(sun.set))
                    val at = if (rising) sun.rise else sun.set
                    SmallWidget(
                        t(if (rising) "shared_string_sunrise" else "shared_string_sunset"),
                        if (rising) Icons.Filled.WbTwilight else Icons.Filled.NightsStay,
                        at?.let { durationOf(t, Duration.between(now, it)) } ?: "—",
                        at?.let { timeOf(t, it) }, s,
                    )
                }
            }
        }
        WidgetKind.BATTERY -> {
            val b = rememberBattery() ?: return
            SmallWidget(t(k.titleKey), if (b.charging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd, "${b.percent}", "%", s)
        }
        WidgetKind.ZOOM -> SmallWidget(t(k.titleKey), Icons.Filled.ZoomIn, "%.1f".format(t.locale, cam.zoom), null, s)
        WidgetKind.TILT -> SmallWidget(t(k.titleKey), Icons.Filled.Landscape, "%.0f".format(t.locale, cam.elevation), "°", s)
        WidgetKind.SPEED -> {
            val (v, u) = speedOf(t, data.location.fix?.speed?.takeIf { fresh(data) }, s.units)
            SmallWidget(t(k.titleKey), Icons.Filled.Speed, v, u, s)
        }
        WidgetKind.ALTITUDE -> {
            val alt = data.location.fix?.altitude?.takeIf { fresh(data) }
            val feet = s.units == osmand.app.LengthUnits.MI_FT
            SmallWidget(t(k.titleKey), Icons.Filled.Terrain,
                alt?.let { "%.0f".format(t.locale, if (feet) it / 0.3048 else it) } ?: "—", t(if (feet) "foot" else "m"), s)
        }
        WidgetKind.ALTITUDE_CENTER -> {
            val feet = s.units == osmand.app.LengthUnits.MI_FT
            SmallWidget(t("altitude"), Icons.Filled.Terrain,
                data.centerHeight?.let { "%.0f".format(t.locale, if (feet) it / 0.3048 else it.toDouble()) } ?: "—", t(if (feet) "foot" else "m"), s)
        }
        WidgetKind.GPS_INFO -> {
            val st = data.location
            val value = when (st.status) {
                osmand.app.location.LocationStatus.OFF -> t("shared_string_off")
                osmand.app.location.LocationStatus.CONNECTING -> "…"
                osmand.app.location.LocationStatus.ERROR -> t("app_location_error")
                osmand.app.location.LocationStatus.NO_FIX -> t("app_location_no_fix")
                osmand.app.location.LocationStatus.OK -> st.fix?.satellites?.toString() ?: "✓"
            }
            SmallWidget(t(k.titleKey), Icons.Filled.SatelliteAlt, value,
                st.fix?.accuracy?.takeIf { st.status == osmand.app.location.LocationStatus.OK }?.let { "±%.0f %s".format(t.locale, it, t("m")) }, s)
        }
        WidgetKind.COORDS_MY -> data.location.fix?.let { CoordsWidget(Icons.Filled.MyLocation, it.lat to it.lon, s) }
            ?: CoordsWidget(Icons.Filled.LocationDisabled, null, s)
    }
}

/** Фон виджета: обычный — почти непрозрачный, «прозрачные виджеты» — едва заметный, текст с ореолом. */
@Composable
private fun widgetColor(s: AppSettings) = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = if (s.transparentWidgets) 0.72f else 0.9f)

@Composable
private fun haloed(style: TextStyle, s: AppSettings): TextStyle =
    if (s.transparentWidgets) style.copy(shadow = Shadow(MaterialTheme.colorScheme.surface, blurRadius = 6f)) else style

/** Маленький виджет: подпись сверху, значок, значение крупно и единицы. */
@Composable
private fun SmallWidget(title: String, icon: ImageVector, value: String, unit: String?, s: AppSettings) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = widgetColor(s),
        // цвет с прозрачностью тема не узнаёт — цвет текста указать самим, иначе в тёмной теме чёрное на чёрном
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = if (s.transparentWidgets) 0.dp else 2.dp,
        modifier = Modifier.widthIn(min = 112.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)) {
            Text(title, style = haloed(MaterialTheme.typography.labelSmall, s), color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(value, style = haloed(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), s), maxLines = 1)
                if (unit != null) {
                    Spacer(Modifier.width(4.dp))
                    Text(unit, style = haloed(MaterialTheme.typography.labelMedium, s), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

/** Координаты полосой, как верхний виджет OsmAnd; щелчок копирует. */
@Composable
private fun CoordsWidget(icon: ImageVector, ll: Pair<Double, Double>?, s: AppSettings, onIcon: (() -> Unit)? = null) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1200); copied = false } }
    val text = ll?.let { s.coordFormat.format(it.first, it.second) } ?: "—"
    val dark = Color(0xFF1F2121).copy(alpha = if (s.transparentWidgets) 0.7f else 0.88f)
    Surface(shape = RoundedCornerShape(20.dp), color = dark, contentColor = Color.White) {
        Row(
            Modifier.clickable(enabled = ll != null) {
                runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
                copied = true
            }.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // у центра карты значок включает и выключает отметку центра
            if (onIcon != null) {
                val t = LocalStrings.current
                Hint(t("app_center_mark") + ": " + t(if (s.centerMark) "shared_string_on" else "shared_string_off")) {
                    Icon(icon, t("app_center_mark"), Modifier.size(22.dp).clip(CircleShape).clickable(onClick = onIcon).padding(2.dp),
                        tint = if (s.centerMark) Color(0xFFFF8A50) else Color.White.copy(alpha = 0.8f))
                }
            } else Icon(icon, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = 0.8f))
            Spacer(Modifier.width(8.dp))
            Text(
                if (copied) LocalStrings.current("copied_to_clipboard") else text,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            if (ll != null && !copied) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Filled.ContentCopy, null, Modifier.size(14.dp), tint = Color.White.copy(alpha = 0.6f))
            }
        }
    }
}

/** Текущее время, обновляется в начале каждой минуты. */
@Composable
private fun rememberMinuteClock() = produceState(Instant.now()) {
    while (true) {
        val ms = System.currentTimeMillis()
        delay(60_000 - ms % 60_000 + 50)
        value = Instant.now()
    }
}

private class Sun(val rise: Instant?, val set: Instant?)

/** Восход и закат в центре карты; пересчёт раз в минуту и при сдвиге больше чем на ~0,1°. */
@Composable
private fun rememberSun(lat: Double, lon: Double, now: Instant): Sun {
    val la = Math.round(lat * 10) / 10.0
    val lo = Math.round(lon * 10) / 10.0
    val sun by produceState(Sun(null, null), la, lo, now) {
        value = withContext(Dispatchers.Default) {
            Sun(SunPosition.nextCrossing(la, lo, rising = true, from = now), SunPosition.nextCrossing(la, lo, rising = false, from = now))
        }
    }
    return sun
}

private class Battery(val percent: Int, val charging: Boolean)

/** Заряд батареи ноутбука (Linux, /sys/class/power_supply); null — батареи нет. */
@Composable
private fun rememberBattery(): Battery? {
    val b by produceState<Battery?>(null) {
        while (true) {
            value = withContext(Dispatchers.IO) { readBattery() }
            delay(60_000)
        }
    }
    return b
}

private fun readBattery(): Battery? = runCatching {
    val dir = File("/sys/class/power_supply").listFiles()?.firstOrNull {
        File(it, "type").takeIf(File::isFile)?.readText()?.trim() == "Battery" && File(it, "capacity").isFile
    } ?: return null
    val pct = File(dir, "capacity").readText().trim().toInt()
    val status = File(dir, "status").takeIf(File::isFile)?.readText()?.trim().orEmpty()
    Battery(pct, status == "Charging" || status == "Full")
}.getOrNull()

internal fun timeOf(t: Strings, at: Instant): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(t.locale).format(at.atZone(ZoneId.systemDefault()))

private fun durationOf(t: Strings, d: Duration): String {
    val min = d.toMinutes().coerceAtLeast(0)
    return if (min >= 60) t("app_dur_h_min", min / 60, min % 60) else t("app_dur_min", min)
}


/** Место свежее (источник даёт данные), а не последнее известное. */
private fun fresh(d: WidgetData) = d.location.status == osmand.app.location.LocationStatus.OK

/** Скорость в единицах профиля: км/ч, мили/ч или узлы. */
private fun speedOf(t: osmand.app.i18n.Strings, ms: Double?, units: osmand.app.LengthUnits): Pair<String, String> {
    val (k, u) = when (units) {
        osmand.app.LengthUnits.KM_M -> 3.6 to "km_h"
        osmand.app.LengthUnits.NM_M -> 1.943844 to "nm_h"
        else -> 2.236936 to "mile_per_hour"
    }
    return (ms?.let { "%.0f".format(t.locale, it * k) } ?: "—") to t(u)
}
