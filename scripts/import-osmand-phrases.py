#!/usr/bin/env python3
"""Названия типов мест OsmAnd (phrases.xml, ключи poi_*) → app-desktop/src/main/resources/i18n/phrases/<язык>.txt.gz.

Нужны поиску по карте: «кафе» находит категорию, у найденного места подписан тип.
Формат: строки «ключ<TAB>значение», значение как в OsmAnd («Кафе;кофейня;…» — синонимы через «;»).
Источник — клон OsmAnd (GPLv3). Запуск: scripts/import-osmand-phrases.py [путь к OsmAnd/OsmAnd/res]
"""
import gzip, os, sys
import xml.etree.ElementTree as ET

here = os.path.dirname(os.path.abspath(__file__))
res = sys.argv[1] if len(sys.argv) > 1 else os.path.join(here, '../../OsmAnd/OsmAnd/res')
out = os.path.join(here, '../app-desktop/src/main/resources/i18n/phrases')
import re

def tag_of(folder):
    if folder == 'values':
        return 'en'
    q = folder[len('values-'):]
    if q.startswith('b+'):
        return '-'.join(q[2:].split('+'))
    m = re.fullmatch(r'([a-z]{2,3})(?:-r([A-Z]{2}))?', q)
    return m.group(1) + ('-' + m.group(2) if m.group(2) else '') if m else None

def unescape(s):
    s = s.strip()
    if len(s) >= 2 and s[0] == '"' and s[-1] == '"':
        s = s[1:-1]
    return re.sub(r'\\(.)', lambda m: {'n': ' ', 't': ' '}.get(m.group(1), m.group(1)), s)

os.makedirs(out, exist_ok=True)
for name in os.listdir(out):
    if name.endswith('.txt.gz'):
        os.remove(os.path.join(out, name))
n = 0
for folder in sorted(os.listdir(res)):
    path = os.path.join(res, folder, 'phrases.xml')
    tag = tag_of(folder) if folder.startswith('values') else None
    if not tag or not os.path.isfile(path):
        continue
    lines = []
    for el in ET.parse(path).getroot().iter('string'):
        key = el.get('name')
        if key and key.startswith('poi_'):
            v = unescape(''.join(el.itertext())).replace('\t', ' ').replace('\n', ' ')
            if v:
                lines.append(key + '\t' + v)
    if not lines:
        continue
    with gzip.open(os.path.join(out, tag + '.txt.gz'), 'wt', encoding='utf8', compresslevel=9) as f:
        f.write('\n'.join(lines) + '\n')
    n += 1
print('языков:', n)
