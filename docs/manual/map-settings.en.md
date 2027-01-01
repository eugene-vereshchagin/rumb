---
title: "Label language and map settings"
description: "Label language by country, Latin script and transliteration, style, day and night, terrain, contours and base layers."
weight: 50
---

## Label language {#labels}

{ui:app_menu_map} → {ui:app_cfg_map}, the first section: a language from the OsmAnd list, Latin script where there is no translation, and the local name next to it if you like.

{{< shot file="map-settings" title="Map settings" >}}At the top, the map language and the rules by country; below, the style and the other settings.{{< /shot >}}

## Language by country {#label-rules}

{ui:app_labels_by_country} holds rules “country → language, transliteration, local names”. The switch is off at first; when you first turn it on, a rule appears for the country on the screen, with the current language. For example, you can choose English and transliteration for Georgia and French for France.

“Add: <country>” makes a rule for the country that fills most of the screen right now; {ui:app_labels_add_other} does it for any country, from a list with search. Elsewhere the language chosen above applies.

The whole screen uses one language, set by the country that fills most of it (on a tilted map the foreground counts more than the distance), so near a border the neighbouring country is labelled the same way. A small lead does not switch the language, so it does not jump back and forth. The phone has no rules by country yet. Each [profile](/docs/driving/) has its own rules.

## What’s on the map {#layers}

Menu → {ui:app_layers}, the round button on the map, or Ctrl+L. Everything visible is switched on here: the map, your points and tracks, places and peaks, terrain, trails, online layers, the grid. Each section shows what is on in it under its title. How it looks (language, style, size) is in {ui:app_cfg_map}.

{{< shot file="map-layers" title="{ui:app_layers}" >}}Satellite chosen; the names come from the OsmAnd map, your points are on top.{{< /shot >}}

{{< shot file="general-staff-3d" title="A General Staff map in 3D" >}}A Soviet General Staff map over 3D terrain, with peak flags. The Main Caucasian Range.{{< /shot >}}

{{< shot file="peaks" title="{ui:app_quick_peaks}" >}}The same mountains on the OsmAnd map: flags with the height and name.{{< /shot >}}

- **{ui:app_layers_base}.** {ui:app_layer_osmand} is your downloaded maps, no internet needed. Instead of it you can choose satellite images (Esri, Sentinel-2) or an online map: General Staff maps (1 km everywhere, 500 m and 250 m in places; where there is no sheet, the OsmAnd map shows through), OpenTopoMap, Esri Topo, OpenStreetMap, OSM Humanitarian, CyclOSM, ÖPNVKarte. To go back, choose {ui:app_layer_osmand} again.
- **{ui:app_layers_second}** puts one more map, half transparent, over the chosen one: for example, OpenStreetMap over a General Staff map.
- **{ui:app_on_own}.** {ui:app_quick_my_points} and {ui:app_quick_my_tracks} switch the whole layer; what exactly it shows is marked with the eye in {ui:app_points_tracks}. Under each switch you see how many are marked; {ui:app_own_show_all} and {ui:app_own_hide_all} change all the marks at once. Marking with the eye also turns the layer on.
- **{ui:app_layers_lines}.** Each has its own switch: Wikimapia outlines and names, public GPS tracks, hiking, cycling and horse routes, ski pistes, railways, sea marks. {ui:shared_string_terrain} has contours, 3D, hillshade, slope and colour by height from downloaded files. Each has its own transparency. Your points and tracks are always on top.
- **Wikimapia.** The image does not name every place. With a free key ({ui:app_wikimapia_key_enter} under the layer) you see the name when you point at a place, and a click opens its description with a photo. It works once the map is close enough; what you have viewed is saved to disk. The key is stored only on this computer.
- **{ui:app_quick_peaks}**: flags with the height and name over the mountains around, no internet needed; in {ui:app_on_places}, and the same switch is in {ui:app_highlight}. Heights come from OSM: a peak without a height has no flag. Where it is crowded, the highest ones stay; zoom in and the rest appear. Shown from zoom 9, best on a tilted map. Click a flag for details.
- **{ui:app_quick_borders}**: bright lines over the map, thick magenta between countries, thin purple between regions (from zoom 5). They follow the terrain, so a border stays clear on a tilted 3D map and on satellite images. You can keep only {ui:app_borders_countries} or only {ui:app_borders_regions}. It is in {ui:app_on_places}, and the same switch is in {ui:app_highlight}. The lines come from downloaded maps, no internet needed.
- {ui:app_layer_file} opens a ready-made map in a single file: `.sqlitedb` (OsmAnd, RMaps, Locus, SAS.Planet) or `.mbtiles`, made of JPEG or PNG images. Works without the internet. The file stays where it is and is not copied; removing the map from the list leaves the file alone. If the map does not cover the place on the screen, Rumb moves to where it does. Yandex maps use a different projection, which is detected and corrected by itself; if the file has no mark and the map looks shifted, add it again with {ui:app_layer_file_yandex} on.
- {ui:app_layer_folder} opens a folder: `.sqlitedb` and `.mbtiles` files you put there (subfolders work too) show up among the maps by themselves, and removed ones disappear. The map is named as the file says inside, or else by the file name. If a file cannot be read, a line under the list of maps says so.
- {ui:app_layer_add} takes any map with an address like `https://…/{z}/{x}/{y}.png`; use `{-y}` if rows are counted from the bottom.

No layer needs a key or registration. Images are downloaded only for the place on the screen, saved to disk and then visible offline; after 30 days they are refreshed when there is a chance. {ui:app_online_offline} shows only what is saved. The same place shows how much space is used and has {ui:app_layers_cache_clear}. Whose maps they are is written in the bottom right corner. Each [profile](/docs/driving/) has its own layers.

## Your own OsmAnd maps {#own}

A map is a folder inside the maps folder. It holds one or more `.obf` files and, if you want a look of its own, a `.render.xml` style (OsmAnd style format). The folder name is the map name:

```
My places/
    places.obf
    style.render.xml
```

It is picked up at the next start and appears in {ui:app_layers}, under {ui:app_layers_own}: the switch removes it from the map, search and routing, while the files stay. Downloaded regions are kept in folders too and can be switched off with the eye in the list of installed maps. Terrain has its own switch.

Loose `.obf` and height files in the maps folder are moved into folders at start.

A map with a style is drawn above all layers, satellite included. Without a style it is drawn as part of the OsmAnd map.

## A basemap for the phone without internet {#offline}

Menu → {ui:app_offline}. Images of the chosen area are downloaded into one `.sqlitedb` file.

1. **{ui:app_offline_map}**: Sentinel-2 satellite, OpenTopoMap or your own map by address. Esri and OpenStreetMap forbid downloading in advance, so they are not here.
2. **{ui:app_offline_where}**: everything on the screen; an outline you click on the map; a strip along the route you built or a track (1–20 km on each side). The frame on the map shows what goes into the file.
3. **Detail**: down to which Z level. Each next level has four times more images. For Sentinel-2 going beyond Z14 adds almost nothing: the imagery is 10 m per pixel.
4. {ui:app_offline_start} You can save straight to a USB stick. A stopped download continues if you start it with the same area.

On the phone: Rumb menu → “Import map from file” → choose the file in memory or on a USB stick → select the map in the list. Files that SASPlanet saves for OsmAnd work there too.

## Everything else {#other}

Map style (all OsmAnd styles and {ui:app_style_road}), day and night, terrain ({ui:relief_3d} with shadows; mountains can be drawn taller than they are, up to 500%: {ui:app_highlight}, “{ui:app_mountain_height}”), {ui:rendering_attr_contourLines_name} and {ui:show_borders_of_downloaded_maps} are OsmAnd settings, carried over as they are. Terrain and contour files are downloaded in [“Maps”](/docs/maps-download/).

{{< shot file="terrain-ridge" title="{ui:relief_3d}" >}}The Main Caucasian Range, Dombay and Teberda: an offline map with terrain and shadows.{{< /shot >}}

{{< see-also "features#desktop" "docs/search" "docs/maps-download" >}}
