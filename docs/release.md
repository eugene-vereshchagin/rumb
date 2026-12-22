# Выпуски: от локального git до сайта

```
локально (dev) ──push──▶ GitHub dev: проверки и тесты
      │
scripts/release.sh X.Y.Z  (VERSION, CHANGELOG, main ← dev перемоткой)
      │
      └──push main──▶ GitHub main: проверки → сборки под все платформы → тег vX.Y.Z и выпуск
                                                                     → хук сайта (site.yml)
```

## Ветки и версии

- Работа идёт в `dev`. `main` — выпущенное: в неё попадает только `dev` перемоткой вперёд
  (fast-forward), при выпуске.
- Номер версии — один файл `VERSION`, общий для десктопа и телефона (форк читает
  `../rumb/VERSION`, versionCode = 10000·X + 100·Y + Z).
  - `X.Y.Z-dev` — в работе. В `CHANGELOG.md` первым идёт раздел `## Что дальше`: туда — строка о
    каждом заметном изменении, в том же коммите.
  - `X.Y.Z` — выпуск. Раздел `## Что дальше` становится `## X.Y.Z — дата`.
- В сборке на GitHub к версии в работе приписывается коммит: `0.2.0-dev+1a2b3c4` (видно в
  «О программе» и в отчёте об ошибке). deb и установщик Windows получают `X.Y.Z` без хвоста.
- Коммит с `[skip ci]` в сообщении не запускает CI: отправлять пачками, а не после каждой мелочи.

## Как выпустить

1. На `dev`, всё закоммичено, в `## Что дальше` перечислено новое.
2. `scripts/release.sh X.Y.Z` — тесты; `VERSION` = `X.Y.Z`; дата в CHANGELOG; коммит
   «Выпуск X.Y.Z»; `main` перематывается на него; на `dev` — следующая версия в работе (`X.(Y+1).0-dev`) и новый
   `## Что дальше` (`[skip ci]`). Ничего не отправляет.
3. `git push github main dev` (только с «да» автора). На `main` CI собирает всё и, когда всё
   зелёное, сам ставит тег `vX.Y.Z` и публикует выпуск: текст — раздел CHANGELOG, файлы ниже.
4. После выпуска CI дёргает хук сайта (когда сайт будет).

Ручной запуск: Actions → CI → Run workflow на `main` — сборки без выпуска (если в `VERSION`
версия в работе) или выпуск (если номер выпуска и тега ещё нет).

## Файлы выпуска

| файл | что это |
|---|---|
| `rumb_X.Y.Z_amd64.deb` | Debian, Ubuntu: `sudo apt install ./rumb_X.Y.Z_amd64.deb`, ставится в `/opt/rumb`, ярлык в меню |
| `Rumb-X.Y.Z-x86_64.AppImage` | любой Linux x86-64: один файл, `chmod +x` и запустить |
| `Rumb-X.Y.Z-linux-x64.tar.gz` | образ приложения без установки: распаковать, `rumb/bin/rumb` |
| `Rumb-X.Y.Z-windows-x64-setup.exe` | Windows 10/11: установщик без прав администратора, ярлык в «Пуске» |
| `Rumb-X.Y.Z-windows-x64.zip` | Windows без установки: распаковать, `Rumb.bat` |
| `Rumb-X.Y.Z-android-arm64.apk` | телефон и магнитола (Android 8+, arm64); подписан ключом выпусков — ставится поверх прежнего |
| `SHA256SUMS` | суммы файлов: `sha256sum -c SHA256SUMS` |

macOS — пока нет: готового ядра OsmAnd (OpenGL) под macOS нет, его надо собирать самим (как
для Windows, `scripts/build-osmand-core-windows.sh`). Когда будет — задание `macos` на
`macos-latest` (jpackage → `.dmg`).

## `ci.yml`: на каждый push в `dev` и `main`, на PR и вручную

| задание | когда | что делает |
|---|---|---|
| `third-party` | всегда | сторонние части по `scripts/third-party.lock`: OsmAnd-java и OsmAnd-shared (jar из исходников закреплённой ревизии), стили и значки из OsmAnd-resources, ядро OsmAnd для Linux (проверка sha256) — `scripts/third-party.sh all`; кэш по lock-файлу и скриптам; отдаёт остальным артефактом |
| `test` | всегда | тесты ядра (`./gradlew -p core test`) и приложения с мостом (`./gradlew test` под Xvfb); упало — отчёты тестов артефактом |
| `docs` | всегда | `scripts/check-docs.py`: каждое задание CI описано здесь; у версии в работе в CHANGELOG первым `## Что дальше`, у выпуска — непустой раздел с его номером |
| `linux` | `main` | образ приложения, deb (jpackage), AppImage (appimagetool закреплён по sha256), архив образа; deb ставится через apt |
| `windows` | `main` | переносной zip, собранный на Linux: Java для Windows — jlink из jmods JDK той же версии (`WIN_JDK_RELEASE`, проверка sha256 по Adoptium), ядро OsmAnd для Windows — своя сборка из выпуска `deps` (sha256 в lock-файле) — `scripts/package-windows.sh` |
| `windows-installer` | после `windows` | на Windows: zip распаковывается, Java из него запускается; установщик Inno Setup (`packaging/windows/rumb.iss`) |
| `android` | `main` | форк OsmAnd (`rumb-osmand`, ветка `rumb`) с ядром этого коммита, `assembleRumbOpenglArm64Release`, подпись ключом выпусков из секретов; без секретов — предупреждение и выпуск без APK; коммит форка — в текст выпуска |
| `release` | push в `main`, когда всё выше зелёное | в `VERSION` номер выпуска без тега: тег `vX.Y.Z`, выпуск на GitHub с разделом CHANGELOG и файлами (таблица выше) и `SHA256SUMS`; версия в работе — ничего |
| `site` | после `release`, выпустившего версию | `site.yml` для этой версии |

## `macos-core.yml`: ядро OsmAnd для macOS

Push в ветку `macos` или вручную. Всё — на Mac обеих архитектур (Apple Silicon и Intel).

| задание | что делает |
|---|---|
| `macos-core` | ядро с JNI (`scripts/build-osmand-core-macos.sh`), артефакт `osmand-core-macos-*` |
| `macos-parts` | остальные сторонние части (`scripts/third-party.sh all`, на Linux) |
| `macos-app` | проверка: карта рисуется (снимок в артефакте `shots-macos-*`), `scripts/package-macos.sh` собирает dmg, приложение из него запускается |

## `site.yml`: сайт

| задание | когда | что делает |
|---|---|---|
| `rebuild` | после выпуска (`ci.yml`, `site`), каждую ночь в 05:37 по Тбилиси и вручную | дёргает хук сборки сайта (секрет `SITE_DEPLOY_HOOK`); есть переменная `SITE_URL` — ждёт до 20 минут, пока `SITE_URL/version.txt` назовёт выпуск, иначе красное (сборка сайта упала, а висит старая версия). Нет секрета — заметка «сайта ещё нет», без ошибки |

Сайт (позже, свой репозиторий) собирается сам из этого: документы — из тега последнего
выпуска (`README.md`, `CHANGELOG.md`, `docs/`), ссылки на файлы — по именам из таблицы выше
(`https://github.com/eugene-vereshchagin/rumb/releases/download/vX.Y.Z/<файл>`); пишет
`/version.txt` с номером выпуска — по нему `rebuild` видит, что сайт обновился. Поэтому имена
файлов выпуска менять только вместе с сайтом.

## Документация

Обновляется в тех же коммитах, что и код: `CHANGELOG.md` (что нового), `README.md` (что это и как
поставить), `docs/` (процессы). Выпуск фиксирует их тегом — сайт берёт документы из тега, так что
на сайте всегда документация выпущенной версии. `docs` в CI не даёт забыть CHANGELOG и описание
новых заданий.

## Секреты и настройки репозитория (Settings → Secrets and variables → Actions)

| имя | что | без него |
|---|---|---|
| `ANDROID_KEYSTORE` | ключ выпусков Android (`~/.config/rumb/rumb-android-release.jks`) в base64: `base64 -w0 <файл>` | APK не собирается |
| `ANDROID_KEYSTORE_PASSWORD` | пароль хранилища ключа (он же пароль ключа) | — |
| `ANDROID_KEY_ALIAS` | имя ключа в хранилище | — |
| `SITE_DEPLOY_HOOK` | адрес хука сборки сайта | сайт не пересобирается (заметка) |
| `SITE_URL` (переменная) | адрес сайта, `https://…` без `/` в конце | хук без проверки, что сайт обновился |

## Выпуск `deps`: сторонние части

Не выпуск Rumb, а место для того, что CI не собирает сам: ядро OsmAnd для Windows (своя сборка
MinGW на Linux, `scripts/build-osmand-core-windows.sh`, часы и ~11 ГБ) и для Linux (сборка OsmAnd;
на их сервере она перезаписывается новой, поэтому проверенная копия — у нас). Новое ядро →
проверить приложение → поправить `CORE_*` в `scripts/third-party.lock` → `scripts/upload-deps.sh`
(отправит, только если суммы сошлись). Остальное закреплено ревизиями и суммами в том же файле;
обновление — поправить lock-файл, `scripts/third-party.sh` локально, проверить приложение.
