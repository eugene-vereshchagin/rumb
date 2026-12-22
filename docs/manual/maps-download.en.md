---
title: "Downloading maps"
description: "The OsmAnd catalog as a tree with search, detail presets, selecting an area with the mouse, maps around your points, heights and contours."
weight: 40
---

{ui:app_kind_maps} → {ui:shared_string_download}. The files come from the OsmAnd catalog, the same as on the phone.

{{< shot file="maps-download" title="Maps" >}}The region tree, detail presets, installed maps with updates.{{< /shot >}}

- **A tree** “world → country → region” with search across all names: “voronezh” → Voronezh Oblast.
- **{ui:app_download_all}** for a region. “How much detail to download”: Light (roads only), Map, Map + Wikipedia, Mountains (contours and 3D terrain), Everything. The set can be adjusted with checkboxes: {ui:app_kind_maps} or {ui:app_kind_roads}, {ui:app_kind_wiki}, {ui:app_kind_contours}, {ui:app_kind_heightmaps}. What a region lacks is taken from its parent region.
- **{ui:app_select_area}** (the icon to the right of the search): a rectangle drawn with the mouse → the smallest regions it touches.
- **{ui:app_select_mine_hint}** (the icon next to it) — the regions under all your data, with one button.
- More than 5 GB asks for confirmation. Two files download at a time; the rest wait in a queue.
- **Downloaded map borders** at small zooms: green — downloaded, orange — an update is available.

{{< see-also "docs/install" "docs/map-settings" "features#desktop" >}}
