---
title: "Screen, widgets and buttons"
description: "What can be removed from the screen, widgets along the edges, the quick-button bar, buttons instead of drop-down menus."
weight: 60
---

## Buttons instead of menus {#choices}

Any choice of up to 16 options is buttons, one click, with a note on the selected one below them. A window with search is only for long lists (languages, all folders). Before, the compass, day and night, theme and coordinate format took a window and two clicks.

## Map button bar {#quick-bar}

A column of toggles at the left edge. A button is one click; a group is a button with its own icon — a click opens its menu, and it shows a count of what's switched on. Actions: layers (my points, my tracks, contours, terrain, Wikipedia, satellite, the UTM/MGRS grid, distance rings), sets of places at any zoom, map looks, day and night.

The round button at the top (Ctrl+L) opens the {ui:app_layers} page: [all the toggles at once](/docs/map-settings/#layers). The round search, route and highlight buttons open their own pages; while a page is open its button is lit, and a second click closes it.

- {ui:app_quick_map_poi} — places from the downloaded maps with their labels: turn it off and they are gone from the map.
- {ui:app_quick_any_zoom_poi} — everything switched on stays visible when zoomed out: your points and the places from the maps (thinned out so the icons don't merge).
- {ui:app_poi_layer_title} — separate buttons by type: water, fuel, lodging. The sets themselves are edited on the {ui:app_layers} page, {ui:app_place_sets_edit}: name, color, place types, order; {ui:app_place_sets_new} and {ui:app_place_sets_standard} are there too. All profiles share the same sets, and they are kept on this computer.

To edit: {ui:shared_string_settings} → {ui:app_cfg_screen} → {ui:app_qb_title} — order, removing, {ui:app_qb_to_group}, a group's name and icon, {ui:app_qb_reset}. Each profile has its own bar.

## Configure screen {#screen}

{ui:shared_string_settings} → {ui:app_cfg_screen}:

- widgets along the four edges: add, remove, reorder, move; {ui:map_widget_transparent};
- every widget panel and every button (menu, profile, search, what’s on the map, route, ruler, recording, 3D, {ui:shared_string_my_location}, zoom, scale bar) can be turned off; the compass — always, when rotated or hidden. Without the menu button, use F10;
- the map centre mark (a cross) is turned on in {ui:app_layers} → {ui:app_on_marks} and by the icon in the {ui:coordinates_widget_map_center} widget and removed by the {ui:app_center_mark_hide} item in the right-click menu.

Widgets: coordinates under the cursor and of the map centre (a click copies them), time, the sun's position, sunrise and sunset, battery, speed, elevation, GPS.

{{< see-also "docs/driving" "docs/map-basics" >}}
