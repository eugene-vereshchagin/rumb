#!/usr/bin/env python3
"""Переводы OsmAnd → app-desktop/src/main/resources/i18n/osmand/<язык>.properties.

Берёт только ключи из scripts/osmand-keys.txt. Источник — клон OsmAnd (GPLv3) рядом с desktop/.
Запуск: scripts/import-osmand-strings.py [путь к OsmAnd/OsmAnd/res]
"""
import fnmatch, os, re, sys
import xml.etree.ElementTree as ET

here = os.path.dirname(os.path.abspath(__file__))
res = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, '../../OsmAnd/OsmAnd/res')
out = os.path.join(here, '../app-desktop/src/main/resources/i18n/osmand')
patterns = [l.strip() for l in open(os.path.join(here, 'osmand-keys.txt'), encoding='utf8')
            if l.strip() and not l.startswith('#')]

def wanted(key):
    return any(fnmatch.fnmatchcase(key, p) for p in patterns)

def tag_of(folder):
    """values-ru → ru, values-pt-rBR → pt-BR, values-b+sr+Latn → sr-Latn, values → en."""
    if folder == 'values':
        return 'en'
    q = folder[len('values-'):]
    if q.startswith('b+'):
        return '-'.join(q[2:].split('+'))
    m = re.fullmatch(r'([a-z]{2,3})(?:-r([A-Z]{2}))?', q)
    if not m:
        return None
    return m.group(1) + ('-' + m.group(2) if m.group(2) else '')

def unescape(s):
    s = s.strip()
    if len(s) >= 2 and s[0] == '"' and s[-1] == '"':
        s = s[1:-1]
    return re.sub(r'\\(.)', lambda m: {'n': '\n', 't': '\t'}.get(m.group(1), m.group(1)), s)

def prop_escape(s):
    s = s.replace('\\', '\\\\').replace('\n', '\\n').replace('\t', '\\t')
    return '\\' + s if s.startswith(' ') else s

os.makedirs(out, exist_ok=True)
for name in os.listdir(out):
    if name.endswith('.properties') or name == 'index.txt':
        os.remove(os.path.join(out, name))
total = 0
index = []
for folder in sorted(os.listdir(res)):
    path = os.path.join(res, folder, 'strings.xml')
    tag = tag_of(folder) if folder.startswith('values') else None
    if not tag or not os.path.isfile(path):
        continue
    strings = {}
    for el in ET.parse(path).getroot().iter('string'):
        key = el.get('name')
        if key and wanted(key):
            strings[key] = unescape(''.join(el.itertext()))
    if not strings:
        continue
    with open(os.path.join(out, tag + '.properties'), 'w', encoding='utf8') as f:
        f.write('# Из OsmAnd (GPLv3): %s/strings.xml. Не править — scripts/import-osmand-strings.py\n' % folder)
        for key in sorted(strings):
            f.write('%s=%s\n' % (key, prop_escape(strings[key])))
    total += 1
    index.append((tag, len(strings)))
with open(os.path.join(out, 'index.txt'), 'w', encoding='utf8') as f:
    f.write('# язык число_строк — для списка языков интерфейса\n')
    for tag, n in sorted(index):
        f.write('%s %d\n' % (tag, n))
# языки подписей на карте — тот же список, что в «Настройке карты» OsmAnd
java = open(os.path.join(os.path.dirname(os.path.abspath(res)), 'src/net/osmand/plus/configmap/ConfigureMapUtils.java'), encoding='utf8').read()
langs = [c for c in re.findall(r'"([^"]*)"', re.search(r'MAP_LANGUAGES_IDS = \{(.*?)\}', java, re.S).group(1)) if c]
with open(os.path.join(out, 'map-languages.txt'), 'w', encoding='utf8') as f:
    f.write('# Из OsmAnd (GPLv3): ConfigureMapUtils.MAP_LANGUAGES_IDS. Не править — scripts/import-osmand-strings.py\n' + '\n'.join(langs) + '\n')
print('языков:', total, '; языков карты:', len(langs))
