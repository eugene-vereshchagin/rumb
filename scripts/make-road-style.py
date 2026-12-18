#!/usr/bin/env python3
"""Стиль «Трасса» (этап 7) → desktop/styles/road.render.xml.

Свой облегчённый стиль поверх стандартного OsmAnd (depends="default"): режим «авто» ядро
получает от приложения (appMode/baseAppMode=car), а здесь — правила, скрывающие мелкие места
(магазины, конторы, спорт, мелкие amenity…) на обзорных масштабах. Нужное в дороге остаётся:
АЗС и зарядки, туалеты и вода, стоянки, ночлег, виды и достопримечательности, вершины.
Правила дочернего стиля проверяются раньше родительских; disable="true" прячет объект,
а с масштаба выше порога действует стандартный стиль.

Источник списка значков — default.render.xml (third_party/osmand-styles, GPLv3).
Запуск: scripts/make-road-style.py
"""
import os
import xml.etree.ElementTree as ET

here = os.path.dirname(os.path.abspath(__file__))
src = os.path.join(here, '../third_party/osmand-styles/default.render.xml')
out = os.path.join(here, '../styles/road.render.xml')

# до какого масштаба включительно прятать
SMALL_MAXZOOM = 15   # мелочь: видна только вблизи (16+)
MEDIUM_MAXZOOM = 13  # еда, аптеки, банкоматы: с 14

SMALL_TAGS = {'shop', 'office', 'craft', 'sport', 'club', 'playground', 'healthcare', 'power', 'man_made',
              'barrier', 'traffic_calming', 'entrance', 'emergency', 'osmand_barrier', 'golf', 'geocache',
              'public_transport', 'military', 'building', 'aerialway'}
KEEP = {
    'shop': {'supermarket', 'car_repair', 'tyres'},
    'amenity': {'fuel', 'charging_station', 'toilets', 'drinking_water', 'water_point', 'parking', 'hospital', 'police',
                'shelter', 'ferry_terminal', 'compressed_air', 'car_wash'},
    'leisure': {'beach_resort', 'marina', 'slipway', 'resort', 'water_park', 'park', 'stadium', 'firepit', 'fishing'},
    'tourism': {'alpine_hut', 'aquarium', 'attraction', 'cabin', 'camp_pitch', 'camp_site', 'caravan_site', 'chalet',
                'guest_house', 'hostel', 'hotel', 'motel', 'museum', 'picnic_site', 'theme_park', 'viewpoint',
                'wilderness_hut', 'zoo', 'gallery'},
    'historic': {'archaeological_site', 'battlefield', 'castle', 'manor', 'monument', 'ruins', 'ship', 'aircraft',
                 'locomotive', 'tank', 'technical_monument', 'mine', 'wreck'},
}
MEDIUM = {
    'amenity': {'cafe', 'restaurant', 'fast_food', 'pharmacy', 'atm', 'bank', 'place_of_worship', 'food_court',
                'ice_cream', 'pub', 'bar', 'biergarten', 'marketplace', 'bus_station', 'car_rental'},
    'shop': {'supermarket'},
}
HIDE_TAGS_WITH_KEEP = {'amenity', 'leisure', 'tourism', 'historic'}

root = ET.parse(src).getroot()
pairs = set()


def walk(el, tag=None):
    t = el.get('tag', tag)
    v = el.get('value')
    if el.tag in ('case', 'switch') and t and v:
        pairs.add((t, v))
    for c in el:
        if c.tag in ('case', 'switch', 'group'):
            walk(c, t)


walk(root.find('point'))

rules = []
for t, v in sorted(pairs):
    if v in MEDIUM.get(t, ()):
        rules.append((t, v, MEDIUM_MAXZOOM))
    elif t in SMALL_TAGS and v not in KEEP.get(t, ()):
        rules.append((t, v, SMALL_MAXZOOM))
    elif t in HIDE_TAGS_WITH_KEEP and v not in KEEP.get(t, ()):
        rules.append((t, v, SMALL_MAXZOOM))


def cases(indent):
    return '\n'.join('%s<case tag="%s" value="%s" maxzoom="%d" disable="true"/>' % (indent, t, v, z) for t, v, z in rules)


xml = '''<?xml version="1.0" encoding="utf-8"?>
<!-- Стиль «Трасса» OsmAnd Desktop (GPLv3). Не править: scripts/make-road-style.py -->
<!-- Стандартный стиль OsmAnd без мелочи на обзорных масштабах: виднее дороги и подписи. -->
<renderingStyle name="road" depends="default" defaultColor="#ebe7e4" version="1">
\t<point>
\t\t<switch>
%s
\t\t</switch>
\t</point>
\t<text>
\t\t<switch>
%s
\t\t</switch>
\t</text>
</renderingStyle>
''' % (cases('\t\t\t'), cases('\t\t\t'))

os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, 'w', encoding='utf8') as f:
    f.write(xml)
print('правил:', len(rules), 'из', len(pairs), 'значков')
