---
title: "Organize data and {ui:app_visits}"
description: "Sorting out the archive of points and tracks: {ui:app_visits}, duplicates, import, stops, tracks, tags. One key — one decision."
weight: 110
---

{ui:app_my_data} → {ui:app_cleanup}. A half-window panel with the map on the right; each kind of sorting is a tab with a counter. Every action is a commit; the {ui:shared_string_undo} badge reverts the last one.

## Been here {#been-here}

{{< shot file="been-here" title="{ui:app_visits}" >}}{{< /shot >}}

The {ui:app_visits_check} button goes through recorded tracks (a new recording is checked right away): if you drove past your point, it suggests “visited” (square); if you stayed nearby for 20 minutes or more, too. The radius depends on the icon: small objects 100 m, ordinary ones 150 m, extended ones (a forest, a village, a strait) 400 m. Suggestions are grouped by track, newest first: “was → will be”, distance, how long you stayed.

- In a row: {ui:app_status_verified}, ✓ — only a log entry, the status stays, × — {ui:app_visits_reject}.
- Per track: ✓✓ {ui:app_visits_accept_track} and × {ui:app_visits_reject_track}; for the checked ones — “Apply (N)” or {ui:app_visits_reject}.
- A rejected suggestion is not offered again for the same track.
- The status only goes up; the point's log gets “Was nearby” with a link to the track.

Folders where any visit means “visited” right away (stops, overnight stays) — the {ui:app_cleanup_visits} tab → {ui:app_visits_rules} → “Visit means “visited””.

## Duplicates {#duplicates}

Pairs of points closer than the radius (25–200 m) or with similar names within 300 m. Fields side by side: folder, status, description, address, tags, log, photos, date. Keys: 1 — {ui:app_cleanup_merge_left}, 2 — into right, 3 — {ui:app_cleanup_distinct}; ↑↓ — move through the list; buttons — “← Delete” and “Delete →”. Before merging you can set the folder and tags of the point that stays. “Only with “Import”” — only pairs involving an import.

## Import {#import}

Points from “Import” by source folder (“Yandex › Food”). For the selected point, folders are buttons with keys 1–9 (suggested, recent, well-filled), “All folders (N)…”, “New folder «…»”, {ui:app_cleanup_skip}, Del — delete. For the source folder a folder is suggested (by name, and after the first choice — the remembered one): “Whole folder (N) → folder” in one action.

## Stops {#stops}

Long stops on recorded tracks with no point of yours within 200 m. Threshold: 30 min, 1 h, 3 h, 6 h. The name is filled in — {ui:app_cleanup_stop_name} or {ui:app_cleanup_stop_night} (from 6 h); a click on a folder (Enter — the first one) makes a point with the “visited” status and links to the tracks; {ui:app_cleanup_stop_ignore} — don't show it again.

## Tracks {#tracks}

- **Names** not in the “yyyy-mm-dd description” form — a name with the start date is suggested; edit and press Enter.
- **Duplicates** by content — {ui:app_cleanup_tr_keep} one (the tags and logs of the others move into it) or {ui:app_cleanup_distinct}.
- **Plan done** — for a plan, a recorded track is found that went along 50 or 80 % of it.

## Tags {#tags}

The start of a name up to “. ” (“Karelia. Voloma”) → a tag for every point with that start, in one press. The name doesn't change. {ui:app_cleanup_tags_not} — don't suggest it again.

{{< see-also "features#sorting" "docs/points" "docs/import-export" >}}
