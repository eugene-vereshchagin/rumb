#!/usr/bin/env python3
"""Документы выпуска в порядке (запускает CI, задание docs; можно и локально):
- каждое задание .github/workflows/*.yml описано в docs/release.md (как `имя`);
- VERSION: «X.Y.Z-dev» — в работе, тогда в CHANGELOG.md первым идёт «## Что дальше»;
  «X.Y.Z» — выпуск, тогда в CHANGELOG.md есть «## X.Y.Z — <дата>» и он не пустой.
- на английских страницах мануала нет русских слов, кроме имён (CYRILLIC_OK): сайт с ними не собирается;
- мануал: scripts/manual.py (страницы на двух языках, строки интерфейса, запросы, метки CHANGELOG).
--notes X.Y.Z печатает раздел CHANGELOG этого выпуска (текст выпуска на GitHub).
"""
import pathlib
import re
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import manual  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
NEXT = "Что дальше"
# тот же список — в tools/check_site.py сайта: добавлять в оба
CYRILLIC_OK = {"Русский", "Игнор"}


def russian_in_english() -> list[str]:
    ui = dict(l.split("=", 1) for l in (ROOT / "app-desktop/src/main/resources/i18n/app/en.properties").read_text(encoding="utf-8").splitlines()
              if "=" in l and not l.startswith("#"))
    out = []
    for p in sorted((ROOT / "docs" / "manual").glob("*.en.md")):
        for n, line in enumerate(p.read_text(encoding="utf-8").splitlines(), 1):
            shown = re.sub(r"\{ui:(\w+)\}", lambda m: ui.get(m.group(1), ""), re.sub(r"`[^`]*`", "", line))
            bad = set(re.findall(r"[А-Яа-яЁё][А-Яа-яЁё\-]*", shown)) - CYRILLIC_OK
            if bad:
                out.append(f"docs/manual/{p.name}:{n}: русское на английской странице: {', '.join(sorted(bad))}")
    return out


def section(changelog: str, title: str) -> str | None:
    m = re.search(rf"^## {re.escape(title)}\b.*?$\n(.*?)(?=^## |\Z)", changelog, re.M | re.S)
    return m.group(1).strip() if m else None


def jobs(workflow: pathlib.Path) -> list[str]:
    text = workflow.read_text(encoding="utf-8")
    body = text.split("\njobs:\n", 1)[1] if "\njobs:\n" in text else ""
    return re.findall(r"^  ([A-Za-z0-9_-]+):\s*$", body, re.M)


def main() -> int:
    changelog = (ROOT / "CHANGELOG.md").read_text(encoding="utf-8")
    if len(sys.argv) == 3 and sys.argv[1] == "--notes":
        # метки мануала — не для читателя выпуска
        print(re.sub(r"[ \t]*<!--.*?-->", "", section(changelog, sys.argv[2]) or f"Rumb {sys.argv[2]}"))
        return 0
    errors = []
    release_doc = (ROOT / "docs" / "release.md").read_text(encoding="utf-8")
    for wf in sorted((ROOT / ".github" / "workflows").glob("*.yml")):
        for job in jobs(wf):
            if f"`{job}`" not in release_doc:
                errors.append(f"задание `{job}` ({wf.name}) не описано в docs/release.md")
    version = (ROOT / "VERSION").read_text(encoding="utf-8").strip()
    if not re.fullmatch(r"\d+\.\d+\.\d+(-dev)?", version):
        errors.append(f"VERSION: «{version}» — ждём X.Y.Z или X.Y.Z-dev")
    elif version.endswith("-dev"):
        first = re.search(r"^## (.+)$", changelog, re.M)
        if not first or not first.group(1).startswith(NEXT):
            errors.append(f"CHANGELOG.md: версия в работе ({version}) — первым разделом должен быть «## {NEXT}»")
    else:
        body = section(changelog, version)
        if body is None:
            errors.append(f"CHANGELOG.md: нет раздела «## {version} — <дата>» для выпуска")
        elif not body:
            errors.append(f"CHANGELOG.md: раздел {version} пустой")
        if re.search(rf"^## {NEXT}", changelog, re.M):
            errors.append(f"CHANGELOG.md: в выпуске {version} остался раздел «{NEXT}»")
    errors += russian_in_english() + manual.check()
    for e in errors:
        print(f"::error::{e}" if "GITHUB_ACTIONS" in __import__("os").environ else e)
    if not errors:
        print(f"документы в порядке (VERSION {version})")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
