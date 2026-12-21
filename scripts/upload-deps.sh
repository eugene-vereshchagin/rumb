#!/bin/bash
# Своё ядро OsmAnd для Windows (scripts/build-osmand-core-windows.sh) → архивом в выпуск `deps`
# репозитория rumb на GitHub: оттуда его берёт CI (scripts/third-party.sh core-windows).
# Публикует — запускать только с «да» автора. Нужен gh (gh auth login).
# После новой сборки ядра: этот скрипт печатает имя и sha256 — их в scripts/third-party.lock.
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/third-party.lock
D=third_party/osmand-core/windows-x64
[ -f "$D/OsmAndCoreWithJNI_standalone.dll" ] || { echo "нет ядра: scripts/build-osmand-core-windows.sh"; exit 1; }
Z=$(mktemp -d)/$CORE_WINDOWS_ASSET
(cd third_party/osmand-core && zip -qr -9 -X "$Z" windows-x64)
SUM=$(sha256sum "$Z" | cut -d' ' -f1)
echo "$CORE_WINDOWS_ASSET  $SUM"
[ "$SUM" = "$CORE_WINDOWS_SHA256" ] || echo "ВНИМАНИЕ: sha256 не тот, что в third-party.lock — поправить CORE_WINDOWS_SHA256"
gh release view deps >/dev/null 2>&1 || gh release create deps --title "Сторонние части сборки" --prerelease \
  --notes "Не выпуск Rumb: то, что CI берёт для сборки (scripts/third-party.lock). Ядро OsmAnd для Windows — своя сборка, scripts/build-osmand-core-windows.sh."
gh release upload deps "$Z" --clobber
