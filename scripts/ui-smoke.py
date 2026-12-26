#!/usr/bin/env python3
"""Проверка настоящего окна на виртуальном экране: запуск, карта, каждая страница меню, выход.

  xvfb-run -a -s "-screen 0 1400x900x24" dbus-run-session -- scripts/ui-smoke.py <папка> [команда запуска…]

Без команды запускает ./gradlew :app-desktop:run; с командой — готовое приложение (CI: /opt/rumb/bin/rumb).
Где какая кнопка, говорит само приложение (-Drumb.uiDump, UiDump.kt), поэтому здесь нет ни координат,
ни списка пунктов: новый пункт меню проверяется сам. Снимки и журнал — в <папка>; код 1 — что-то не так.
Настройки и данные — в <папка>/xdg, настоящие не трогаются; кэш настоящий (кэш шейдеров видеокарты:
без него каждый запуск — ~35 с). PART=2/3 — только вторая треть пунктов меню (части можно запускать
разом, каждую в своей папке и на своём экране: xvfb-run -n 201, -n 202…; вид и клавиши — в первой).
Карта — маленькая настоящая (Монако, ~2 МБ): MAPS=<папка с ней>, без MAPS скачивается в <папка>/maps. START_WAIT=<с> — сколько ждать окно и карту (по умолчанию 180).
Нужны xdotool, import (ImageMagick) и python3-pil.
"""
import json
import os
import pathlib
import re
import shlex
import shutil
import signal
import subprocess
import sys
import time

from PIL import Image

from map_sample import MAP_AT, fetch_map

ROOT = pathlib.Path(__file__).resolve().parent.parent
WAIT = float(os.environ.get("START_WAIT", "180"))
WIDTH, HEIGHT = 1280, 820
MIN_COLORS = 200   # на нарисованной карте цветов сотни и тысячи; пустая — один-два


class Failed(Exception):
    pass


def prepare(out: pathlib.Path):
    """Чистый профиль с одной картой, открытой на её месте."""
    shutil.rmtree(out / "xdg", ignore_errors=True)
    maps = fetch_map(out / "maps")
    # приложение раскладывает карты по папкам — чужую папку не трогаем
    shutil.copytree(maps, out / "xdg" / "maps")
    conf = out / "xdg" / "config" / "rumb" / "settings.properties"
    conf.parent.mkdir(parents=True)
    conf.write_text("".join(f"{k}={v}\n" for k, v in {"mapsDir": out / "xdg" / "maps", **MAP_AT}.items()))


def xdo(*args: object) -> str:
    return subprocess.run(["xdotool", *map(str, args)], capture_output=True, text=True).stdout.strip()


class App:
    def __init__(self, out: pathlib.Path, command: list[str]):
        self.out, self.dump = out, out / "ui.json"
        self.dump.unlink(missing_ok=True)
        env = os.environ | {"XDG_CONFIG_HOME": f"{out}/xdg/config", "XDG_DATA_HOME": f"{out}/xdg/data", "XDG_STATE_HOME": f"{out}/xdg/state"}
        env["JAVA_TOOL_OPTIONS"] = (env.get("JAVA_TOOL_OPTIONS", "") + f" -Drumb.uiDump={self.dump}").strip()
        self.log = open(out / "run.log", "w")
        self.proc = subprocess.Popen(command, cwd=ROOT, env=env, stdout=self.log, stderr=subprocess.STDOUT, start_new_session=True)
        self.window = None

    def state(self) -> dict | None:
        try:
            return json.loads(self.dump.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return None

    def wait(self, what: str, test, seconds: float = 10) -> dict:
        """Дождаться, пока состояние окна [test]; иначе — ошибка с тем, что на экране."""
        end = time.time() + seconds
        while time.time() < end:
            s = self.state()
            if s and test(s):
                return s
            if self.proc.poll() is not None:
                raise Failed(f"{what}: приложение завершилось с кодом {self.proc.returncode} (run.log)")
            time.sleep(0.1)
        s = self.state()
        raise Failed(f"{what}: не дождались за {seconds:.0f} с" + (f"; сейчас {brief(s)}" if s else "; окно ничего не сообщило"))

    def after(self, seconds: float = 0) -> dict:
        """Состояние заведомо позже этого мига."""
        time.sleep(seconds)
        n = (self.state() or {"seq": 0})["seq"]
        return self.wait("окно отвечает", lambda s: s["seq"] > n + 1)

    def key(self, name: str):
        xdo("key", name)

    def move(self, x: float, y: float):
        xdo("mousemove", "--window", self.window, round(x), round(y))

    def click(self, node: dict):
        self.move(node["x"] + node["w"] / 2, node["y"] + node["h"] / 2)
        time.sleep(0.1)
        xdo("click", 1)

    def find(self, title: str, scroll: bool = False, column: float = WIDTH) -> dict:
        """Нажимаемое с надписью [title]; со [scroll] — прокрутить левую колонку до него."""
        for turn in range(40 if scroll else 1):
            s = self.after(0.15 if turn else 0)
            hit = [n for n in s["nodes"] if n["click"] and title in n["text"] and n["x"] < column and n["h"] > 12]
            if hit:
                return hit[0]
            self.move(200, 500)
            xdo("click", 5)
        raise Failed(f"на экране нет «{title}»; {brief(self.state())}")

    def shot(self, name: str) -> Image.Image:
        path = self.out / f"{name}.png"
        subprocess.run(["import", "-window", "root", str(path)], check=True)
        return Image.open(path).convert("RGB")

    def map_colors(self, name: str) -> int:
        """Сколько цветов в середине правой половины окна — там карта, без колонки и кнопок."""
        img = self.shot(name).crop((WIDTH // 2, HEIGHT // 4, WIDTH - 200, HEIGHT * 3 // 4))
        return len(img.getcolors(maxcolors=1 << 24))

    def stop(self):
        """Не вышло само — остановить только своё (своя группа процессов и свой uiDump)."""
        for pid in ours(self.dump):
            os.kill(pid, signal.SIGKILL)
        if self.proc.poll() is None:
            os.killpg(self.proc.pid, signal.SIGTERM)
        self.log.close()


def ours(dump: pathlib.Path) -> list[int]:
    """Процессы приложения с нашим uiDump (Gradle запускает его из своего демона, поэтому не по родителю)."""
    mark, found = f"-Drumb.uiDump={dump}".encode(), []
    for p in pathlib.Path("/proc").glob("[0-9]*"):
        try:
            if mark in (p / "environ").read_bytes() and re.search(rb"osmand\.app\.MainKt|/bin/rumb", (p / "cmdline").read_bytes()):
                found.append(int(p.name))
        except OSError:
            pass
    return found


def brief(s: dict) -> str:
    return ", ".join(f"{k}={s[k]}" for k in ("page", "menu", "popups", "measure", "style", "dayNight", "error"))


def close_all(app: App):
    """Вернуться к одной карте."""
    for _ in range(8):
        s = app.after()
        if not s["page"] and not s["menu"] and not s["popups"] and not s["measure"]:
            return
        app.key("Escape")
        time.sleep(0.4)
    raise Failed(f"Esc не возвращает к карте; {brief(app.state())}")


def open_menu(app: App):
    if not app.after()["menu"]:
        app.key("F10")
    app.wait("меню открылось", lambda s: s["menu"])
    time.sleep(0.4)


def check_map(app: App):
    app.wait("карта дорисовалась", lambda s: s["settled"] > 0, WAIT)
    colors = 0
    end = time.time() + 30
    while colors < MIN_COLORS and time.time() < end:
        time.sleep(1)
        colors = app.map_colors("01-map")
    if colors < MIN_COLORS:
        raise Failed(f"карта не нарисована: цветов {colors}")
    print(f"     цветов на карте: {colors}")


def drag(app: App, button: int, dx: int, dy: int):
    app.move(WIDTH * 0.7, HEIGHT * 0.5)
    xdo("mousedown", button)
    for _ in range(25):
        xdo("mousemove_relative", "--", dx, dy)
        time.sleep(0.02)
    xdo("mouseup", button)


def check_mouse(app: App):
    a = app.after()
    drag(app, 1, -8, -4)
    app.wait("карта сдвинулась мышью", lambda s: abs(s["lon"] - a["lon"]) > 1e-6 and abs(s["lat"] - a["lat"]) > 1e-6)
    for _ in range(6):
        xdo("click", 4)
        time.sleep(0.1)
    app.wait("колесо приближает", lambda s: s["zoom"] > a["zoom"] + 0.5)
    drag(app, 3, 6, -4)
    app.wait("правая кнопка поворачивает и наклоняет", lambda s: abs(s["azimuth"] - a["azimuth"]) > 1 and abs(s["tilt"] - a["tilt"]) > 1)
    app.shot("02-rotated")


def check_entry(app: App, entry: dict, name: str):
    """Пункт меню: открывается, «←» (или Esc) возвращает в меню, «✕» закрывает."""
    open_menu(app)
    item = app.find(entry["title"], scroll=True)
    if not entry["page"]:
        app.click(item)
        app.wait("пункт сработал", lambda s: s["popups"] or s["measure"])
        time.sleep(0.4)
        app.shot(name)
        close_all(app)
        return
    app.click(item)
    app.wait("страница открылась", lambda s: s["page"] == entry["page"])
    time.sleep(0.8)
    app.shot(name)
    s = app.after()
    app.click(app.find(s["texts"]["shared_string_back"]))
    app.wait("«←» вернула в меню", lambda s: s["menu"] and not s["page"])
    time.sleep(0.4)
    app.click(app.find(entry["title"], scroll=True))
    app.wait("страница открылась снова", lambda s: s["page"] == entry["page"])
    app.key("Escape")
    app.wait("Esc — то же, что «←»", lambda s: s["menu"] and not s["page"])
    time.sleep(0.4)
    app.click(app.find(entry["title"], scroll=True))
    app.wait("страница открылась в третий раз", lambda s: s["page"] == entry["page"])
    time.sleep(0.4)
    app.click(app.find(s["texts"]["shared_string_close"]))
    app.wait("«✕» закрыл страницу", lambda s: not s["page"] and not s["menu"])


def check_look(app: App):
    """Другой стиль и ночь — и обратно; карта каждый раз перерисована."""
    first = app.after()
    open_menu(app)
    app.click(app.find(next(e["title"] for e in first["entries"] if e["page"] == "CONFIGURE_MAP"), scroll=True))
    app.wait("страница вида карты", lambda s: s["page"] == "CONFIGURE_MAP")
    other = next(i for i in first["styles"] if i != first["style"])
    for field, titles, value in (("style", "styles", other), ("dayNight", "dayNights", "NIGHT"),
                                 ("dayNight", "dayNights", first["dayNight"]), ("style", "styles", first["style"])):
        n = app.after()["settled"]
        app.click(app.find(first[titles][value], scroll=True))
        app.wait(f"{field} = {value}", lambda s: s[field] == value)
        app.wait("карта перерисована", lambda s: s["settled"] > n, 60)
        time.sleep(0.5)
        colors = app.map_colors(f"03-{field}-{value}".replace("/", "_"))
        if colors < 20:
            raise Failed(f"{field} = {value}: карта пустая, цветов {colors}")
        # следующая настройка может быть выше: вернуться к началу страницы
        app.move(200, 500)
        for _ in range(40):
            xdo("click", 4)
    close_all(app)


def check_keys(app: App):
    for key, field in (("ctrl+f", "SEARCH"), ("ctrl+comma", "SETTINGS"), ("ctrl+l", "LAYERS")):
        app.key(key)
        app.wait(f"{key} открывает", lambda s: s["page"] == field)
        app.key(key)
        app.wait(f"{key} закрывает", lambda s: not s["page"])
    app.key("F3")
    app.wait("F3 включает отладку", lambda s: s["debug"])
    app.key("F3")
    app.wait("F3 выключает отладку", lambda s: not s["debug"])


def check_quit(app: App):
    app.key("ctrl+q")
    end = time.time() + 15
    while ours(app.dump) and time.time() < end:
        time.sleep(0.3)
    if ours(app.dump):
        raise Failed("приложение не завершилось по Ctrl+Q за 15 с")
    crash = list((app.out / "xdg" / "state").rglob("crash.log"))
    if crash:
        raise Failed(f"необработанные ошибки: {crash[0]}")


def main() -> int:
    display = os.environ.get("DISPLAY", "")
    # только виртуальный экран: здесь жмут клавиши и мышь, на настоящем это ввод в чужие окна
    if not display or not re.search(rf"Xvfb .*{re.escape(display.split('.')[0])}( |$)", subprocess.run(["pgrep", "-a", "Xvfb"], capture_output=True, text=True).stdout, re.M):
        print(f"ОТКАЗ: DISPLAY={display} — не Xvfb. Запускать через xvfb-run (см. начало файла).")
        return 2
    out = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "build/ui-smoke").absolute()
    out.mkdir(parents=True, exist_ok=True)
    command = sys.argv[2:] or ["./gradlew", "-q", ":app-desktop:run", *shlex.split(os.environ.get("GRADLE_ARGS", ""))]
    prepare(out)
    part, parts = map(int, os.environ.get("PART", "1/1").split("/"))
    app, failed = App(out, command), []

    def step(name: str, block) -> bool:
        try:
            block()
            print(f"OK   {name}", flush=True)
            return True
        except Failed as e:
            print(f"FAIL {name}: {e}", flush=True)
            failed.append(name)
            app.shot(f"FAIL-{len(failed)}")
            return False

    def start():
        app.wait("окно открылось", lambda s: True, WAIT)
        end = time.time() + 10
        while not (found := xdo("search", "--onlyvisible", "--name", "^(Rumb|Румб)$").splitlines()):
            if time.time() > end:
                raise Failed("окна нет на экране")
            time.sleep(0.2)
        app.window = found[0]
        xdo("windowmove", app.window, 0, 0, "windowsize", app.window, WIDTH, HEIGHT)
        xdo("windowfocus", app.window)
        s = app.after(1)
        if s["error"]:
            raise Failed(f"ядро карты: {s['error']}")

    try:
        if step("запуск", start):
            step("карта нарисована", lambda: check_map(app))
            # в каждой части: первый щелчок ещё и даёт окну клавиатуру (оконного менеджера здесь нет)
            step("мышь: сдвиг, колесо, поворот", lambda: check_mouse(app))
            for i, entry in enumerate(app.after()["entries"]):
                if i % parts != part - 1:
                    continue
                step(f"меню: {entry['title']}", lambda: (close_all(app), check_entry(app, entry, f"menu-{i + 1:02}-{entry['id'].lower()}")))
            if part == 1:
                step("стиль и ночь", lambda: (close_all(app), check_look(app)))
                step("клавиши", lambda: (close_all(app), check_keys(app)))
            step("выход по Ctrl+Q", lambda: check_quit(app))
    finally:
        app.stop()
    print(f"ИТОГ: {'всё прошло' if not failed else 'не прошло: ' + '; '.join(failed)}. Снимки: {out}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
