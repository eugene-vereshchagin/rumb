---
title: "Installation and first run"
description: "Which file to download for Linux, Windows, macOS and Android, how to install it and what happens on the first run."
weight: 10
---

## Release files {#files}

{{< downloads >}}

Every release is on the [releases page](https://github.com/eugene-vereshchagin/rumb/releases). The computer and the phone share one version number.

## Linux {#linux}

Tested on X11. Needs a GPU with OpenGL 3+ and EGL.

AppImage — one file, nothing installed:

{{< install appimage >}}

Debian and Ubuntu — the package goes to `/opt/rumb`, with an entry in the menu:

{{< install deb >}}

Nothing installed, from the archive:

{{< install tarball >}}

## Windows {#windows}

Windows 10 and 11, 64-bit.

{{< install windows >}}

## macOS {#macos}

macOS 12.1 or newer. Apple Silicon and Intel have separate files.

{{< install macos >}}

In keyboard shortcuts, use ⌘ instead of Ctrl.

## Android {#android}

A phone or a head unit with Android 8 or newer (arm64).

{{< install android >}}

## First run {#first-run}

There are no maps at first: open {ui:app_kind_maps} → {ui:shared_string_download}, find your region and press {ui:app_download_all} — more in [“Downloading maps”](/docs/maps-download/). The store of points and tracks starts empty; connect your repository in [“Sync”](/docs/sync/#connect), bring data over from OsmAnd with [import](/docs/import-export/#import). Where everything lives on disk is in [settings](/docs/settings/#folders).

{{< see-also "docs/maps-download" "docs/sync" "docs/android" >}}
