---
title: "Tracks"
description: "Track names and folders, recording, the card and analysis, editing without spoiling the original."
weight: 80
---

## Name and folder {#name}

A track has a permanent id, separate from the file name. The name, the folder and the “deleted” mark are metadata; they sync separately from the contents. So renaming on one device doesn't produce copies on another. A folder can be empty: {ui:app_folder_new} is above the track list; the pencil next to a folder changes its path together with everything inside, the bin removes an empty one. Folders sync just like tracks.

Two kinds: **recorded** — the contents don't change, only the name, folder, tags and status can be edited; **plan** — the contents can be edited. If the same thing was edited on two devices, on sync Rumb asks which version to keep: {ui:app_sync_mine} or {ui:app_sync_theirs}.

## Recording {#recording}

The record button on the map, a “● time · length” badge, pause, {ui:track_recording_save_and_stop}. Filters as in OsmAnd: interval, distance, accuracy, a break after a pause. Every point is written to disk at once: after a crash the recording is restored, paused. A saved track is checked in [{ui:app_visits}](/docs/big-cleanup/#been-here) right away.

## Card and analysis {#analysis}

A click on a track on the map or in the list.

{{< shot file="track-analysis" title="Track analysis" >}}{{< /shot >}}

Climb and descent, elevations, slope, time in motion, speed (the maximum without GPS jumps). A chart of elevation, slope or speed; hovering puts a marker on the map. Colouring the track by elevation, slope or speed. Start and finish are a green “▶” and a chequered flag instead of OsmAnd's icons.

## Editing {#edit}

In the card, the {ui:app_track_edit} section → {ui:app_track_edit_open}: a part is selected with two sliders. {ui:app_track_save_part}, {ui:app_track_split}, {ui:app_track_join} — the original track doesn't change, the result is new tracks in the same folder. {ui:app_track_snap} opens the selected part in [“Route”](/docs/routes-and-measuring/#route), where it is saved as a plan.

{{< see-also "docs/big-cleanup#tracks" "docs/routes-and-measuring" "docs/sync" >}}
