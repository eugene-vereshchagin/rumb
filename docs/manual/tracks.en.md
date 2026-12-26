---
title: "Tracks"
description: "Track names and folders, recording, the card and analysis, editing without spoiling the original."
weight: 80
---

## Name and folder {#name}

A track has a permanent id, separate from the file name. The name, the folder and the “deleted” mark are metadata; they sync separately from the contents. So renaming on one device doesn't produce copies on another. A folder can be empty: {ui:app_folder_new} is above the track list; the pencil next to a folder changes its path together with everything inside, an empty one can be deleted from its menu. Folders sync just like tracks.

Two kinds: **recorded** — the contents don't change, only the name, description, folder, colour, width, tags and status can be edited; **plan** — the contents can be edited. If the same thing was edited on two devices, on sync Rumb asks which version to keep: {ui:app_sync_mine} or {ui:app_sync_theirs}.

New plans and new recordings go to the folders `Планы` (plans) and `Записи` (recordings), created when first needed. To use another folder, open its menu: {ui:app_folder_new_plans} or {ui:app_folder_new_recordings}; the chosen one gets its own icon. It can be renamed like any other: the program does not recognise it by name. Tracks already in the folder are not affected.

## The list {#list}

{ui:app_my_data} → {ui:shared_string_tracks}. It works like the [point list](/docs/points/#list): the **checkbox** marks a track, the **eye** shows or hides it on the map, the **pencil** opens the card, a click on the row shows the whole track on the map. Order: {ui:app_sort_name}, {ui:app_sort_by_date}, {ui:app_sort_length}, {ui:app_sort_duration}.

A right click or “⋮” opens the track's menu: {ui:app_track_look}, {ui:app_to_group}, {ui:app_export_gpx}, {ui:shared_string_delete}. A folder's menu does the same for all its tracks. Tracks can be dragged to another folder.

Checked tracks can be changed together: colour and width, folder, tag, status, whether they are on the map; they can also be saved as GPX or deleted. The last action can be undone at the bottom of the list.

## Colour and width {#look}

In the track's card, in its menu or for the checked ones: a colour of its own and a line that is {ui:app_width_thin}, {ui:app_width_normal} or {ui:app_width_bold}. The values sync with the phone both ways: there it is the track's “Appearance”. A width set on the phone as a number stays on that phone.

## Recording {#recording}

The record button on the map or {ui:record_plugin_name} in the menu opens the recording page. While recording, the button is a “● time · length” badge, pause, {ui:track_recording_save_and_stop}. Filters as in OsmAnd: interval, distance, accuracy, a break after a pause. Every point is written to disk at once: after a crash the recording is restored, paused. A saved track is checked in [{ui:app_visits}](/docs/big-cleanup/#been-here) right away.

## Card and analysis {#analysis}

A click on a track on the map or the pencil in the list. A right click on a track on the map opens the place menu with the track in its first line.

{{< shot file="track-analysis" title="Track analysis" >}}{{< /shot >}}

Climb and descent, elevations, slope, time in motion, speed (the maximum without GPS jumps). A chart of elevation, slope or speed; hovering puts a marker on the map. Colouring the track by elevation, slope or speed. {ui:app_intervals} is a table by stretches (1, 2, 5 km and more): time, speed, climb and descent. Start and finish are a green “▶” and a chequered flag instead of OsmAnd's icons.

## Editing {#edit}

In the card, the {ui:app_track_edit} section → {ui:app_track_edit_open}: a part is selected with two sliders. {ui:app_track_save_part}, {ui:app_track_split}, {ui:app_track_join} — the original track doesn't change, the result is new tracks in the same folder. {ui:app_track_reverse} is the same path the other way, without times. {ui:app_track_relief} takes heights from the downloaded relief files instead of the recorded GPS ones. {ui:app_track_snap} opens the selected part in [“Route”](/docs/routes-and-measuring/#route), where it is saved as a plan.

{{< see-also "docs/big-cleanup#tracks" "docs/routes-and-measuring" "docs/sync" >}}
