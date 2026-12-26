#!/bin/bash
# Все ли системные библиотеки ядра карты записаны в зависимости пакета: scripts/check-deb.sh <файл.deb>
# jpackage берёт зависимости из библиотек машины, где идёт сборка: нет там libGLU — нет и в пакете,
# и на чистой системе карта не рисуется.
set -euo pipefail
DEB=${1:?файл .deb}
D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
dpkg-deb -x "$DEB" "$D"
DEPENDS=" $(dpkg-deb -f "$DEB" Depends | sed 's/([^)]*)//g; s/[,|]/ /g') "
failed=0
while read -r lib; do
  [ -z "$(find "$D" -name "$lib" -print -quit)" ] || continue   # своя, в пакете
  pkgs=$({ dpkg -S "*/$lib" 2>/dev/null || true; } | { grep -v '^diversion' || true; } | sed 's/: .*//; s/, /\n/g; s/:[a-z0-9]*$//' | sort -u)
  ok=
  for p in $pkgs; do [[ $DEPENDS == *" $p "* ]] && ok=1; done
  [ -n "$ok" ] || { echo "НЕТ в зависимостях: $lib (${pkgs:-пакет не найден: библиотеки нет на этой машине})"; failed=1; }
done < <(find "$D" -name 'libOsmAnd*.so' -exec objdump -p {} \; | awk '/NEEDED/ {print $2}' | grep -v '^ld-linux' | sort -u)
[ $failed = 0 ] && echo "зависимости пакета на месте"
exit $failed
