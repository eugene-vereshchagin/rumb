#!/bin/bash
# Cross-compile the OsmAnd native core + JNI wrapper for Windows x64 on Linux
# (MinGW-w64 GCC 14, posix threads). Verified 2026-12-21 on Debian 13.
#
# Needs (system): x86_64-w64-mingw32-{gcc,g++}-posix, cmake >= 3.21, make, python3, git, curl,
#                 a JDK 17+ (javac, jar), a host C/C++ compiler and pcre2 headers (for SWIG).
# Output: $W/out/
#   OsmAndCoreWithJNI_standalone.dll       - core + JNI (static Qt, Skia, GDAL, ICU ...)
#   OsmAndCore_ResourcesBundle_shared.dll  - embedded resources (styles, fonts, ICU data ...)
#   OsmAndCore_jni_windows-built.jar       - SWIG Java classes of this exact core (javac --release 17)
# Runtime deps of the DLLs are only Windows system DLLs (opengl32, glu32, dwrite, ...);
# libstdc++/libgcc/winpthread are linked statically.
set -e
# Рабочая папка (~11 ГБ): WINCORE_DIR или ../tmp/wincore рядом с репозиторием; итог — ещё и в
# third_party/osmand-core/windows-x64. Патчи — scripts/osmand-core-windows/.
R="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
W="${WINCORE_DIR:-$R/../tmp/wincore}"; mkdir -p "$W"; W="$(cd "$W" && pwd)"
export TMPDIR="$W/tmp"; mkdir -p "$TMPDIR"
JOBS=${JOBS:-8}
cd "$W"

# Pinned source revisions (those that were built and tested)
BUILD_REV=54356f2a6d1d07fe67510a25ec7912c0c63b277d
CORE_REV=a3ec2c58f7a1ce22a7b291614f1dfc18211aee99
LEGACY_REV=bb04009adc46fffe1544ec5d4f319cfc8a2dfac3
RES_REV=14b35afb08f0ab38ba4bab9d5234790b92349262

fetch() { # dir url rev
	[ -d "$1" ] && return 0
	mkdir -p "$1" && (cd "$1" && git init -q && git remote add origin "$2" \
		&& git fetch -q --depth 1 origin "$3" && git checkout -q FETCH_HEAD)
}

# 1. Sources: layout expected by OsmAnd-build is build/ core/ core-legacy/ resources/ side by side.
#    resources must be a FULL checkout (misc/icu4c, fonts, icons ... go into the bundle).
fetch build       https://github.com/osmandapp/OsmAnd-build       $BUILD_REV
fetch core        https://github.com/osmandapp/OsmAnd-core        $CORE_REV
fetch core-legacy https://github.com/osmandapp/OsmAnd-core-legacy $LEGACY_REV
fetch resources   https://github.com/osmandapp/OsmAnd-resources   $RES_REV

# 2. Patches (idempotent)
#    already applied -> skip; does not fit -> stop, or a core without our fixes would be built silently
apply() { # dir patch
	git -C "$1" apply --reverse --check "$2" 2>/dev/null && return 0
	git -C "$1" apply "$2" || { echo "ERROR: $2 does not apply to $1" >&2; return 1; }
}
apply build "$R/scripts/osmand-core-windows/build-mingw-cross.patch"
apply core  "$R/scripts/osmand-core-windows/core-mingw-cross.patch"
[ "${1:-}" != --sources-only ] || exit 0   # only check that the patches fit

# 3. Local tools
#    SWIG 4.1.1: the version that matches the Linux prebuilt OsmAndCore_jni.jar
#    (4.0.2 generates code GCC rejects; 4.2.x renames std::vector capacity/reserve natives).
SWIG_PREFIX="$W/tools/swig-4.1.1"
if [ ! -x "$SWIG_PREFIX/bin/swig" ]; then
	mkdir -p dl src
	curl -sSL -o dl/swig-4.1.1.tar.gz https://downloads.sourceforge.net/project/swig/swig/swig-4.1.1/swig-4.1.1.tar.gz
	tar xzf dl/swig-4.1.1.tar.gz -C src
	(cd src/swig-4.1.1 && ./configure --prefix="$SWIG_PREFIX" --without-alllang && nice make -j$JOBS && make install)
fi
export SWIG="$SWIG_PREFIX/bin/swig"
#    posix-thread variants of the MinGW compilers under the default names (Qt's CROSS_COMPILE and
#    the cmake toolchain both call x86_64-w64-mingw32-gcc/g++)
mkdir -p tools/bin
for t in gcc g++ c++ cpp; do ln -sf /usr/bin/x86_64-w64-mingw32-$t-posix tools/bin/x86_64-w64-mingw32-$t; done
export PATH="$W/tools/bin:$PATH"
export OSMAND_BUILD_CPU_CORES_NUM=$JOBS   # used by the Qt build

# 4. Windows jni_md.h (the host JDK only has linux/jni_md.h)
JH=${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}
mkdir -p jni-win/include/win32
cp "$JH/include/jni.h" jni-win/include/
cat > jni-win/include/win32/jni_md.h <<'EOF'
#ifndef _JAVASOFT_JNI_MD_H_
#define _JAVASOFT_JNI_MD_H_
#define JNIEXPORT __declspec(dllexport)
#define JNIIMPORT __declspec(dllimport)
#define JNICALL __stdcall
typedef int jint;
typedef long long jlong;
typedef signed char jbyte;
#endif
EOF

# 5. Configure. This also downloads + patches every external and builds Qt 5.15 (static and shared,
#    ~10 min) via core/externals/qtbase-desktop/build.sh windows gcc amd64.
B="$W/baked/amd64-windows-gcc-release.make"
mkdir -p "$B"
(cd "$B" && nice cmake -G "Unix Makefiles" \
	-DCMAKE_TARGET_BUILD_TOOL:STRING=make \
	-DCMAKE_TOOLCHAIN_FILE="$W/build/targets/amd64-windows-gcc.cmake" \
	-DCMAKE_BUILD_TYPE:STRING=Release \
	-DOSMAND_NO_JAVA_SAMPLES=ON \
	-DJAVA_INCLUDE_PATH="$W/jni-win/include" -DJAVA_INCLUDE_PATH2="$W/jni-win/include/win32" \
	-DJAVA_AWT_INCLUDE_PATH="$W/jni-win/include" \
	-DJAVA_AWT_LIBRARY="$JH/lib/libjawt.so" -DJAVA_JVM_LIBRARY="$JH/lib/server/libjvm.so" \
	"$W/build")

# 6. Build (resource list first: it writes resources/resources-bundle.cmake, then cmake re-runs)
(cd "$B" && nice make OsmAndCore_ResourcesBundle_generate)
(cd "$B" && nice make -j$JOBS OsmAndCore_ResourcesBundle_shared OsmAndCoreWithJNI_standalone)

# 7. Java classes of this core (optional: the Linux prebuilt jar works too)
rm -rf "$W/jcls" && mkdir -p "$W/jcls"
javac --release 17 -nowarn -d "$W/jcls" $(find "$B/core/wrappers/java/gen/java" -name '*.java')

# 8. Collect: names without the "lib" prefix, as System.mapLibraryName() expects on Windows
O="$W/binaries/windows/gcc-amd64/Release"
mkdir -p "$W/out"
cp "$O/libOsmAndCoreWithJNI_standalone.dll" "$W/out/OsmAndCoreWithJNI_standalone.dll"
cp "$O/libOsmAndCore_ResourcesBundle_shared.dll" "$W/out/OsmAndCore_ResourcesBundle_shared.dll"
x86_64-w64-mingw32-strip "$W/out/"*.dll
(cd "$W/jcls" && jar cf "$W/out/OsmAndCore_jni_windows-built.jar" .)
ls -la "$W/out"
for f in "$W/out/"*.dll; do echo "== $f"; x86_64-w64-mingw32-objdump -p "$f" | grep "DLL Name"; done
mkdir -p "$R/third_party/osmand-core/windows-x64"
cp "$W/out/"*.dll "$R/third_party/osmand-core/windows-x64/"
