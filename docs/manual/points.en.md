---
title: "Points"
description: "Folders, tags and statuses, the list and filters, the point card, moving, photos, editing several points at once."
weight: 70
---

## Folder, tags, status {#model}

- **Folder** — at most one per point ({ui:app_cleanup_no_folder} is allowed); it sets the icon and colour. Nested ones use “/”, as in OsmAnd. Everywhere in the interface it is “folder” (in places it used to say “group”).
- **Tags** — plain words, as many as you like.
- **Status**: {ui:app_status_none}, {ui:app_status_planned}, {ui:app_status_verified}, {ui:app_status_scouting}, {ui:app_status_archived}. On the map it shows as the icon shape: circle — {ui:app_status_planned} (and the default), square — {ui:app_status_verified}; octagon — a special shape, set by hand. **Archived** is shown neither on the map nor [in folder lists](#archived) by default; you can show it on the map in {ui:shared_string_settings} → {ui:app_cfg_points} → {ui:app_show_statuses}, then archived points are grey and semi-transparent.

## The list {#list}

{ui:app_my_data} → {ui:app_points_tracks}, the {ui:shared_string_gpx_points} tab.

{{< shot file="places-points" title="Points and tracks" >}}{{< /shot >}}

- The {ui:app_view_folders} view (a tree) or {ui:app_cleanup_field_tags} (a point with several tags appears in each branch).
- Search in Russian and Latin script.
- Filters: status — a row of buttons; below — tags ({ui:app_tags_all} or {ui:app_tags_any}), {ui:app_period_month}, {ui:app_period_year}, {ui:app_tip_year}, {ui:app_in_view}; {ui:app_sort_by_date} gives a flat list. “Found: N” and {ui:app_reset_filters}.
- {ui:app_folder_new} at the top and inside a folder; the pencil sets name, parent, icon, colour. Renaming moves the nested folders along.

### Archived points {#archived}

The folder list, the counts and the list search leave archived points out. At the bottom of a folder there is “Archived: N” with {ui:app_archived_show}. To keep them visible, use the folder's pencil, {ui:app_folder_show_archived}; the setting works on the computer and the phone and does not affect the map.

### The “Игнор” folder {#ignored}

“Игнор” means “ignored”: it is for things you do not want to see but would rather not throw away. Hover over a folder of points or tracks and press {ui:app_ignore}: it goes to “Игнор” with its nested folders. Its items are no longer on the map, in lists, counts, search, the big cleanup or on the phone, but they stay in the storage, and importing them again adds nothing.

To look inside, use the last line of the list, “Игнор”. A folder there has {ui:app_ignore_back}, which puts it back where it was. Single points are moved as usual with {ui:app_to_group}; a track is moved in its card, with the folder field.

“Игнор” can be renamed with the pencil like any other folder: the app does not recognise it by name. The same goes for the import folder.

## Several points at once {#batch}

A click on the icon or Ctrl+click checks a point. Checked points get a status in one click; {ui:app_to_group}, {ui:app_add_tag}, {ui:app_cleanup_delete} go through one window; “All found” checks the whole filter result.

## The point card {#card}

A click on a point on the map or in the list. If the point would end up under the card, the map shifts; while the card is open, you can drag the point with the mouse. A right click on a point on the map opens the [point menu](/docs/map-basics/#point-menu), as in OsmAnd.

{{< shot file="point-card" title="The point card" >}}{{< /shot >}}

- Buttons at the top: route to here, set as target, move, delete.
- Description and photos, then status, folder, tags and colour.
- The folder is a line with the short name and up to four quick buttons (recent ones and folders from the root). All folders open in a window with a tree and search.
- Sunrise and sunset at this place today, location, elevation, address, time; where the point came from — {ui:app_source_track}, {ui:app_source_url} (a Google or Yandex link), {ui:app_source_from}; the visit {ui:app_cleanup_field_log}.
- Edits save themselves after a second; {ui:app_revert} undoes them.

## Move {#move}

{ui:app_point_move} in the point menu or the card: a cross in the centre, the map moves under it, or click the new spot. {ui:app_visits_accept} (Enter) or {ui:shared_string_cancel} (Esc).

## Photos {#photos}

Up to two photos per point: drag onto the card or {ui:app_photo_add}. Time, camera and place of the shot come from EXIF: “Taken at …, N m from the point”, {ui:app_photo_show_place}, {ui:app_photo_move_point}. Photos dropped onto the map create new points or are added to your nearest point — see [import](/docs/import-export/#photos).

## Share {#share}

Coordinates, geo:, OpenStreetMap, OsmAnd, Google and Yandex links — to the clipboard; the point as GPX.

{{< see-also "features#sorting" "docs/big-cleanup" "docs/import-export" "docs/map-basics#point-menu" >}}
