#!/usr/bin/env python3
"""Рисует ли карту сборка для Windows: ядро без окна и само приложение, на маленькой настоящей карте.

  python scripts/check-windows.py <распакованная папка Rumb> <папка для снимков>

Видеокарты на сервере нет, а OpenGL самой Windows без неё — 1.1. MESA=<папка с libgallium_wgl.dll> — программная
(Mesa; в выпуск она не входит): на Windows ставится в систему как драйвер (нужны права администратора, только
для сервера проверок!), с RUN=wine на Linux — кладётся рядом с Java.
"""
import json
import os
import pathlib
import shutil
import subprocess
import sys
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from map_sample import MAP_AT, fetch_map

WAIT = float(os.environ.get("START_WAIT", "180"))


def install_mesa(mesa: pathlib.Path, app: pathlib.Path):
    if os.name != "nt":
        for dll in ("opengl32.dll", "libgallium_wgl.dll"):
            shutil.copy(mesa / dll, app / "runtime" / "bin")
        return
    # системная opengl32 берёт программный драйвер отсюда. Своя opengl32 рядом с Java не годится: Skia
    # загружает системную, и в одном процессе их оказывается две
    import winreg
    shutil.copy(mesa / "libgallium_wgl.dll", pathlib.Path(os.environ["SystemRoot"]) / "System32")
    with winreg.CreateKeyEx(winreg.HKEY_LOCAL_MACHINE, r"SOFTWARE\Microsoft\Windows NT\CurrentVersion\OpenGLDrivers\MSOGL", 0,
                            winreg.KEY_WRITE | winreg.KEY_WOW64_64KEY) as key:
        winreg.SetValueEx(key, "DLL", 0, winreg.REG_SZ, "libgallium_wgl.dll")
        for name, value in (("DriverVersion", 1), ("Flags", 1), ("Version", 2)):
            winreg.SetValueEx(key, name, 0, winreg.REG_DWORD, value)


def main() -> int:
    app, out = (pathlib.Path(a).absolute() for a in sys.argv[1:3])
    out.mkdir(parents=True, exist_ok=True)
    run = os.environ.get("RUN", "").split()
    if mesa := os.environ.get("MESA"):
        install_mesa(pathlib.Path(mesa), app)
    maps = fetch_map(out / "maps")
    java = [*run, str(app / "runtime" / "bin" / "java.exe"), "-Xmx2g", f"-Dcompose.application.resources.dir={app / 'resources'}"]
    classes = ["-cp", str(app / "lib") + "/*"]
    at = f"{MAP_AT['camera.lat']},{MAP_AT['camera.lon']},{MAP_AT['camera.zoom']}"
    env = os.environ | {"GALLIUM_DRIVER": "llvmpipe"}

    print("== ядро: карта в файл", flush=True)
    code = subprocess.run([*java, f"-Dosmand.mapsDir={maps}", f"-Dcheck.at={at}", "-Dcheck.waitSec=90", "-Dcheck.minColors=200", *classes,
                           "osmand.app.ThreadCheckKt", str(out / "map.png")], env=env, timeout=400).returncode
    if code:
        print(f"FAIL карта не нарисована (код {code})")
        return 1

    print("== приложение: окно и карта в нём", flush=True)
    dump, home = out / "ui.json", out / "profile"
    dump.unlink(missing_ok=True)
    shutil.rmtree(home, ignore_errors=True)
    env |= {v: str(home) for v in ("APPDATA", "LOCALAPPDATA", "XDG_CONFIG_HOME", "XDG_DATA_HOME", "XDG_CACHE_HOME", "XDG_STATE_HOME")}
    settings = home / "rumb" / "settings.properties"
    settings.parent.mkdir(parents=True)
    # приложение раскладывает карты по папкам — свою копию
    shutil.rmtree(out / "maps-app", ignore_errors=True)
    shutil.copytree(maps, out / "maps-app")
    settings.write_text("".join(f"{k}={v}\n" for k, v in {"mapsDir": (out / "maps-app").as_posix(), **MAP_AT}.items()))
    state = {}
    with open(out / "app.log", "w") as log:
        proc = subprocess.Popen([*java, f"-Drumb.uiDump={dump}", *classes, "osmand.app.MainKt"], env=env, stdout=log, stderr=subprocess.STDOUT)
        try:
            end = time.time() + WAIT
            while time.time() < end and proc.poll() is None and not state.get("settled"):
                time.sleep(1)
                try:
                    state = json.loads(dump.read_text(encoding="utf-8"))
                except (OSError, ValueError):
                    pass
        finally:
            if proc.poll() is None:
                proc.kill()
    ok = not state.get("error") and state.get("settled", 0) > 0 and any(n["click"] for n in state["nodes"])
    print(f"код выхода {proc.returncode}, кадров дорисовано {state.get('settled')}, ошибка {state.get('error')}, видно элементов {len(state.get('nodes', []))}")
    if not ok:
        print((out / "app.log").read_text(encoding="utf-8", errors="replace")[-4000:])
    print("OK   карта рисуется, окно работает" if ok else "FAIL приложение не дошло до карты")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
