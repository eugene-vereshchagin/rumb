---
title: "Настройки и отчёт об ошибке"
description: "Где настройки, папки на диске, единицы и координаты, журналы и {ui:app_report_title}."
weight: 140
---

## Где что {#where}

{ui:shared_string_settings} в меню: {ui:app_cfg_map}, {ui:app_cfg_screen}, {ui:app_cfg_points}, {ui:app_sync}, «Приложение». {ui:app_cfg_map} и {ui:app_cfg_screen} — свои у [профиля](/docs/driving/#profiles), имя профиля видно. «Приложение» — общее, кроме раздела «Профиль «…»» (ориентация, своё место, автомасштаб, экран не гаснет), темы, единиц и формата координат: они тоже свои у профиля. {ui:app_cfg_points} — показ точек и треков, размер значков, статус новой точки, подсказка при наведении, как выделять свои точки, правила {ui:app_visits}.

{ui:units_and_formats} (в «Приложении»): координаты DD, DM, DMS, UTM, MGRS, OLC; единицы длины.

## Папки на диске {#folders}

| Что | Linux | macOS (в `~/Library`) |
|---|---|---|
| Настройки, входы в git | `~/.config/rumb` | `Application Support/rumb/config` |
| Карты и хранилище | `~/.local/share/rumb/maps`, `~/.local/share/rumb/store` | `Application Support/rumb/maps`, `Application Support/rumb/store` |
| Кэш подложек и треков | `~/.cache/rumb` | `Caches/rumb` |
| Журналы | `~/.local/state/rumb` | `Logs/rumb` |

Папки карт и хранилища можно сменить в «Приложении»; новая папка хранилища начинает работать после перезапуска. Настройки сохраняются при перезапуске — это проверяется тестом по всем полям.

## Сообщить об ошибке {#report}

Меню → {ui:app_report_title}: описание, {ui:app_report_make} — `~/Downloads/rumb-report-*.zip` (нет такой папки — `~/Загрузки` или домашняя) с журналами, настройками, системой и сводкой хранилища. Из архива вычищены домашняя папка, имя, токены, почта; координаты огрублены до градусов. {ui:app_report_issue} создаёт задачу с готовым текстом, архив перетаскивается в неё.

Журналы: `rumb.log` (прошлый запуск — `rumb.log.1`), `crash.log` — необработанные ошибки, `hs_err_pid*.log` — падение ядра.

{{< see-also "docs/driving#profiles" "docs/sync" "docs/install" >}}
