---
title: "Sync"
description: "The store in a git repository, connecting to GitHub or your own server, exchange, conflicts and what protects against losses."
weight: 120
---

## How the store works {#store}

The store is a git repository. Every point is a separate file with a permanent id; the folder is one of its fields. A track is a GPX file with a file next to it holding the name, folder and status. Deleting is a mark. Every edit is a commit, so any change is visible in the history and can be restored.

Every point is a separate file, not a line in a shared group file as in OsmAnd. So edits from two devices to different points of the same folder simply add up.

## Connect {#connect}

{ui:shared_string_settings} → “Sync”.

{{< shot file="sync" title="Sync" >}}{{< /shot >}}

1. Sign in: paste a GitHub token (the {ui:app_sync_new_token} button opens the page with the repo scope already checked) and press {ui:app_sync_login}.
2. In the {ui:app_sync_where} section press {ui:app_sync_use_data_repo} or enter the address of your own repository. For your own git server over HTTPS (Gitea, Forgejo) Rumb asks for a login and a password or token.
3. Rumb checks at once: the token is real and has the repo scope. On GitHub the repository must be **private** and writable — it won't connect to a public one; your own server is checked for access. SSH and http:// addresses are rejected with an explanation.

No system git or SSH needed: git is built into the app. The sign-in is stored in the settings folder with mode 600.

## Exchange {#exchange}

The exchange runs by itself: on start, soon after an edit, every 10 minutes and on exit. The switch is {ui:app_sync_auto}, on by default.

- Turned off — a warning on start, {ui:app_sync_off_notice}, with a button to turn it on. The phone shows the same.
- Edits are not reaching the server — the map says so, and the menu shows how many are unsent.
- By hand: “Sync” — receive, merge, send; {ui:app_sync_receive}. The state: how many new changes here and on the server.

On the phone the exchange runs only while the app is open: open Rumb and the changes arrive. More in [“Rumb for Android”](/docs/android/#sync).

## Conflict {#conflict}

If the same thing was changed on two devices, Rumb touches nothing and asks which version to keep: {ui:app_sync_mine} or {ui:app_sync_theirs}. The choice applies to the whole merge.

## Protection against losses {#guard}

- Every edit is a commit, so before an exchange everything of yours is already in the history. On the phone, edits from OsmAnd are committed before the exchange.
- What is deleted on one device is deleted on the others without questions, however much there is. A deletion is a commit too, so it can be restored from the history.
- One question is left: if more than 20 points vanish at once from the phone's own favourites. That looks like a failure, so Rumb asks before deleting them everywhere.
- The sync log is `rumb.log` in the [logs folder](/docs/settings/#folders).

{{< see-also "features#sync" "docs/shared-with-friends" "docs/android#sync" >}}
