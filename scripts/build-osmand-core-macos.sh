#!/bin/bash
# Ядро OsmAnd (OpenGL) с JNI для macOS: собирается на Mac той же архитектуры (Apple Silicon или
# Intel), обычно — на GitHub: .github/workflows/macos-core.yml. Около 10 ГБ на диске.
# Нужны: Xcode, cmake, JDK 17+, python3, pcre2 (brew install pcre2) — для сборки SWIG.
# Итог: third_party/osmand-core/macos-{arm64,x64}/*.dylib. Зависимости — только системные.
set -euo pipefail
R="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
[ "$(uname -s)" = Darwin ] || { echo "только на macOS"; exit 1; }
case "$(uname -m)" in
	arm64) ARCH=arm64; OUT=macos-arm64 ;;
	x86_64) ARCH=x86_64; OUT=macos-x64 ;;
	*) echo "не знаю архитектуру $(uname -m)"; exit 1 ;;
esac
W="${MACCORE_DIR:-$R/../tmp/maccore}"; mkdir -p "$W"; W="$(cd "$W" && pwd)"
JOBS=${JOBS:-$(sysctl -n hw.ncpu)}
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home)}"
export OSMAND_BUILD_CPU_CORES_NUM=$JOBS

# те же ревизии, что у ядра для Windows (scripts/build-osmand-core-windows.sh)
rev() { sed -n "s/^$1=\([0-9a-f]\{40\}\)$/\1/p" "$R/scripts/build-osmand-core-windows.sh"; }

fetch() { # dir url rev
	[ -d "$W/$1/.git" ] && return 0
	mkdir -p "$W/$1"
	git -C "$W/$1" init -q
	git -C "$W/$1" remote add origin "https://github.com/osmandapp/$2"
	git -C "$W/$1" fetch -q --depth 1 origin "$3"
	git -C "$W/$1" checkout -q FETCH_HEAD
}
fetch build       OsmAnd-build       "$(rev BUILD_REV)"
fetch core        OsmAnd-core        "$(rev CORE_REV)"
fetch core-legacy OsmAnd-core-legacy "$(rev LEGACY_REV)"
fetch resources   OsmAnd-resources   "$(rev RES_REV)"

for d in build core; do
	P="$R/scripts/osmand-core-macos/$d-macos.patch"
	if ! git -C "$W/$d" apply --reverse --check "$P" 2>/dev/null; then git -C "$W/$d" apply "$P"; fi
done

[ "${1:-}" != --sources-only ] || exit 0

# SWIG 4.1.1 — та же версия, что у готовых классов Java (OsmAndCore_jni.jar)
SWIG_PREFIX="$W/tools/swig-4.1.1"
if [ ! -x "$SWIG_PREFIX/bin/swig" ]; then
	mkdir -p "$W/src"
	curl -fsSL --retry 3 -o "$W/src/swig.tar.gz" https://downloads.sourceforge.net/project/swig/swig/swig-4.1.1/swig-4.1.1.tar.gz
	tar xzf "$W/src/swig.tar.gz" -C "$W/src"
	(cd "$W/src/swig-4.1.1" && ./configure --prefix="$SWIG_PREFIX" --without-alllang >/dev/null && make -j"$JOBS" >/dev/null && make install >/dev/null)
fi
export SWIG="$SWIG_PREFIX/bin/swig"

# настройка заодно скачивает сторонние библиотеки и собирает Qt
B="$W/baked/$ARCH-macosx-clang-release.make"; mkdir -p "$B"
CC="$(xcrun --find clang)"; CXX="$(xcrun --find clang++)"; export CC CXX
cmake -S "$W/build" -B "$B" -G "Unix Makefiles" \
	-DCMAKE_TARGET_BUILD_TOOL:STRING=make -DOSMAND_TARGET="$ARCH-macosx-clang" \
	-DCMAKE_BUILD_TYPE:STRING=Release -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -DOSMAND_NO_JAVA_SAMPLES=ON
[ "${1:-}" != --configure-only ] || exit 0
make -C "$B" OsmAndCore_ResourcesBundle_generate
make -C "$B" -j"$JOBS" OsmAndCore_ResourcesBundle_shared OsmAndCoreWithJNI_standalone

D="$R/third_party/osmand-core/$OUT"; mkdir -p "$D"
for n in OsmAndCoreWithJNI_standalone OsmAndCore_ResourcesBundle_shared; do
	f="$(find "$W/binaries/macosx" -name "lib$n.dylib" | head -1)"
	[ -n "$f" ] || { echo "нет lib$n.dylib"; exit 1; }
	cp "$f" "$D/"
	strip -x "$D/lib$n.dylib"
	codesign --force --sign - "$D/lib$n.dylib"   # strip ломает подпись, без неё arm64 не загрузит
	otool -L "$D/lib$n.dylib"
	# чужие библиотеки (Homebrew, XQuartz) у пользователя не найдутся
	if otool -L "$D/lib$n.dylib" | tail -n +2 | awk '{print $1}' | grep -vE "^(/usr/lib/|/System/|@rpath/lib$n)"; then
		echo "lib$n.dylib зависит от несистемных библиотек (выше)"; exit 1
	fi
done
ls -la "$D"
