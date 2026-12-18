#!/bin/bash
# Проверка окна на виртуальном экране: запуск, перетаскивание, зум, настройка карты, панели, выход по Ctrl+Q.
# Запуск: xvfb-run -a -s "-screen 0 1400x900x24" dbus-run-session -- scripts/ui-smoke.sh <папка-для-снимков>
# START_WAIT=<с> — сколько ждать карту после появления окна (по умолчанию 8).
# Настройки и данные теста — в <папка>/xdg, чтобы не трогать настоящие. Кэш — настоящий:
# там кэш шейдеров видеокарты, без него каждый прогон — холодный старт на ~35 с.
set -u
# Только виртуальный экран: скрипт жмёт клавиши и мышь — на настоящем экране это ввод
# в чужие окна (однажды так и вышло: нажатия ушли в экран блокировки).
if ! pgrep -a Xvfb | grep -qE " ${DISPLAY:-none}( |$)"; then
  echo "ОТКАЗ: DISPLAY=${DISPLAY:-} — не Xvfb. Запускать через xvfb-run (см. выше)."; exit 2
fi
OUT=$(realpath -m "${1:-build/ui-smoke}")
mkdir -p "$OUT/xdg"
cd "$(dirname "$0")/.."
# OSMAND_DUMP_FRAMES=<папка> — сохранять кадры ядра (отладка); передаётся как есть, если задана
export XDG_CONFIG_HOME="$OUT/xdg/config" XDG_DATA_HOME="$OUT/xdg/data"
./gradlew -q :app-desktop:run ${GRADLE_ARGS:-} > "$OUT/run.log" 2>&1 &
GRADLE_PID=$!
for i in $(seq 1 120); do
  WID=$(xdotool search --name "OsmAnd Desktop" 2>/dev/null | head -1)
  [ -n "$WID" ] && break
  sleep 1
done
if [ -z "${WID:-}" ]; then echo "окно не появилось"; kill $GRADLE_PID; exit 1; fi
xdotool windowmove "$WID" 0 0 windowsize "$WID" 1280 820
sleep "${START_WAIT:-8}"
shot() { import -window root "$OUT/$1.png"; }
at() { xdotool mousemove --window "$WID" "$1" "$2"; }   # координаты внутри окна
click() { at "$1" "$2"; xdotool click 1; }
shot 1-start
at 700 450; xdotool mousedown 1
for i in $(seq 1 30); do xdotool mousemove_relative -- -10 -5; sleep 0.02; done
xdotool mouseup 1
sleep 3; shot 2-after-drag
at 640 400
for i in $(seq 1 6); do xdotool click 4; sleep 0.1; done
sleep 3; shot 3-after-zoom
# поворот и наклон правой кнопкой
at 640 400; xdotool mousedown 3
for i in $(seq 1 20); do xdotool mousemove_relative -- 6 -4; sleep 0.02; done
xdotool mouseup 3
sleep 3; shot 4-rotated
# меню
click 36 36
sleep 1.5; shot 5-drawer
xdotool key Escape; sleep 1
# «Мои места» (в свежем профиле — пусто, с кнопкой импорта) и диалог импорта
click 36 36; sleep 1.5
click 120 125; sleep 2; shot 5b-my-places
click 230 300; sleep 1.5; shot 5c-import
xdotool key Escape; sleep 1; xdotool key Escape; sleep 1
# «Настройка карты» через меню: стиль Topo, ночь, обратно OsmAnd, маршруты
click 36 36; sleep 1.5
click 120 237; sleep 2; shot 6-configure-map
click 120 145; sleep 1.5; shot 6b-styles          # список стилей
click 450 382; sleep 6; shot 6c-topo              # Topo
click 120 210; sleep 1.5; click 450 390; sleep 1  # ночь
click 120 145; sleep 1.5; click 450 174; sleep 6; shot 6d-night   # обратно OsmAnd, ночью
click 120 210; sleep 1.5; click 450 342; sleep 2  # снова день
xdotool key Escape; sleep 1
# настройки (Ctrl+,) и список языков интерфейса
at 640 400; xdotool key ctrl+comma
sleep 2; shot 7-settings
click 120 145; sleep 1.5; shot 7b-languages
xdotool key Escape; sleep 1; xdotool key Escape; sleep 1
at 640 400; xdotool key F3
sleep 2; shot 8-debug
xdotool key F3
# панель «Карты» через меню
click 36 36; sleep 1.5
click 120 293; sleep 2; shot 9-maps
# вкладка «Скачать» (каталог OsmAnd)
click 315 88; sleep 6; shot 10-catalog
click 200 140; xdotool type --delay 80 "geor"; sleep 1.5; shot 11-search
xdotool key Escape; sleep 1
at 640 400; xdotool key ctrl+q
# Ждём выхода именно своего экземпляра (может работать и другой, на настоящем экране)
# (приложение запускает демон Gradle, поэтому узнаём своё по XDG_CONFIG_HOME)
my_app() {
  for p in $(pgrep -f osmand.app.MainKt); do
    tr '\0' '\n' < "/proc/$p/environ" 2>/dev/null | grep -qx "XDG_CONFIG_HOME=$OUT/xdg/config" && echo "$p"
  done
}
APP_PID=""
for i in $(seq 1 10); do
  APP_PID=$(my_app)
  [ -z "$APP_PID" ] && break
  sleep 1
done
if [ -n "$APP_PID" ]; then echo "ОШИБКА: приложение не завершилось по Ctrl+Q"; kill $APP_PID; fi
wait $GRADLE_PID 2>/dev/null
echo "готово: $OUT"
