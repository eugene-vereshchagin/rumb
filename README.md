# Rumb

Свои точки и треки поверх карт OsmAnd: настольное приложение (Linux, Windows, macOS) и общее ядро формата и
синхронизации. Android-часть — форк OsmAnd, отдельно
([rumb-osmand](https://github.com/eugene-vereshchagin/rumb-osmand), ветка `rumb`).

## Скачать

[Последний выпуск](https://github.com/eugene-vereshchagin/rumb/releases/latest): Linux (deb,
AppImage, архив), Windows (установщик, zip), macOS (dmg), Android (APK). Что в каком файле —
`docs/release.md`; что нового — `CHANGELOG.md`. Как пользоваться — https://rumb.dmesg.online/ru/docs/.

**macOS** (12.1 и новее): `macos-arm64` — Mac с Apple Silicon (M1 и новее), `macos-x64` — с Intel.
Открыть dmg, перетащить Rumb в «Программы». Приложение не подписано в Apple, поэтому в первый раз
система его не откроет: попробовать запустить, затем «Системные настройки» → «Конфиденциальность
и безопасность» → «Всё равно открыть».

## Разработка


- `app-desktop/` — приложение (Kotlin, Compose Desktop);
- `osmand-bridge/` — мост к ядру карт OsmAnd (OpenGL, офлайн-карты, поиск, маршруты);
- `core/` — точки, группы, треки, статусы, хранилище-git и синхронизация; формат — `core/FORMAT.md`;
- `PLAN.md` — план и решения.

Сторонние части (библиотеки OsmAnd, ядро, стили) — `scripts/third-party.sh` (версии закреплены в
`scripts/third-party.lock`). Запуск: `./gradlew :app-desktop:run`. Тесты: `./gradlew test` и
`./gradlew -p core test`. Работа — в ветке `dev`, выпуски — `main`: `docs/release.md`.

Код OsmAnd — GPLv3. Данные карт © участники OpenStreetMap (ODbL).
