---
title: "Rumb for Android"
description: "An OsmAnd fork for the phone and the head unit: sync instead of the cloud, marking a place with one button, {ui:app_visits}, settings in the repository."
weight: 160
---

This is OsmAnd: the map, navigation, “My places” — all as in the regular one. It installs next to it (package `net.osmand.rumb`); the APK is in the [releases](/docs/install/#android).

## The cloud is off {#cloud}

OsmAnd Cloud sign-in, auto backup, the “free backup” and “Restore from cloud” cards are removed. In place of the “Backup” item there is {ui:app_sync}.

## Sync {#sync}

Menu → {ui:app_sync}. Connecting takes a repository address and a token, as on the [desktop](/docs/sync/#connect): “Create token” opens GitHub. If there is no store on the phone yet, it is downloaded as a clone.

- State: “Synced 5 min ago”, “Changes waiting to be sent: 3”, paused, error.
- “Sync now”, “Pause until better times” (tap again — “Resume”); the “Exchange automatically: on open, on close and when the network appears” checkbox is on by default.
- Auto exchange: when the app opens, comes to the screen, leaves the screen and when the network appears — if there is something unsent or the last exchange failed. No auto exchange while paused or while waiting for a decision. No background exchange while the app is closed — it doesn't drain the battery.
- Changes reach OsmAnd's favourites and tracks through its own mechanisms. Edits made in OsmAnd go to the store.
- What is deleted on other devices is deleted here too, without questions. Rumb asks only if more than 20 points vanish at once from the phone's own favourites: “Delete everywhere” removes them from the other devices as well.
- A conflict — “Keep mine” or “Take from server”.
- If the automatic exchange is off or waiting for a decision, a window says so on start.

## Archived points in folders {#archived}

Favourites lists, folder counts and search leave archived points out. To see them in a folder, use the folder menu, “Show archived points (N)”; the setting is shared with the [desktop](/docs/points/#archived).

## Mark a place with one button {#quick-mark}

The “Mark place (GPS)” quick action (“My places” in OsmAnd's list of actions). Put it on a quick action button: tap it — a point by GPS, a “Point “…” saved” message, nothing else. Without a fresh GPS fix, Android's last location no older than 2 minutes and more accurate than 100 m is used; without it — “No fresh GPS position — nothing marked”. All marks go into the “To sort from the road” folder, to be sorted later. Presets “Quick from phone” (a star) and “Quick from car head unit” (a flag).

## Been here? {#been-here}

After a track is recorded, Rumb looks for your points nearby and, if there's something to ask, sends a notification. The {ui:app_visits} screen in the menu: checkboxes, “Mark checked”, “Log only”, “Was not there”, “Check all tracks”. Nothing changes without confirmation.

## Settings in the repository {#settings}

On the {ui:app_sync} screen — “Save settings to repository”: profiles, quick actions, avoided roads, markers, your own styles — without passwords and tokens, plus the list of downloaded maps. On a new device — “Restore from “…””.

{{< see-also "features#android" "docs/sync" "docs/driving#quick-mark" >}}
