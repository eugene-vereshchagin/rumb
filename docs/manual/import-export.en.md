---
title: "Import, export and photos"
description: "Importing from OsmAnd and other people's files (GPX, KML, OziExplorer, Garmin) into “Import/…”, exporting to GPX and KML, photos onto the map."
weight: 100
---

## Import {#import}

{ui:app_my_data} → {ui:shared_string_import} (or the import icon in “Points and tracks”); the page has {ui:app_import_mode_osmand} or {ui:app_import_friend}:

- **From OsmAnd** — the OsmAnd data folder (a phone backup or the osmand folder with favorites and tracks): favourites become points, GPX files become tracks. {ui:app_import_kind}: {ui:app_import_kind_auto} (no time means a plan, with time a recorded track) or one kind for all. Folder names do not matter; you can change the kind later in the track card or for all ticked tracks at once.
- **File from a friend** — GPX, KML and KMZ (Google Earth, My Maps), OziExplorer (.plt, .wpt), Garmin (.gdb, .fit, .tcx — if GPSBabel is installed); a file or a folder with subfolders. The same point from two formats becomes one.

From KML come points, lines, recorded tracks and polygon outlines (as lines); folders are kept. Colours, icons and pictures are not carried over, and a file that only links to data on the internet cannot be read.

Everything imported goes into “Import/<subfolder>”: the dialog suggests the subfolder from the source name. Sort it in the [{ui:app_cleanup_import} tab of {ui:app_cleanup}](/docs/big-cleanup/#import).

## Export {#export}

{ui:app_export_points} on the {ui:shared_string_gpx_points} tab: the found ones (with filters) or all — to GPX in OsmAnd's favourites format (folders, icons, status as the shape) or to KML.

{ui:app_export_tracks} on the {ui:shared_string_tracks} tab: all the found ones, one file per track, into the folder you choose; files already there are not overwritten. For one track, a folder or the checked ones, use their menu, {ui:app_export_gpx}.

## Photos onto the map {#photos}

Pictures (jpg, png, webp) are dragged onto the map from the file manager, one at a time or in a batch. For each: the place from EXIF or “where it was dropped”, then {ui:app_new_point}, “To “X” · N m” (to your nearest point within 300 m) or {ui:app_cleanup_skip}.

{{< see-also "docs/big-cleanup" "docs/points#photos" "docs/shared-with-friends" >}}
