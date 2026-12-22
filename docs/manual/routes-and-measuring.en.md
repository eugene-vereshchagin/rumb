---
title: "Route, ruler and targets"
description: "Road routing with the OsmAnd engine, avoiding a road, places along the route, the ruler, targets and rings."
weight: 90
---

Routes are built by the OsmAnd engine on the downloaded maps, without internet. Rumb added mouse control and saving the plan to the store.

{{< shot file="route" title="Route" >}}{{< /shot >}}

## Route {#route}

The {ui:app_route} panel — from the menu, with the button on the map or with “from here / to here / via” in the right-click menu. Profiles: Driving, Cycling, Walking, Horse, Moped, Skiing, Boat, Straight line. A click adds a point, a right click adds “via”, points can be dragged with the mouse, Ctrl+Z undoes. Results: length, time, climbs and descents, paved and unpaved. {ui:app_osm_note_queue} makes a plan in “Points and tracks”; {ui:app_route_edit} in the plan's card opens it again.

- **Avoid this road** — in the right-click menu (not with “Straight line”); avoided roads show as a red dashed line and as a list in the panel.
- **Along the route** — places by category (water, fuel, lodging…) in a band of 200 m – 3 km, listed by distance along the route.

## Ruler {#ruler}

Ctrl+M, the button on the map or {ui:app_measure_from_here}. A click adds a point; a right click, Backspace or Ctrl+Z removes the last one; Esc closes. Length, the last segment, climb and descent from height files.

## Targets and rings {#targets}

{ui:app_target_set} — in the right-click menu or in the point card — up to 5 targets in different colours; a badge at the top shows the distance and direction from your position or the map centre. {ui:app_quick_rings} — 5 rings with a step that follows the zoom.

{{< see-also "docs/tracks" "docs/driving" "features#from-osmand" >}}
