#!/usr/bin/env python3
"""Проверка готового APK: классы, которые форк находит по имени, на месте и не переименованы R8.
В 0.3.1 правил не было: ядро синхронизации с JGit выпало из APK, и «Синхронизация» падала.
Запуск: check-apk.py <файл.apk>"""
import sys, zipfile

NEED = [
    "net/osmand/plus/rumb/RumbCore", "net/osmand/plus/rumb/RumbMarkAction", "net/osmand/plus/rumb/RumbFolders",
    "net/osmand/plus/rumb/RumbSyncActivity", "net/osmand/plus/rumb/RumbVisitsActivity",
    "osmand/model/store/DataStore", "org/eclipse/jgit/api/Git", "org/eclipse/jgit/internal/JGitText",
    "org/eclipse/jgit/transport/TransportHttp",
]
with zipfile.ZipFile(sys.argv[1]) as z:
    dex = [z.read(n) for n in z.namelist() if n.startswith("classes") and n.endswith(".dex")]
    names = set(z.namelist())
# строка дескриптора в dex: длина, «L…;», ноль
missing = [c for c in NEED if not any(f"L{c};\0".encode() in d for d in dex)]
if "org/eclipse/jgit/internal/JGitText.properties" not in names:
    missing.append("JGitText.properties")
if missing:
    sys.exit("В APK нет (или переименованы R8, см. OsmAnd/proguard-rules.pro):\n  " + "\n  ".join(missing))
print(f"APK: {len(NEED)} классов на месте")
