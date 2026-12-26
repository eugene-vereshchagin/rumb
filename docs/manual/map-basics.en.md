---
title: "The map on the desktop"
description: "How the map works in Rumb: the mouse, tilt and 3D, the right-click menu, your point's menu, the main menu and keys."
weight: 20
---

The map is the OsmAnd engine and the same offline `.obf` maps as on the phone. Everything the map can do (styles, terrain, icons) comes from OsmAnd. Rumb added mouse and keyboard control.

{{< shot file="map-terrain" title="The main screen" >}}The map across the screen, your points and a track on top, widgets along the edges.{{< /shot >}}

## Mouse {#mouse}

- **Dragging** with the left button pans the map. The wheel zooms, a double click zooms in.
- **Right button, up and down** tilts, left and right rotates. The “3D” button on the map (on a tilted map it reads “2D”) switches between a 45° tilt and the flat map. Tilt goes down to 20° above the horizon.
- **A click on your point** opens its card at the side; if the point would end up under the card, the map shifts. While the card is open, you can drag the point to a new spot with the mouse.
- **A right click on your point** opens the point menu, as in OsmAnd (below).
- **A right click on an empty spot** opens the place menu: icon buttons at the top — {ui:favourites_context_menu_add}, {ui:app_route_to_here}, {ui:app_target_set}, {ui:app_measure_from_here}, {ui:shared_string_copy} (coordinates); below them the coordinates, the elevation from height files, {ui:app_route_from_here}, {ui:app_route_via}, {ui:app_avoid_road} (not with the “Straight line” route), {ui:app_osm_note_here}.
- **A click on a map icon** (a café, a peak, a town) shows the name, type and details: elevation, opening hours, phone, website. {ui:favourites_context_menu_add} takes the name; there is also {ui:app_osm_poi_edit}.
- **A click on a river, road or trail** highlights it whole, with its length and surface. The line can be saved as a plan.
- **A click on a track** opens its card; the selected track is drawn thicker. A right click opens the place menu with this track in its first line.

## Your point's menu {#point-menu}

The author's request (22.12.2026): “clicking a point gives no menu for edits, only photos”. Now a right click on your point gives a menu, as in OsmAnd:

{{< shot file="point-menu" title="The point menu" >}}A header with the name, status and folder; a row of buttons; the status in one click.{{< /shot >}}

- header: name, “status · folder” (the short folder name), description;
- buttons: Edit, Route to here, Set as target, Measure distance from here, Share;
- status — in one click;
- Move: a cross in the centre, the map moves under it (or click the new spot), Enter applies, Esc cancels;
- Add photo, coordinates, elevation, route from here and via, avoid, OSM note, Delete — with confirmation.

## Main menu {#menu}

The menu button in the top left corner or F10. The menu and each of its pages open in one column on the left and push the map aside: the buttons on the map stay visible. On every page and card, “←” or Esc goes one step back to where you came from (the previous page, the menu or the map) and “✕” closes it. The menu can be pinned; a page then opens next to it. When not pinned, it closes when you click the map or press Esc.

**{ui:app_find_setting}** is the field at the top of the menu. Type it in your own words (“peak flags”, “crosshair”, “isolines”): a toggle can be switched right in the results, and a click on the name opens its page at that row.

Sections: {ui:app_menu_map} ({ui:app_layers}, {ui:app_cfg_map}, {ui:app_highlight}, {ui:app_regions}, {ui:app_offline}); {ui:app_menu_routes} ({ui:app_route}, {ui:app_measure}, {ui:record_plugin_name}); {ui:app_my_data} (points, tracks, organize data, shared with friends, OSM notes, import, sync); {ui:shared_string_settings} ({ui:app_cfg_points}, {ui:app_cfg_location}, {ui:app_cfg_screen}, {ui:app_cfg_app}), and at the bottom {ui:app_report_title} and {ui:shared_string_about}.

{{< shot file="main-menu" title="The main menu" >}}{{< /shot >}}

## Keys {#keys}

| Key | What it does |
|---|---|
| F10 | Open or close the menu |
| Ctrl+F | Search: open or close |
| Ctrl+P | Next profile |
| Ctrl+L | {ui:app_layers}: open or close |
| Ctrl+M | Ruler |
| Ctrl+, | App settings: open or close |
| + / − | Zoom the map (when the panel is closed) |
| N | North up |
| Backspace, Ctrl+Z | Remove the last ruler point; in a route Ctrl+Z — undo |
| Enter | Apply a point move |
| Ctrl+= / Ctrl+− / Ctrl+0 | Larger, smaller, normal interface size |
| Ctrl+Q | Quit |
| Esc | Close the menu, ruler, point move; on a page and in a card, the same as “←”; on the map, clear highlighted places |

The main menu and all its panels share one width. Drag the right edge of the menu or of any panel (up to 960 points): the width changes for all of them and is kept after a restart; a double click on the edge restores the normal one. With the menu pinned and a panel open next to it, both shrink equally in a narrow window to leave room for the map.

{{< see-also "features#desktop" "docs/points" "docs/screen-and-buttons" "docs/routes-and-measuring" >}}
