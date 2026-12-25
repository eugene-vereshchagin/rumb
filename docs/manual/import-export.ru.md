---
title: "Импорт, выгрузка и фото"
description: "Импорт из OsmAnd и чужих файлов (GPX, OziExplorer, Garmin) в «Импорт/…», выгрузка в GPX и KML, фото на карту."
weight: 100
---

## Импорт {#import}

{ui:app_my_data} → {ui:app_import_osmand} (или значок импорта в «Точках и треках»); в окне — {ui:app_import_mode_osmand} или {ui:app_import_friend}:

- **Из OsmAnd** — папка данных OsmAnd (бэкап телефона или папка osmand с favorites и tracks): избранное станет точками, GPX — треками.
- **Файл от друга** — GPX, OziExplorer (.plt, .wpt), Garmin (.gdb, .fit, .tcx — если установлен GPSBabel); файл или папка с подпапками. Одна и та же точка из двух форматов становится одной.

Всё импортированное ложится в «Импорт/<подпапка>»: подпапку диалог предлагает по имени источника. Разбирать — во вкладке [{ui:app_cleanup_import} «Разбора данных»](/docs/big-cleanup/#import).

## Выгрузка {#export}

{ui:app_export_points} на вкладке {ui:shared_string_gpx_points}: найденные (с фильтрами) или все — в GPX в формате избранного OsmAnd (папки, значки, статус формой) или в KML.

{ui:app_export_tracks} на вкладке {ui:shared_string_tracks}: все найденные — по файлу на трек в выбранную папку, чужие файлы не затираются. Один трек, папку или отмеченные — через их меню, {ui:app_export_gpx}.

## Фото на карту {#photos}

Снимки (jpg, png, webp) перетаскиваются на карту из файлового менеджера, по одному или пачкой. Для каждого: место из EXIF или «куда бросили», затем {ui:app_new_point}, «К «X» · N м» (к ближайшей своей точке в пределах 300 м) или {ui:app_cleanup_skip}.

{{< see-also "docs/big-cleanup" "docs/points#photos" "docs/shared-with-friends" >}}
