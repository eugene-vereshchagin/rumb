#!/bin/bash
# OsmAnd-java + OsmAnd-shared (jvm) из клона ../OsmAnd → third_party/osmand-java/*.jar.
# Ресурсы (типы POI, правила поиска, маршрутизация) — из ../OsmAnd-resources:
# нужны папки poi, abbr, routing, obf_creation (git sparse-checkout add …).
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew -p osmand-java -PosmandCoreSimple -q dist
(cd ../OsmAnd && git log -1 --format='OsmAnd %H %cd') > third_party/osmand-java/VERSION
(cd ../OsmAnd-resources && git log -1 --format='OsmAnd-resources %H %cd') >> third_party/osmand-java/VERSION
ls third_party/osmand-java/*.jar | wc -l | xargs echo "jar:"
