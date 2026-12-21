# Rumb

Свои точки и треки поверх карт OsmAnd: настольное приложение (Linux) и общее ядро формата и
синхронизации. Android-часть — форк OsmAnd, отдельно (`rumb-osmand-patch`).

- `app-desktop/` — приложение (Kotlin, Compose Desktop);
- `osmand-bridge/` — мост к ядру карт OsmAnd (OpenGL, офлайн-карты, поиск, маршруты);
- `core/` — точки, группы, треки, статусы, хранилище-git и синхронизация; формат — `core/FORMAT.md`;
- `PLAN.md` — план и решения.

Сборка: `./gradlew :app-desktop:runDistributable` (нужны библиотеки OsmAnd в `third_party/`, см.
`scripts/`). Тесты: `./gradlew test` и `./gradlew -p core test`.

Код OsmAnd — GPLv3. Данные карт © участники OpenStreetMap (ODbL).
