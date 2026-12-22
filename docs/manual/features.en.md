---
title: "What's done"
description: "What Rumb fixed in working with OsmAnd: git sync without losses, OsmAnd on the desktop without an emulator, sorting out points and tracks, a mode for the road, a fork for the phone and the head unit."
---

Maps, the engine, search, routes and terrain are OsmAnd. Rumb didn't rewrite them; it moved them to the desktop as they are. Below is what was done on top of that: every change started from a specific problem. The screenshots use demo points around Kazbegi. How to use it is in the [documentation](/docs/).

## Sync without failures {#sync}

**Before.** OsmAnd Cloud is paid and failed: it beeped and corrupted points. OsmAnd long ago stopped picking up its data folder through Syncthing. The head unit only received; sending a recorded track from it was nearly impossible. On top of that, OsmAnd renames tracks, for example replacing spaces with `_`.

**Done.**

- The store is an ordinary git repository, your own and private. Every point is a separate file with a permanent id; the folder is one of its fields. Edits from two devices in the same folder no longer drift apart.
- Merging goes by point and by field, not by whole group files. If one field was changed on two devices, Rumb asks “mine or the server's”. Nothing is overwritten silently.
- Deleting is a mark, not erasing. Every edit is a commit: any of them can be restored.
- A track's name and folder are stored apart from the file. OsmAnd no longer spoils the names during exchange.
- Git is built into the app and works over HTTPS. No system git or SSH needed: sign in with a GitHub token or a login to your own server (Gitea, Forgejo).
- On GitHub only a private repository with write access can be connected. The address and token are checked at once; an error comes as clear text, not a silent failure.
- The exchange runs by itself: on the computer on start, after edits, every 10 minutes and on exit; on the phone while the app is open. If it is off or edits are not getting through, the map says so.
- What is deleted on one device is deleted on the others without questions; it can be restored from the history.
- Folders shared with friends are separate repositories: only what you put there yourself goes in.

{{< shot file="sync" title="Sync" >}}The repository address, sign-in, the “new here / new on the server” state and one sync button.{{< /shot >}}

{{< see-also "docs/sync" "docs/shared-with-friends" "docs/android" >}}

## OsmAnd on the desktop {#desktop}

**Before.** On the computer there was only a cut-down web version. Labels in the local language: in Georgia, Armenia or Turkey you can't search by name unless you know the alphabet. An Android emulator and Waydroid don't work on this laptop.

**Done.**

- A separate app for Linux (deb, AppImage, archive), Windows (installer, zip) and macOS (dmg for Apple Silicon and Intel). The maps are the same `.obf` as on the phone, drawn by the OsmAnd engine through OpenGL. No emulator, no browser.
- The screens follow the phone so there's nothing to relearn: the map, {ui:app_points_tracks}, search, the point card on click, the point menu on a right click, moving a point under the cross.
- Label language per country: English with transliteration in Georgia, Russian in Russia. The country is taken from the map centre, and any country can have a rule; it is turned on in “Map language”, which has a button in “Quick buttons”.
- Search in Russian or Latin script finds places written in the local alphabet. The last 30 places are kept in history.
- Made for a mouse and a big screen: the panel can be stretched, a right click opens the place menu, Ctrl+F is search, F10 is the menu.
- On 4K the idle map doesn't load the CPU and finishes loading in 2–4 seconds.
- Downloading maps from the OsmAnd catalog: a region tree with search, an area selected with the mouse, or “Maps around all my points and tracks”.

{{< shot file="terrain-3d" title="An OsmAnd map on the desktop" >}}The OsmAnd engine on the GPU: terrain, tilted with the right mouse button.{{< /shot >}}

{{< shot file="map-settings" title="Label language" >}}{ui:app_cfg_map_title}: the label language, Latin script where there is no translation.{{< /shot >}}

{{< shot file="search" title="Search" >}}“Kazbegi” typed in Russian finds the streets, a bridge and cafés named in Georgian and in Latin script.{{< /shot >}}

{{< see-also "docs/map-basics" "docs/map-settings" "docs/search" "docs/maps-download" "docs/install" >}}

## Sorting out points and tracks {#sorting}

**Before.** In OsmAnd a group of points is a file, tags are set with a name prefix (“Karelia. Voloma”), and the status is the icon shape, set by hand. An import from Yandex or Google lands as one heap, with duplicates.

**Done.**

- A point has one folder (nested ones with “/”), any number of tags and a status: circle — the default, square — “visited”, octagon — special. Archived is not shown on the map by default, but is still found; if shown, it is grey and semi-transparent. Folder lists leave archived points out too, until you turn them on for a folder.
- The list is a folder tree or grouped by tags. Filters: status, tags (“all of them” or “any”), period, “in the visible area”. Sorting by date.
- Check several points and change their status, folder or tag at once, or delete them.
- Every import goes into “Import/<source>” and waits to be sorted instead of mixing with your own points.
- {ui:app_cleanup}: duplicates, sorting imports into folders, long stops on tracks, track names and duplicate tracks, “Plan done”, tags from prefixes. One key — one decision; the last one can be undone.
- {ui:app_visits}: from recorded tracks Rumb offers to raise the status of points you drove past or stayed at. Nothing changes without confirmation.
- Fewer drop-down menus: a choice of up to 16 options is buttons, one click. It's “folder” everywhere, not “group” in one place and “folder” in another.

{{< shot file="places-points" title="Points and tracks" >}}Folders as a tree, filters in one line, the number of points in each folder.{{< /shot >}}

{{< shot file="point-menu" title="The point menu" >}}As in OsmAnd: edit, route, target, the status in one click, move, delete.{{< /shot >}}

{{< shot file="been-here" title="{ui:app_visits}" >}}Suggestions from a track: was → will be, the distance and how long you stayed.{{< /shot >}}

{{< see-also "docs/points" "docs/big-cleanup" "docs/import-export" "docs/tracks" >}}

## At the wheel {#driving}

**Before.** On the road the laptop showed the same map as at home: small icons, small labels, a screen that turns off. Marking a place on the phone while moving took several dialogs.

**Done.**

- Two profiles, {ui:app_mode_default} and {ui:app_profile_moving}, switched with one button or Ctrl+P. Each has its own style, widgets and buttons.
- {ui:app_profile_moving} by default: the {ui:app_style_road} style, labels 20 % larger, course up, your position at the bottom, auto zoom by speed, the screen stays on.
- The {ui:app_style_road} style on top of the standard one: small shops and offices are hidden until zoom 15; fuel, water, toilets, parking, lodging and viewpoints stay.
- Everything unneeded goes off the screen: any widget panel and any button can be turned off per profile.
- Location comes from gpsd, NMEA over the network, a USB receiver or a phone over adb. Track recording can start by itself when you switch to {ui:app_profile_moving} (turned on in the recording window).
- On the phone and the head unit, “Mark place (GPS)”: one tap, no dialogs, the point goes into the “To sort from the road” folder.

{{< shot file="moving-profile" title="{ui:app_profile_moving}" >}}The {ui:app_style_road} style, speed, elevation and GPS in the widgets.{{< /shot >}}

{{< see-also "docs/driving" "docs/screen-and-buttons" "docs/android" >}}

## Phone and head unit {#android}

An OsmAnd fork with minimal changes. It installs next to the regular OsmAnd (package `net.osmand.rumb`) and doesn't get in its way.

- OsmAnd Cloud is switched off entirely: no sign-in, no reminders. In its place is a {ui:app_sync} item with the same repository as on the computer.
- Exchange happens when the app opens and closes and when the network appears. No background exchange: it doesn't drain the battery.
- Changes reach OsmAnd through its own mechanisms; no files are slipped in from outside, so favourites and tracks show up at once.
- {ui:app_visits} after a track is recorded, with a notification.
- OsmAnd settings are saved to the repository per device and restored on a new one.

{{< see-also "docs/android" "docs/sync" >}}

## From OsmAnd as is {#from-osmand}

This works because it works in OsmAnd — Rumb moved it to the desktop: map styles, road routing, terrain and contours, Wikipedia, OSM notes, the ruler, online base layers, targets, track recording and analysis. Small additions to them: avoiding a chosen road, places along the route, highlighting a whole river or trail, editing a track without spoiling the original.

{{< shot file="terrain-gorge" title="Terrain and contours" >}}A Caucasus gorge: hillshade and contour lines with heights from OsmAnd files.{{< /shot >}}

{{< shot file="route" title="Route" >}}OsmAnd's routing engine on downloaded maps, without internet.{{< /shot >}}

{{< see-also "docs/routes-and-measuring" "docs/osm-notes-wikipedia" "docs/tracks" >}}

## Not there yet {#missing}

<!-- requests:open -->
- Voice-guided navigation on the desktop won't happen — decided not to do it.
