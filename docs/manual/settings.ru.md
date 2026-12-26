---
title: "Настройки и отчёт об ошибке"
description: "Где настройки, папки на диске, единицы и координаты, журналы и {ui:app_report_title}."
weight: 140
---

## Где что {#where}

{ui:shared_string_settings} в меню:

- {ui:app_cfg_points} — размер значков, статус новой точки, подсказка при наведении, как выделять свои точки. Показывать ли их — в {ui:app_layers}.
- {ui:app_cfg_location} — [источник](/docs/driving/#location), поворот карты, своё место на экране, автомасштаб, экран не гаснет.
- {ui:app_cfg_screen} — [виджеты и кнопки на карте](/docs/screen-and-buttons/).
- {ui:app_cfg_app} — язык, тема, единицы, прокси.

Остальное — рядом с тем, чем управляет: что видно — {ui:app_menu_map} → {ui:app_layers}, стиль и язык подписей — {ui:app_cfg_map}, правила {ui:app_visits} — в {ui:app_cleanup}, папка карт — в {ui:app_regions}, хранилище — в {ui:app_sync}.

Свои у [профиля](/docs/driving/#profiles): {ui:app_cfg_map}, {ui:app_cfg_screen}, движение, тема, единицы и формат координат.

{ui:units_and_formats} ({ui:app_cfg_app}): координаты DD, DM, DMS, UTM, MGRS, OLC; единицы длины.

## Папки на диске {#folders}

| Что | Linux | macOS (в `~/Library`) |
|---|---|---|
| Настройки, входы в git | `~/.config/rumb` | `Application Support/rumb/config` |
| Карты и хранилище | `~/.local/share/rumb/maps`, `~/.local/share/rumb/store` | `Application Support/rumb/maps`, `Application Support/rumb/store` |
| Кэш подложек и треков | `~/.cache/rumb` | `Caches/rumb` |
| Журналы | `~/.local/state/rumb` | `Logs/rumb` |

Папку карт можно сменить внизу {ui:app_regions}, папку хранилища — в {ui:app_sync}; новая папка хранилища начинает работать после перезапуска. Настройки сохраняются при перезапуске — это проверяется тестом по всем полям.

## О программе {#about}

Меню → {ui:shared_string_about}: версия, коммит и дата сборки, ядро карты, система. {ui:app_about_copy} кладёт всё это в буфер обмена. Ниже — руководство, выпуски, исходный код и лицензии, а также папки программы: щелчок открывает папку.

## Сообщить об ошибке {#report}

Меню → {ui:app_report_title}: описание, {ui:app_report_make} — `~/Downloads/rumb-report-*.zip` (нет такой папки — `~/Загрузки` или домашняя) с журналами, настройками, системой и сводкой хранилища. Из архива вычищены домашняя папка, имя, токены, почта; координаты огрублены до градусов. {ui:app_report_issue} создаёт задачу с готовым текстом, архив перетаскивается в неё.

Журналы: `rumb.log` (прошлый запуск — `rumb.log.1`), `crash.log` — необработанные ошибки, `core.log` — ошибки ядра карты (Windows), `hs_err_pid*.log` — падение ядра.

{{< see-also "docs/driving#profiles" "docs/sync" "docs/install" >}}
