#!/bin/bash
# Rumb для macOS: Rumb.app и dmg для архитектуры этого Mac (jpackage не собирает под чужую).
# Нужны third_party (scripts/third-party.sh) и ядро third_party/osmand-core/macos-*.
# Подпись — ad hoc (без Apple Developer): первый запуск пользователь разрешает сам, см. README.
# Итог: app-desktop/build/compose/binaries/main/macos/Rumb-X.Y.Z-macos-{arm64,x64}.dmg
set -euo pipefail
cd "$(dirname "$0")/.."
[ "$(uname -s)" = Darwin ] || { echo "только на macOS"; exit 1; }
case "$(uname -m)" in arm64) ARCH=arm64 ;; x86_64) ARCH=x64 ;; *) echo "не знаю $(uname -m)"; exit 1 ;; esac
VER=$(cat VERSION)
[ -f "third_party/osmand-core/macos-$ARCH/libOsmAndCoreWithJNI_standalone.dylib" ] || { echo "нет ядра macos-$ARCH"; exit 1; }
./gradlew --no-daemon :app-desktop:createDistributable
M=app-desktop/build/compose/binaries/main
APP="$M/app/Rumb.app"
# jpackage не берёт версии 0.x — настоящая прямо в Info.plist
for k in CFBundleShortVersionString CFBundleVersion; do
	/usr/libexec/PlistBuddy -c "Set :$k ${VER%%-*}" "$APP/Contents/Info.plist"
done
# macOS 15 спрашивает о доступе к локальной сети — объяснить, зачем он (местоположение по сети)
/usr/libexec/PlistBuddy -c "Add :NSLocalNetworkUsageDescription string 'Rumb can take your position from a GPS receiver, gpsd or phone on your network. Everything else works without this.'" "$APP/Contents/Info.plist"
# после всех правок: сначала библиотеки, потом пакет целиком
find "$APP" -name '*.dylib' -exec codesign --force --sign - {} +
codesign --force --deep --sign - "$APP"
codesign --verify --deep --strict "$APP"
rm -rf "$M/macos"; mkdir -p "$M/macos/dmg"
cp -R "$APP" "$M/macos/dmg/"
ln -s /Applications "$M/macos/dmg/Applications"
hdiutil create -volname Rumb -srcfolder "$M/macos/dmg" -format UDZO -ov "$M/macos/Rumb-$VER-macos-$ARCH.dmg"
rm -rf "$M/macos/dmg"
ls -la "$M/macos"
