#!/bin/bash
# Скачивает готовую сборку нового ядра OsmAnd (OpenGL) для Linux x64.
set -euo pipefail
DIR="$(cd "$(dirname "$0")/.." && pwd)/third_party/osmand-core/linux-x64"
BASE=https://builder.osmand.net/binaries/amd64-linux-clang
mkdir -p "$DIR"
curl -fsS -o "$DIR/libOsmAndCoreWithJNI_standalone.so" "$BASE/libOsmAndCoreWithJNI_standalone.so"
curl -fsS -o "$DIR/libOsmAndCore_ResourcesBundle_shared.so" "$BASE/libOsmAndCore_ResourcesBundle_shared.so"
curl -fsS -o "$DIR/OsmAndCore_jni.jar" "$BASE/OsmAndCore_JavaSample1.jar"
ls -la "$DIR"
