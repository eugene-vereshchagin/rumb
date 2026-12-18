#!/bin/bash
# Стили карты OsmAnd (*.render.xml) → third_party/osmand-styles/.
# Источник — репозиторий OsmAnd-resources (GPLv3): берётся клон ../../OsmAnd-resources,
# если его нет — неглубокий sparse-клон во временную папку.
set -euo pipefail
cd "$(dirname "$0")/.."
DST=third_party/osmand-styles
SRC=../OsmAnd-resources/rendering_styles
if [ ! -d "$SRC" ]; then
  TMP=../tmp/osmand-resources
  [ -d "$TMP/.git" ] || git clone -q --depth 1 --filter=blob:none --sparse https://github.com/osmandapp/OsmAnd-resources.git "$TMP"
  (cd "$TMP" && git sparse-checkout set rendering_styles && git pull -q --depth 1)
  SRC=$TMP/rendering_styles
fi
mkdir -p "$DST"
cp "$SRC"/*.render.xml "$DST"/
# шаблоны и служебные — не стили
rm -f "$DST"/template.addon.render.xml "$DST"/standalone-template.render.xml "$DST"/regions.render.xml "$DST"/mapnik.render.xml
(cd "$SRC/.." && git log -1 --format='%H %cd' 2>/dev/null) > "$DST/VERSION" || true
ls "$DST" | wc -l | xargs echo "стилей:"
