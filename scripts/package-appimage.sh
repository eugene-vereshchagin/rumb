#!/bin/bash
# AppImage из образа приложения (./gradlew :app-desktop:createDistributable):
# AppDir = образ jpackage + AppRun + rumb.desktop + значок, упаковка — appimagetool
# (путь в APPIMAGETOOL или в PATH; https://github.com/AppImage/appimagetool/releases).
# Итог: app-desktop/build/compose/binaries/main/appimage/Rumb-<версия>-x86_64.AppImage
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(sed -n 's/.*packageVersion = "\(.*\)".*/\1/p' app-desktop/build.gradle.kts)
IMG=app-desktop/build/compose/binaries/main/app/rumb
OUT=app-desktop/build/compose/binaries/main/appimage
TOOL=${APPIMAGETOOL:-$(command -v appimagetool || command -v appimagetool-x86_64.AppImage || true)}
[ -x "$IMG/bin/rumb" ] || { echo "нет образа: ./gradlew :app-desktop:createDistributable"; exit 1; }
[ -n "$TOOL" ] || { echo "нет appimagetool (APPIMAGETOOL=<путь>)"; exit 1; }
APPDIR=$OUT/Rumb.AppDir
rm -rf "$APPDIR"; mkdir -p "$APPDIR/usr"
cp -a "$IMG/." "$APPDIR/usr/"
cat > "$APPDIR/AppRun" <<'R'
#!/bin/sh
HERE=$(dirname "$(readlink -f "$0")")
exec "$HERE/usr/bin/rumb" "$@"
R
chmod +x "$APPDIR/AppRun"
cp app-desktop/src/main/resources/icon/app.png "$APPDIR/rumb.png"
cat > "$APPDIR/rumb.desktop" <<D
[Desktop Entry]
Type=Application
Name=Rumb
Name[ru]=Румб
Comment=Points and tracks on OsmAnd offline maps
Comment[ru]=Свои точки и треки на офлайн-картах OsmAnd
Exec=rumb
Icon=rumb
Categories=Education;Geography;
Terminal=false
X-AppImage-Version=$VER
D
ARCH=x86_64 "$TOOL" --no-appstream "$APPDIR" "$OUT/Rumb-$VER-x86_64.AppImage"
ls -la "$OUT"/*.AppImage
