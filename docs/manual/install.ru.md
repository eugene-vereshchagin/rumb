---
title: "Установка и первый запуск"
description: "Какой файл скачать для Linux, Windows, macOS и Android, как поставить и что будет при первом запуске."
weight: 10
---

## Файлы выпуска {#files}

{{< downloads >}}

Все выпуски — на [странице выпусков](https://github.com/eugene-vereshchagin/rumb/releases). Номер версии один на компьютер и телефон.

## Linux {#linux}

Проверено на X11. Нужна видеокарта с OpenGL 3+ и EGL.

AppImage — один файл, ничего не ставится:

{{< install appimage >}}

Debian и Ubuntu — пакет ставится в `/opt/rumb`, ярлык появляется в меню:

{{< install deb >}}

Без установки, из архива:

{{< install tarball >}}

## Windows {#windows}

Windows 10 и 11, 64 бита.

{{< install windows >}}

## macOS {#macos}

macOS 12.1 и новее. Для Apple Silicon и для Intel — разные файлы.

{{< install macos >}}

Вместо Ctrl в сочетаниях клавиш — ⌘.

## Android {#android}

Телефон или магнитола с Android 8 и новее (arm64).

{{< install android >}}

## Первый запуск {#first-run}

Карт сначала нет: откройте {ui:app_kind_maps} → {ui:shared_string_download}, найдите свой регион и нажмите {ui:app_download_all} — подробнее в разделе [«Скачать карты»](/docs/maps-download/). Хранилище точек и треков создаётся пустым; подключить свой репозиторий — в [«Синхронизации»](/docs/sync/#connect), перенести данные из OsmAnd — через [импорт](/docs/import-export/#import). Где что лежит на диске — в [настройках](/docs/settings/#folders).

{{< see-also "docs/maps-download" "docs/sync" "docs/android" >}}
