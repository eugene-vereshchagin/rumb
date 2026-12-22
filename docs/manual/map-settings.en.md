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

## Everything else {#other}

Map style (all OsmAnd styles and {ui:app_style_road}), day and night, terrain ({ui:relief_3d} with vertical exaggeration up to ×5 and shadows; {ui:app_terrain_layer} — hillshade, slope or colour by height, with transparency), {ui:rendering_attr_contourLines_name} and {ui:show_borders_of_downloaded_maps} are OsmAnd settings, carried over as they are. Online base layers (OSM, OpenTopoMap, Esri satellite, CyclOSM) with a disk cache were added by Rumb. Terrain and contour files are downloaded in [“Maps”](/docs/maps-download/).

{{< see-also "features#desktop" "docs/search" "docs/maps-download" >}}
