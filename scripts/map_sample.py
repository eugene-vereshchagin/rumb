"""Маленькая настоящая карта для проверок (Монако, ~2 МБ) и место на ней. Для ui-smoke.py и check-windows.py."""
import io
import os
import pathlib
import urllib.request
import zipfile

MAP_URL = "https://download.osmand.net/download?standard=yes&file=Monaco_europe_2.obf.zip"
MAP_AT = {"camera.lat": "43.7384", "camera.lon": "7.4246", "camera.zoom": "15.0"}


def fetch_map(folder: pathlib.Path) -> pathlib.Path:
    """Папка с картой: MAPS из окружения или [folder] (нет в ней карты — скачать)."""
    maps = pathlib.Path(os.environ.get("MAPS") or folder).absolute()
    if not list(maps.rglob("*.obf")):
        maps.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(urllib.request.Request(MAP_URL, headers={"User-Agent": "map-check"}), timeout=60) as r:
            zipfile.ZipFile(io.BytesIO(r.read())).extractall(maps)
    return maps
