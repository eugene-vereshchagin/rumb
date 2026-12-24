---
title: "Label language and map settings"
description: "Label language by country, Latin script and transliteration, style, day and night, terrain, contours and base layers."
weight: 50
---

## Label language {#labels}

The {ui:map_locale} button in “Quick buttons” (Ctrl+L), or {ui:shared_string_settings} → {ui:app_cfg_map}, the first section: a language from the OsmAnd list, Latin script where there is no translation, and the local name next to it if you like.

{{< shot file="map-settings" title="Map settings" >}}At the top, the map language and the rules by country; below, the style and the other settings.{{< /shot >}}

## Language by country {#label-rules}

{ui:app_labels_by_country} holds rules “country → language, transliteration, local names”. The switch is off at first; when you first turn it on, these rules appear right away:

| Where | Labels |
|---|---|
| Georgia | English and transliteration |
| Armenia | Russian and transliteration |
| Russia | Russian |

“Add: <country>” makes a rule for the country the map centre is over right now; {ui:app_labels_add_other} does it for any country, from a list with search. Elsewhere the language chosen above applies.

The country is taken from the map centre and the whole screen uses one language, so near a border the neighbouring country is labelled the same way. The phone has no rules by country yet. Each [profile](/docs/driving/) has its own rules.

## Map layers {#layers}

Menu → {ui:app_layers} (or the quick settings button on the map). Everything that can be put on the map, in one list.

{{< shot file="map-layers" title="Map layers" >}}Esri satellite under the labels of the main map, your points on top.{{< /shot >}}

- At the top, **{ui:app_layers_shown}**: the eye removes a layer, the slider changes its transparency, the arrows change the order. The main map is always at the bottom; its labels, your points and tracks are always on top. If a layer has labels of its own and names double, hide the main map with its eye.
- Below are the other layers; a click turns one on. {ui:app_layers_base}: Esri satellite, Sentinel-2, OpenTopoMap, Esri Topo, OpenStreetMap, OSM Humanitarian, CyclOSM, ÖPNVKarte. {ui:app_layers_lines}: public GPS tracks, hiking, cycling and horse routes, ski pistes, railways, sea marks. {ui:app_layers_terrain}: hillshade, slope, colour by height.
- {ui:app_layer_add} takes any map with an address like `https://…/{z}/{x}/{y}.png`; use `{-y}` if rows are counted from the bottom.

No layer needs a key or registration. Images are downloaded only for the place on the screen, saved to disk and then visible offline; after 30 days they are refreshed when there is a chance. {ui:app_online_offline} shows only what is saved. The same place shows how much space is used and has {ui:app_layers_cache_clear}. Whose maps they are is written in the bottom right corner. Each [profile](/docs/driving/) has its own layers.

## Everything else {#other}

Map style (all OsmAnd styles and {ui:app_style_road}), day and night, terrain ({ui:relief_3d} with vertical exaggeration up to ×5 and shadows), {ui:rendering_attr_contourLines_name} and {ui:show_borders_of_downloaded_maps} are OsmAnd settings, carried over as they are. Terrain and contour files are downloaded in [“Maps”](/docs/maps-download/).

{{< see-also "features#desktop" "docs/search" "docs/maps-download" >}}
