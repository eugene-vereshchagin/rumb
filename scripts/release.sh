#!/bin/bash
# Выпуск X.Y.Z — локальная часть (docs/release.md). Ничего не отправляет на GitHub.
#   scripts/release.sh 0.2.0 [--no-tests]
# На ветке dev, без незакоммиченного: тесты; VERSION = X.Y.Z, «## Что дальше» в CHANGELOG →
# «## X.Y.Z — дата»; коммит «Выпуск X.Y.Z»; main перематывается на него (fast-forward);
# на dev — следующая версия в работе (X.(Y+1).0-dev) и новый «## Что дальше» с [skip ci].
# Потом — отправить обе ветки (скрипт напомнит команду): push в main запускает сборки и выпуск.
set -euo pipefail
cd "$(dirname "$0")/.."
VER=${1:?номер выпуска: scripts/release.sh X.Y.Z}
[[ $VER =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "номер — X.Y.Z, а не «$VER»"; exit 2; }
[ "$(git branch --show-current)" = dev ] || { echo "выпуск делается с ветки dev"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "есть незакоммиченное — сначала закоммитить"; git status --short; exit 1; }
case "$(cat VERSION)" in *-dev) ;; *) echo "VERSION не «-dev»: $(cat VERSION)"; exit 1;; esac
git rev-parse -q --verify "refs/tags/v$VER" >/dev/null && { echo "тег v$VER уже есть"; exit 1; }
grep -q '^## Что дальше' CHANGELOG.md || { echo "в CHANGELOG.md нет «## Что дальше»"; exit 1; }
if [ "${2:-}" != --no-tests ]; then
  ./gradlew -q -p core test
  ./gradlew -q test
fi
echo "$VER" > VERSION
sed -i "0,/^## Что дальше.*/s//## $VER — $(date +%d.%m.%Y)/" CHANGELOG.md
python3 scripts/check-docs.py
git commit -q -am "Выпуск $VER"
# main — только перемоткой вперёд: в main не должно быть ничего, чего нет в dev
git merge-base --is-ancestor main HEAD || { echo "в main есть коммиты не из dev — разобраться руками"; exit 1; }
git branch -f main HEAD
# следующая — в работе
IFS=. read -r a b c <<<"$VER"
echo "$a.$((b + 1)).0-dev" > VERSION
python3 - <<'PY'
import re, pathlib
p = pathlib.Path("CHANGELOG.md"); s = p.read_text(encoding="utf-8")
s = re.sub(r"^## ", "## Что дальше\n\n## ", s, count=1, flags=re.M)
p.write_text(s, encoding="utf-8")
PY
python3 scripts/check-docs.py
git commit -q -am "После выпуска $VER: в работе $(cat VERSION) [skip ci]"
echo
echo "Готово локально: main → «Выпуск $VER», dev → $(cat VERSION)."
echo "Отправить (CI соберёт всё и выпустит v$VER):  git push github main dev"
