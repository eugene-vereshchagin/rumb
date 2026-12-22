#!/usr/bin/env python3
"""Мануал из того, что лежит рядом с кодом (docs/manual.md — как им пользоваться):
  docs/manual/<страница>.{ru,en}.md  текст; {ui:ключ} — подпись кнопки из i18n
  docs/requests.toml                 запросы: сделанные — на свою страницу, открытые — в «Чего пока нет»
  CHANGELOG.md                       строки с меткой <!-- страница#раздел --> — в «Что менялось»

    scripts/manual.py                  проверить (то же делает scripts/check-docs.py в CI)
    scripts/manual.py --out content    собрать страницы Hugo (вызывает сборка сайта)

Только стандартная библиотека.
"""
import pathlib
import re
import sys
import tomllib

ROOT = pathlib.Path(__file__).resolve().parent.parent
LANGS = ("ru", "en")
NEXT = "Что дальше"
MISSING = "<!-- requests:open -->"
UI = re.compile(r"\{ui:([^}]*)\}")
ANCHOR = re.compile(r"^#{2,4} .*\{#([\w-]+)\}\s*$", re.M)
MARK = re.compile(r"\s*<!--\s*(.*?)\s*-->\s*$")


def strings(lang: str) -> dict[str, str]:
    res = {}
    for part in ("osmand", "app"):
        f = ROOT / "app-desktop/src/main/resources/i18n" / part / f"{lang}.properties"
        for line in f.read_text(encoding="utf-8").splitlines():
            if "=" in line and not line.startswith("#"):
                key, value = line.split("=", 1)
                res[key.strip()] = value.strip()
    return res


def changes() -> list[tuple[str, str, list[str] | None]]:
    """(версия, текст строки, метки); метки None — забыты, [] — «в мануале нечего менять» (<!-- - -->)."""
    res = []
    for sec in re.split(r"^## ", (ROOT / "CHANGELOG.md").read_text(encoding="utf-8"), flags=re.M)[1:]:
        title, _, body = sec.partition("\n")
        for item in re.split(r"^- ", body, flags=re.M)[1:]:
            text = " ".join(item.split())
            m = MARK.search(text)
            refs = None if not m else [r.strip() for r in m.group(1).split(",") if r.strip() not in ("", "-")]
            res.append((title.split(" — ")[0].strip(), MARK.sub("", text), refs))
    return res


def requests() -> list[dict]:
    return tomllib.loads((ROOT / "docs/requests.toml").read_text(encoding="utf-8"))["request"]


def pages(lang: str) -> dict[str, str]:
    return {f.name[:-len(f".{lang}.md")]: f.read_text(encoding="utf-8")
            for f in sorted((ROOT / "docs/manual").glob(f"*.{lang}.md"))}


def check() -> list[str]:
    errors = []
    text = {lang: pages(lang) for lang in LANGS}
    for name in sorted(set(text["ru"]) ^ set(text["en"])):
        errors.append(f"docs/manual/{name}: страница есть только на одном языке")
    anchors = {}
    for name in sorted(set(text["ru"]) & set(text["en"])):
        ru, en = (ANCHOR.findall(text[lang][name]) for lang in LANGS)
        anchors[name] = set(ru)
        if ru != en:
            errors.append(f"docs/manual/{name}: разделы ru и en разные: {sorted(set(ru) ^ set(en)) or 'порядок'}")
    for lang in LANGS:
        known = strings(lang)
        for name, body in text[lang].items():
            for key in UI.findall(body):
                if key not in known:
                    errors.append(f"docs/manual/{name}.{lang}.md: в интерфейсе нет строки {key}")

    def ref(where: str, r: str) -> None:
        page, _, anchor = r.partition("#")
        if page not in anchors or anchor and anchor not in anchors[page]:
            errors.append(f"{where}: в мануале нет «{r}»")

    for r in requests():
        where = f"docs/requests.toml: «{r.get('ru', '?')[:50]}»"
        if r.get("status") not in ("open", "done") or not r.get("ru") or not r.get("en") or not r.get("page"):
            errors.append(f"{where}: нужны page, ru, en и status = \"open\" или \"done\"")
        else:
            ref(where, r["page"])
    log = changes()
    for version, line, refs in log:
        # метка обязательна у версии в работе и у последнего выпуска; старое — по желанию
        if refs is None and version in (NEXT, (ROOT / "VERSION").read_text(encoding="utf-8").strip()):
            errors.append(f"CHANGELOG.md: у «{line[:60]}…» нет метки <!-- страница#раздел --> (не для мануала — <!-- - -->)")
        for r in refs or []:
            ref(f"CHANGELOG.md, «{line[:40]}…»", r)
    for lang in LANGS:
        if text[lang].get("features", "").count(MISSING) != 1:
            errors.append(f"docs/manual/features.{lang}.md: нужна одна строка {MISSING}")
    return errors


def render(out: pathlib.Path) -> int:
    log = [c for c in changes() if c[0] != NEXT]
    reqs = requests()
    count = 0
    for lang in LANGS:
        ru = lang == "ru"
        known = strings(lang)
        for name, body in pages(lang).items():
            mine = [r[lang] for r in reqs if r["status"] == "done" and r["page"].split("#")[0] == name]
            if mine:
                word = "Запрос." if ru else "Request."
                note = "\n>\n".join(f"> **{word}** {t}" for t in mine)
                head, front, rest = body.split("---\n", 2)
                body = f"{head}---\n{front}---\n\n> [!NOTE]\n{note}\n\n{rest.lstrip()}"
            body = body.replace(MISSING, "\n".join(f"- {r[lang]}" for r in reqs if r["status"] == "open"))
            here = [(v, line, r.partition("#")[2]) for v, line, refs in log for r in refs or []
                    if r.split("#")[0] == name]
            if here:
                body = body.rstrip() + '\n\n<details class="page-changes">\n<summary>' + \
                    ("Что менялось" if ru else "What changed here") + "</summary>\n\n"
                if ru:
                    body += "\n".join(f"- **{v}** — {line}" + (f" [К разделу](#{a})" if a else "")
                                      for v, line, a in here)
                else:  # история изменений ведётся по-русски: здесь только номера выпусков
                    body += "Releases that changed this page: " + ", ".join(dict.fromkeys(v for v, _, _ in here)) + \
                        ". Details are in the [changelog](/docs/changelog/)."
                body += "\n\n</details>\n"
            quote = "«{}»" if ru else "“{}”"
            body = UI.sub(lambda m: quote.format(known[m.group(1)]), body)
            f = out / (f"features/_index.{lang}.md" if name == "features" else f"docs/{name}.{lang}.md")
            f.parent.mkdir(parents=True, exist_ok=True)
            f.write_text(body, encoding="utf-8")
            count += 1
    return count


def main() -> int:
    errors = check()
    for e in errors:
        print(e, file=sys.stderr)
    if errors:
        return 1
    if len(sys.argv) == 3 and sys.argv[1] == "--out":
        print(f"мануал: страниц {render(pathlib.Path(sys.argv[2]))}")
    else:
        print("мануал в порядке")
    return 0


if __name__ == "__main__":
    sys.exit(main())
