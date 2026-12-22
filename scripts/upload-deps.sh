#!/bin/bash
# Ядро OsmAnd → архивами в выпуск `deps` репозитория rumb на GitHub: оттуда его берёт CI
# (scripts/third-party.sh). Публикует — запускать только с «да» автора. Нужен gh (gh auth login).
#   scripts/upload-deps.sh [linux] [windows] [macos-arm64] [macos-x64]   (без аргументов — все)
# linux   — сборка OsmAnd (scripts/fetch-osmand-core.sh); windows — своя (build-osmand-core-windows.sh);
# macos-* — своя (артефакты прогона macos-core.yml, разложенные в third_party/osmand-core/macos-*).
# Отправляется только то, что совпало с scripts/third-party.lock.
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/third-party.lock
C=third_party/osmand-core
T=$(mktemp -d)
[ $# -gt 0 ] || set -- linux windows macos-arm64 macos-x64
files=()
for what in "$@"; do
	case "$what" in
		linux)
			(cd $C/linux-x64 && printf '%s\n' "$CORE_LINUX_SHA256" | sed '/^$/d' | sha256sum -c) \
				|| { echo "ядро Linux не то, что в third-party.lock — поправить CORE_LINUX_*"; exit 1; }
			(cd $C && zip -qr -9 -X "$T/$CORE_LINUX_ASSET" linux-x64)
			files+=("$T/$CORE_LINUX_ASSET") ;;
		windows)
			[ -f $C/windows-x64/OsmAndCoreWithJNI_standalone.dll ] || { echo "нет ядра: scripts/build-osmand-core-windows.sh"; exit 1; }
			(cd $C && zip -qr -9 -X "$T/$CORE_WINDOWS_ASSET" windows-x64)
			sum=$(sha256sum "$T/$CORE_WINDOWS_ASSET" | cut -d' ' -f1)
			[ "$sum" = "$CORE_WINDOWS_SHA256" ] || { echo "$CORE_WINDOWS_ASSET: sha256 $sum — не тот, что в third-party.lock (CORE_WINDOWS_SHA256)"; exit 1; }
			files+=("$T/$CORE_WINDOWS_ASSET") ;;
		macos-arm64|macos-x64)
			if [ "$what" = macos-arm64 ]; then asset=$CORE_MACOS_ARM64_ASSET; sums=$CORE_MACOS_ARM64_SHA256
			else asset=$CORE_MACOS_X64_ASSET; sums=$CORE_MACOS_X64_SHA256; fi
			(cd "$C/$what" && printf '%s\n' "$sums" | sed '/^$/d' | sha256sum -c) \
				|| { echo "ядро $what не то, что в third-party.lock — поправить CORE_MACOS_*"; exit 1; }
			(cd $C && zip -qr -9 -X "$T/$asset" "$what")
			files+=("$T/$asset") ;;
		*) echo "не знаю: $what (linux | windows | macos-arm64 | macos-x64)"; exit 2 ;;
	esac
done
gh release view deps >/dev/null 2>&1 || gh release create deps --title "Сторонние части сборки" --prerelease \
	--notes "Не выпуск Rumb: то, что CI берёт для сборки (scripts/third-party.lock): ядро OsmAnd для Linux (сборка OsmAnd) и для Windows (своя, scripts/build-osmand-core-windows.sh) и macOS (своя, scripts/build-osmand-core-macos.sh)."
gh release upload deps "${files[@]}" --clobber
