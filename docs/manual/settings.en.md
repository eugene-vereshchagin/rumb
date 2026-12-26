---
title: "Settings and problem reports"
description: "Where the settings are, folders on disk, units and coordinates, logs and {ui:app_report_title}."
weight: 140
---

## Where things are {#where}

{ui:shared_string_settings} in the menu:

- {ui:app_cfg_points} — icon size, the status of a new point, the hover hint, how to mark your points. Whether to show them is in {ui:app_layers}.
- {ui:app_cfg_location} — the [source](/docs/driving/#location), map rotation, your position on the screen, auto zoom, screen stays on.
- {ui:app_cfg_screen} — [widgets and buttons on the map](/docs/screen-and-buttons/).
- {ui:app_cfg_app} — language, theme, units, proxy.

The rest is next to what it controls: what is visible is in {ui:app_menu_map} → {ui:app_layers}, the style and label language in {ui:app_cfg_map}, the {ui:app_visits} rules in {ui:app_cleanup}, the maps folder in {ui:app_regions}, the store in {ui:app_sync}.

Each [profile](/docs/driving/#profiles) has its own {ui:app_cfg_map}, {ui:app_cfg_screen}, driving, theme, units and coordinate format.

{ui:units_and_formats} ({ui:app_cfg_app}): coordinates DD, DM, DMS, UTM, MGRS, OLC; length units.

## Folders on disk {#folders}

| What | Linux | macOS (in `~/Library`) |
|---|---|---|
| Settings, git sign-ins | `~/.config/rumb` | `Application Support/rumb/config` |
| Maps and the store | `~/.local/share/rumb/maps`, `~/.local/share/rumb/store` | `Application Support/rumb/maps`, `Application Support/rumb/store` |
| Base layer and track cache | `~/.cache/rumb` | `Caches/rumb` |
| Logs | `~/.local/state/rumb` | `Logs/rumb` |

The maps folder can be changed at the bottom of {ui:app_regions}, the store folder in {ui:app_sync}; a new store folder takes effect after a restart. Settings survive a restart — a test checks this for every field.

## About {#about}

Menu → {ui:shared_string_about}: version, commit and build date, map engine, system. {ui:app_about_copy} puts all of it on the clipboard. Below are the manual, releases, source code and licences, and the program's folders: click one to open it.

## Report a problem {#report}

Menu → {ui:app_report_title}: a description, {ui:app_report_make} — `~/Downloads/rumb-report-*.zip` (if there is no such folder — the localized Downloads folder or the home folder) with logs, settings, system info and a store summary. The home folder, user name, tokens and e-mail are scrubbed from the archive; coordinates are rounded to whole degrees. {ui:app_report_issue} creates an issue with the text filled in; drag the archive into it.

Logs: `rumb.log` (the previous run is `rumb.log.1`), `crash.log` — unhandled errors, `core.log` — map engine errors (Windows), `hs_err_pid*.log` — an engine crash.

{{< see-also "docs/driving#profiles" "docs/sync" "docs/install" >}}
