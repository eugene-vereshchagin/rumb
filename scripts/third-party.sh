#!/bin/bash
# Сторонние части сборки (не в git) — по закреплённым версиям scripts/third-party.lock:
#   java          OsmAnd-java + OsmAnd-shared → third_party/osmand-java/*.jar
#   styles        стили карты и значки       → third_party/osmand-styles, osmand-icons
#   core-linux    ядро OsmAnd для Linux       → third_party/osmand-core/linux-x64 (из выпуска `deps`)
#   core-windows  ядро OsmAnd для Windows     → third_party/osmand-core/windows-x64 (из выпуска `deps`)
#   core-macos-arm64, core-macos-x64  ядро OsmAnd для macOS → third_party/osmand-core/macos-* (из `deps`)
#   resources     клон OsmAnd-resources рядом с репозиторием и ссылка ../resources — для сборки форка
#   all           всё, кроме core-windows и core-macos-*
# Клоны OsmAnd и OsmAnd-resources ищутся рядом с репозиторием (../OsmAnd, ../OsmAnd-resources —
# так их ждёт osmand-java/); нет — неглубокие sparse-клоны нужной ревизии там же. Готовый клон
# другой ревизии не трогается — только предупреждение (локальная работа).
set -euo pipefail
R="$(cd "$(dirname "$0")/.." && pwd)"
cd "$R"
. scripts/third-party.lock
UP="$(cd "$R/.." && pwd)"
DEPS_URL="https://github.com/${GITHUB_REPOSITORY:-eugene-vereshchagin/rumb}/releases/download/deps"

clone() { # dir url rev sparse-paths...
	local dir=$1 url=$2 rev=$3; shift 3
	if [ -d "$dir/.git" ]; then
		local have; have=$(git -C "$dir" rev-parse HEAD)
		[ "$have" = "$rev" ] || echo "ВНИМАНИЕ: $dir на $have, закреплена $rev" >&2
		return 0
	fi
	mkdir -p "$dir"
	git -C "$dir" init -q
	git -C "$dir" remote add origin "$url"
	git -C "$dir" sparse-checkout set "$@"
	git -C "$dir" fetch -q --depth 1 --filter=blob:none origin "$rev"
	git -C "$dir" checkout -q FETCH_HEAD
}

resources() {
	clone "$UP/OsmAnd-resources" https://github.com/osmandapp/OsmAnd-resources.git "$OSMAND_RESOURCES_REV" \
		poi abbr routing obf_creation rendering_styles color-palette
	# сборка форка (rumb-android) ждёт их под именем resources
	[ -e "$UP/resources" ] || ln -s OsmAnd-resources "$UP/resources"
}

java_jars() {
	clone "$UP/OsmAnd" https://github.com/osmandapp/OsmAnd.git "$OSMAND_REV" OsmAnd-java OsmAnd-shared
	resources
	scripts/build-osmand-java.sh
}

styles() {
	resources
	scripts/fetch-osmand-styles.sh
}

core_linux() {
	local d=third_party/osmand-core/linux-x64
	if [ ! -f "$d/libOsmAndCoreWithJNI_standalone.so" ]; then
		local z; z=$(mktemp -d)/core.zip
		curl -fsSL --retry 3 -o "$z" "$DEPS_URL/$CORE_LINUX_ASSET"
		mkdir -p "$d" && unzip -q -o "$z" -d third_party/osmand-core
		rm -f "$z"
	fi
	(cd "$d" && printf '%s\n' "$CORE_LINUX_SHA256" | sed '/^$/d' | sha256sum -c --quiet) \
		|| { echo "ядро Linux не совпало с закреплённым (third-party.lock)"; exit 1; }
}

core_windows() {
	local d=third_party/osmand-core
	if [ -f "$d/windows-x64/OsmAndCoreWithJNI_standalone.dll" ]; then return 0; fi
	local z; z=$(mktemp -d)/core.zip
	curl -fsSL --retry 3 -o "$z" "$DEPS_URL/$CORE_WINDOWS_ASSET"
	echo "$CORE_WINDOWS_SHA256  $z" | sha256sum -c --quiet || { echo "ядро Windows не совпало с закреплённым"; exit 1; }
	mkdir -p "$d" && unzip -q -o "$z" -d "$d"
	rm -f "$z"
}

core_macos() { # arm64 | x64
	local d=third_party/osmand-core/macos-$1 asset sums
	case "$1" in
		arm64) asset=$CORE_MACOS_ARM64_ASSET; sums=$CORE_MACOS_ARM64_SHA256 ;;
		x64) asset=$CORE_MACOS_X64_ASSET; sums=$CORE_MACOS_X64_SHA256 ;;
	esac
	if [ ! -f "$d/libOsmAndCoreWithJNI_standalone.dylib" ]; then
		local z; z=$(mktemp -d)/core.zip
		curl -fsSL --retry 3 -o "$z" "$DEPS_URL/$asset"
		mkdir -p "$d" && unzip -q -o "$z" -d third_party/osmand-core
		rm -f "$z"
	fi
	# shasum есть и на macOS, и на Linux
	(cd "$d" && printf '%s\n' "$sums" | sed '/^$/d' | shasum -a 256 -c -) \
		|| { echo "ядро macOS $1 не совпало с закреплённым (third-party.lock)"; exit 1; }
}

[ $# -gt 0 ] || set -- all
for what in "$@"; do
	case "$what" in
		java) java_jars ;;
		styles) styles ;;
		resources) resources ;;
		core-linux) core_linux ;;
		core-windows) core_windows ;;
		core-macos-arm64) core_macos arm64 ;;
		core-macos-x64) core_macos x64 ;;
		all) java_jars; styles; core_linux ;;
		*) echo "не знаю: $what (java | styles | resources | core-linux | core-windows | core-macos-arm64 | core-macos-x64 | all)"; exit 2 ;;
	esac
done
