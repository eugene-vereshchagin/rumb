---
title: "Settings and problem reports"
description: "Where the settings are, folders on disk, units and coordinates, logs and {ui:app_report_title}."
weight: 140
---

## Where things are {#where}

{ui:shared_string_settings} in the menu: {ui:app_cfg_map}, {ui:app_cfg_screen}, {ui:app_cfg_points}, {ui:app_sync}, “App”. {ui:app_cfg_map} and {ui:app_cfg_screen} belong to the [profile](/docs/driving/#profiles), and the profile name is shown. “App” is shared, except the “Profile “…”” section (orientation, your position, auto zoom, screen stays on), the theme, units and coordinate format: they belong to the profile too. {ui:app_cfg_points} — showing points and tracks, icon size, the status of a new point, the hover hint, how to highlight your points, the {ui:app_visits} rules.

{ui:units_and_formats} (in “App”): coordinates DD, DM, DMS, UTM, MGRS, OLC; length units.

## Folders on disk {#folders}

| What | Linux | macOS (in `~/Library`) |
|---|---|---|
| Settings, git sign-ins | `~/.config/rumb` | `Application Support/rumb/config` |
| Maps and the store | `~/.local/share/rumb/maps`, `~/.local/share/rumb/store` | `Application Support/rumb/maps`, `Application Support/rumb/store` |
| Base layer and track cache | `~/.cache/rumb` | `Caches/rumb` |
| Logs | `~/.local/state/rumb` | `Logs/rumb` |

The maps and store folders can be changed in “App”; a new store folder takes effect after a restart. Settings survive a restart — a test checks this for every field.

## Report a problem {#report}

Menu → {ui:app_report_title}: a description, {ui:app_report_make} — `~/Downloads/rumb-report-*.zip` (if there is no such folder — the localized Downloads folder or the home folder) with logs, settings, system info and a store summary. The home folder, user name, tokens and e-mail are scrubbed from the archive; coordinates are rounded to whole degrees. {ui:app_report_issue} creates an issue with the text filled in; drag the archive into it.

Logs: `rumb.log` (the previous run is `rumb.log.1`), `crash.log` — unhandled errors, `hs_err_pid*.log` — an engine crash.

{{< see-also "docs/driving#profiles" "docs/sync" "docs/install" >}}
