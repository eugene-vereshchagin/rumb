#!/bin/bash
# Переносная сборка Rumb для Windows x64 — zip: Java (jlink из jmods JDK для Windows той же
# версии, что и JDK сборки), jar-ы, ядро OsmAnd (third_party/osmand-core/windows-x64,
# scripts/build-osmand-core-windows.sh), стили, значки, Rumb.bat.
#   WIN_JDK=<распакованный JDK для Windows>  JLINK=<jlink этой же версии для Linux>
# Итог: app-desktop/build/compose/binaries/main/windows/Rumb-<версия>-windows-x64.zip
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(cat VERSION)
: "${WIN_JDK:?WIN_JDK — папка JDK 21 для Windows (с jmods)}"
JLINK=${JLINK:-jlink}
CORE=third_party/osmand-core/windows-x64
[ -f "$CORE/OsmAndCoreWithJNI_standalone.dll" ] || { echo "нет ядра: scripts/build-osmand-core-windows.sh"; exit 1; }
./gradlew -q :app-desktop:windowsLibs
OUT=app-desktop/build/compose/binaries/main/windows
APP=$OUT/Rumb
rm -rf "$APP"; mkdir -p "$APP/resources"
"$JLINK" --module-path "$WIN_JDK/jmods" --output "$APP/runtime" --strip-debug --no-header-files --no-man-pages \
  --add-modules java.base,java.datatransfer,java.xml,java.prefs,java.desktop,java.instrument,java.logging,java.management,java.security.sasl,java.naming,java.net.http,java.security.jgss,java.transaction.xa,java.sql,jdk.crypto.ec,jdk.unsupported,jdk.zipfs,jdk.localedata
cp -r app-desktop/build/windows/lib "$APP/lib"
cp -r "$CORE" "$APP/resources/osmand-core"
cp -r third_party/osmand-styles "$APP/resources/styles"
cp -r third_party/osmand-icons "$APP/resources/icons"
cp LICENSE NOTICE.md "$APP/"
# значок для ярлыков и установщика; из app.png:
#   convert app.png -define icon:auto-resize=256,64,48,32,16 packaging/windows/rumb.ico
cp packaging/windows/rumb.ico "$APP/rumb.ico"
# заставка, пока нет окна (первый запуск — до минуты); как сделана — packaging/windows/splash.sh
cp packaging/windows/splash.png "$APP/splash.png"
cat > "$APP/Rumb.bat" <<'B'
@echo off
rem Rumb: запуск без окна консоли. Журналы: %LOCALAPPDATA%\rumb\logs
set "D=%~dp0"
rem ошибки ядра карты - в core.log (прошлый запуск - core.log.1); занят второй копией Rumb - без него
set "L=%LOCALAPPDATA%\rumb\logs"
if not exist "%L%" mkdir "%L%"
move /y "%L%\core.log" "%L%\core.log.1" >nul 2>&1
set "E=nul"
(type nul >"%L%\core.log") 2>nul && set "E=%L%\core.log"
set QT_FORCE_STDERR_LOGGING=1
start "" /b "%D%runtime\bin\javaw.exe" -splash:"%D%splash.png" -Xmx2g -Djpackage.app-version=VER -Dcompose.application.resources.dir="%D%resources" -cp "%D%lib\*" osmand.app.MainKt %* >nul 2>"%E%"
B
sed -i "s/VER/$VER/; s/\$/\r/" "$APP/Rumb.bat"
rm -f "$OUT/Rumb-$VER-windows-x64.zip"
(cd "$OUT" && zip -qr -9 "Rumb-$VER-windows-x64.zip" Rumb)
ls -la "$OUT"/*.zip
