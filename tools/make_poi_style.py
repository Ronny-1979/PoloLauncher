#!/usr/bin/env python3
"""Builds the larger, coloured POI symbols of the offline map.

Input : tools/sprite_original/ (Shortbread sprite with white SDF glyphs and the four original layers_full*.jsonl files).
Output: app/src/main/assets/offline_style/sprite*.{json,png} with extra "pb-<name>" category badges (coloured disc with
        the glyph) and "pbr-<brand>" brand badges (own drawing in the brand colour with a short name, no real logos),
        and rewritten POI layers (bigger, fully opaque, readable labels, fuel stations visible earlier, brand match).
Run   : python3 tools/make_poi_style.py   (needs Pillow, numpy; idempotent, always starts from tools/sprite_original)
"""
import json, os, re, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ORIG = os.path.join(ROOT, 'tools', 'sprite_original')
OUT = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'offline_style')
FONT = '/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'

COLORS = {
    'transport': '#1565c0', 'food': '#ef6c00', 'shop': '#2e7d32', 'health': '#c62828', 'money': '#00796b',
    'civic': '#6a1b9a', 'leisure': '#ad1457', 'lodging': '#5e35b1', 'default': '#546e7a',
}
KEYWORDS = [
    ('transport', ['fuel', 'bus', 'car_', 'parking', 'charging', 'bicycle', 'airport', 'airfield', 'rail', 'tram', 'ferry', 'taxi']),
    ('food', ['restaurant', 'cafe', 'fast_food', 'bar', 'pub', 'beer', 'pint', 'bakery', 'ice_cream', 'biergarten', 'butcher', 'greengrocer', 'alcohol', 'beverages', 'wine', 'food_court']),
    ('health', ['hospital', 'doctor', 'dentist', 'pill', 'pharmacy', 'defibrillator', 'optician', 'nursing', 'veterinary']),
    ('money', ['bank', 'atm']),
    ('civic', ['fire_station', 'police', 'town_hall', 'post', 'justice', 'community', 'library', 'college', 'school', 'kindergarten', 'embassy', 'prison', 'latin_cross', 'dharma', 'khanda', 'om', 'praying', 'place_of_worship', 'cemetery', 'toilets', 'drinking_water', 'emergency', 'hydrant']),
    ('lodging', ['lodging', 'hotel', 'chalet', 'campsite', 'caravan', 'picnic']),
    ('leisure', ['cinema', 'theatre', 'museum', 'art_', 'artwork', 'amusement', 'golf', 'pitch', 'ice_rink', 'swimming', 'playground', 'castle', 'monument', 'historic', 'observation', 'lighthouse', 'zoo', 'park', 'garden', 'fountain', 'nightclub', 'stadium', 'sports', 'outdoor', 'information', 'viewpoint', 'hunting', 'dog', 'bench']),
]

# fuel station brands: (needle, label, background, text colour)
FUEL = [('aral', 'ARAL', '#0063cb', '#ffffff'), ('shell', 'SHELL', '#fbce07', '#d3202b'), ('jet', 'JET', '#fbc300', '#d3202b'),
        ('hem', 'HEM', '#d4141c', '#ffffff'), ('total', 'TOTAL', '#e4002b', '#ffffff'), ('esso', 'ESSO', '#0a3d91', '#ffffff'),
        ('eni', 'ENI', '#f5c400', '#222222'), ('agip', 'AGIP', '#f5c400', '#222222'), ('star', 'STAR', '#e5002b', '#ffffff'),
        ('avia', 'AVIA', '#d71920', '#ffffff'), ('omv', 'OMV', '#00539f', '#ffffff'), ('bft', 'bft', '#00529b', '#ffffff'),
        ('tamoil', 'TAMOIL', '#d71920', '#ffffff'), ('markant', 'MARKANT', '#0066b3', '#ffffff'), ('marktkauf', 'MARKTKAUF', '#e30613', '#ffffff'),
        ('sb tank', 'SB', '#555555', '#ffffff'), ('classic', 'CLASSIC', '#00843d', '#ffffff'), ('orlen', 'ORLEN', '#e4002b', '#ffffff')]
# shops: (needle, label, bg, text, startswith_only)
SHOP = [('aldi', 'ALDI', '#00549f', '#ffffff', False), ('lidl', 'LIDL', '#0050aa', '#ffe600', False), ('edeka', 'EDEKA', '#fdd835', '#0d47a1', False),
        ('rewe', 'REWE', '#cc071e', '#ffffff', False), ('kaufland', 'KAUFLAND', '#e10915', '#ffffff', False), ('netto', 'NETTO', '#ffe500', '#d71920', False),
        ('penny', 'PENNY', '#cd1719', '#ffffff', False), ('norma', 'NORMA', '#e30613', '#ffffff', False), ('marktkauf', 'MARKTKAUF', '#e30613', '#ffffff', False),
        ('rossmann', 'ROSSMANN', '#c8102e', '#ffffff', False), ('dm', 'dm', '#009ee0', '#ffffff', True), ('müller', 'MÜLLER', '#f58220', '#ffffff', True),
        ('obi', 'OBI', '#f47b20', '#ffffff', True), ('hornbach', 'HORNBACH', '#f7941d', '#222222', False), ('bauhaus', 'BAUHAUS', '#e30613', '#ffffff', False),
        ('toom', 'toom', '#e30613', '#ffffff', True), ('ikea', 'IKEA', '#0058a3', '#ffda1a', False), ('mediamarkt', 'MEDIA', '#df0000', '#ffffff', False),
        ('media markt', 'MEDIA', '#df0000', '#ffffff', False), ('saturn', 'SATURN', '#ef7b10', '#ffffff', False), ('kik', 'KiK', '#e2001a', '#ffffff', True),
        ('tedi', 'TEDi', '#d71920', '#ffffff', True), ('action', 'ACTION', '#e30613', '#ffffff', True), ('deichmann', 'DEICHMANN', '#0a5b3b', '#ffffff', False),
        ('takko', 'TAKKO', '#e30613', '#ffffff', True), ('woolworth', 'WOOLW.', '#d71920', '#ffffff', False), ('apotheke', '+', '#c62828', '#ffffff', False)]
# other amenities (restaurants, banks, post)
AMEN = [('mcdonald', 'McD', '#ffc72c', '#da291c', False), ('burger king', 'BK', '#d62300', '#ffffff', False), ('kfc', 'KFC', '#e4002b', '#ffffff', True),
        ('subway', 'SUBWAY', '#009743', '#ffc600', False), ('starbucks', 'STARB.', '#00704a', '#ffffff', False), ('pizza hut', 'PIZZA HUT', '#ee3124', '#ffffff', False),
        ('domino', 'DOMINO\'S', '#006491', '#ffffff', False), ('sparkasse', 'SPK', '#ff0000', '#ffffff', False), ('volksbank', 'VR', '#0066b3', '#ffffff', False),
        ('raiffeisen', 'VR', '#0066b3', '#ffffff', False), ('commerzbank', 'COBA', '#ffd700', '#222222', False), ('deutsche bank', 'DB', '#0018a8', '#ffffff', False),
        ('postbank', 'POST', '#ffcc00', '#222222', False), ('dhl', 'DHL', '#ffcc00', '#d40511', False), ('deutsche post', 'POST', '#ffcc00', '#222222', False),
        ('hermes', 'HERMES', '#0099d6', '#ffffff', False), ('telekom', 'T', '#e20074', '#ffffff', False)]

def rgb(h): h = h.lstrip('#'); return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))

def category_color(name):
    n = name[5:]
    for cat, words in KEYWORDS:
        if any(w in n for w in words): return COLORS[cat]
    return COLORS['shop'] if n in SHOP_ICONS else COLORS['default']

SHOP_ICONS = {'bakery', 'books', 'clothes', 'do_it_yourself', 'florist', 'furniture', 'garden_center', 'gift', 'greengrocer', 'hardware', 'laundry', 'marketplace', 'newsagent', 'newspaper', 'optician', 'beauty', 'dry_cleaning', 'butcher'}

def glyph_mask(arr, x, y, w, h):
    a = arr[y:y + h, x:x + w, 1].astype(float)
    return np.clip((a - 191.0) / 22.0 + 0.5, 0.0, 1.0)

def badge(mask2x, color):
    S = 4; D = 88 * S
    im = Image.new('RGBA', (D, D), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.ellipse([0, 0, D - 1, D - 1], fill=(255, 255, 255, 255))
    d.ellipse([5 * S, 5 * S, D - 1 - 5 * S, D - 1 - 5 * S], fill=rgb(color) + (255,))
    big = im.resize((88, 88), Image.LANCZOS)
    g = Image.fromarray((mask2x * 255).astype('uint8'), 'L').resize((50, 50), Image.LANCZOS)
    white = Image.new('RGBA', (50, 50), (255, 255, 255, 255)); white.putalpha(g)
    big.alpha_composite(white, (19, 19))
    return big

def pill(label, bg, fg):
    font = ImageFont.truetype(FONT, 30 if len(label) <= 6 else 24)
    tw = int(font.getlength(label))
    w = max(88, tw + 36); h = 64; S = 4
    im = Image.new('RGBA', (w * S, h * S), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.rounded_rectangle([0, 0, w * S - 1, h * S - 1], radius=18 * S, fill=(255, 255, 255, 255))
    d.rounded_rectangle([4 * S, 4 * S, w * S - 1 - 4 * S, h * S - 1 - 4 * S], radius=14 * S, fill=rgb(bg) + (255,))
    out = im.resize((w, h), Image.LANCZOS)
    t = Image.new('RGBA', (w, h), (0, 0, 0, 0)); td = ImageDraw.Draw(t)
    bbox = td.textbbox((0, 0), label, font=font)
    td.text(((w - (bbox[2] - bbox[0])) / 2 - bbox[0], (h - (bbox[3] - bbox[1])) / 2 - bbox[1]), label, font=font, fill=rgb(fg) + (255,))
    out.alpha_composite(t)
    return out

def slug(s): return re.sub(r'[^a-z0-9]+', '_', s.lower()).strip('_')

def pack(sheet, items, ratio):
    """items: list of (name, RGBA 2x image). Adds below the existing sheet; returns new sheet and json entries."""
    W = sheet.width; pad = 2
    x = y = 0; row = 0; placed = []
    base = sheet.height
    for name, im in items:
        im = im if ratio == 2 else im.resize((im.width // 2, im.height // 2), Image.LANCZOS)
        if x + im.width + pad > W: x = 0; y += row + pad; row = 0
        placed.append((name, im, x, base + y)); x += im.width + pad; row = max(row, im.height)
    new = Image.new('RGBA', (W, base + y + row + pad), (0, 0, 0, 0)); new.alpha_composite(sheet, (0, 0))
    entries = {}
    for name, im, px, py in placed:
        new.alpha_composite(im, (px, py))
        entries[name] = {'width': im.width, 'height': im.height, 'x': px, 'y': py, 'pixelRatio': ratio}
    return new, entries

def walk_icons(node, out):
    if isinstance(node, str):
        if node.startswith('icon-'): out.add(node)
        elif node.startswith('pb-'): out.add('icon-' + node[3:])   # already converted (re-run)
    elif isinstance(node, list):
        for v in node: walk_icons(v, out)

def swap_prefix(node):
    if isinstance(node, str): return 'pb-' + node[5:] if node.startswith('icon-') else node
    if isinstance(node, list): return [swap_prefix(v) for v in node]
    return node

def lower_name():
    return ['downcase', ['to-string', ['coalesce', ['get', 'name_de'], ['get', 'name'], '']]]

def brand_cases(table, prefix):
    out = []
    for row in table:
        needle, startswith = row[0], (row[4] if len(row) > 4 else False)
        cond = ['==', ['index-of', needle, lower_name()], 0] if startswith else ['>=', ['index-of', needle, lower_name()], 0]
        out += [cond, prefix + slug(row[0])]
    return out

def brand_any(table):
    conds = brand_cases(table, 'x')[0::2]
    return ['any'] + conds

def name_label(table):
    # brand badges already carry the name: no second label under them
    return ['case', brand_any(table), '', ['coalesce', ['get', 'name_de'], ['get', 'name'], '']]

def main():
    layer_files = ['layers_full.jsonl', 'layers_full_dark.jsonl', 'layers_full_3d.jsonl', 'layers_full_3d_dark.jsonl']
    # 1. icons used by the POI layers
    used = set()
    parsed = {}
    for fn in layer_files:
        rows = [json.loads(l.strip().rstrip(',')) for l in open(os.path.join(ORIG, fn), encoding='utf-8') if l.strip()]
        parsed[fn] = rows
        for d in rows:
            if ':poi-' in d['id'] and 'icon-image' in d.get('layout', {}): walk_icons(d['layout']['icon-image'], used)
    # 2. sprite sheets
    brands = [(r[0], r[1], r[2], r[3]) for r in FUEL + SHOP + AMEN]
    uniq = {}
    for r in brands: uniq.setdefault(slug(r[0]), r)
    for ratio, suffix in ((1, ''), (2, '@2x')):
        meta = json.load(open(os.path.join(ORIG, f'sprite{suffix}.json')))
        sheet = Image.open(os.path.join(ORIG, f'sprite{suffix}.png')).convert('LA')
        arr = np.array(sheet)
        items = []
        for name in sorted(used):
            m = meta[name]
            mask = glyph_mask(arr, m['x'], m['y'], m['width'], m['height'])
            if ratio == 1:  # 1x sheet glyphs are 32px: upscale to 64 so both sheets are built from the same badge drawing
                mask = np.array(Image.fromarray((mask * 255).astype('uint8')).resize((64, 64), Image.LANCZOS)) / 255.0
            items.append(('pb-' + name[5:], badge(mask, category_color(name))))
        for key, (needle, label, bg, fg) in sorted(uniq.items()): items.append(('pbr-' + key, pill(label, bg, fg)))
        new_sheet, entries = pack(sheet.convert('RGBA'), items, ratio)
        meta.update(entries)
        new_sheet.save(os.path.join(OUT, f'sprite{suffix}.png'), optimize=True)
        json.dump(meta, open(os.path.join(OUT, f'sprite{suffix}.json'), 'w'), separators=(',', ':'))
    # 3. layers
    for fn in layer_files:
        dark = '_dark' in fn
        out_rows = []
        for d in parsed[fn]:
            if ':poi-' not in d['id'] or 'pb-' in json.dumps(d.get('layout', {})):
                out_rows.append(d); continue
            kind = d['id'].split(':poi-')[1]
            lay = d['layout']
            icon = swap_prefix(lay['icon-image'])
            if kind == 'amenity':
                icon = ['case'] + brand_cases(AMEN, 'pbr-') + [icon]
                lay['text-field'] = name_label(AMEN)
                d['filter'] = ['all', ['to-boolean', ['get', 'amenity']], ['!=', ['get', 'amenity'], 'fuel']]
            elif kind == 'shop':
                icon = ['case'] + brand_cases(SHOP, 'pbr-') + [icon]
                lay['text-field'] = name_label(SHOP)
            lay['icon-image'] = icon
            d['minzoom'] = 14
            lay['icon-size'] = ['interpolate', ['linear'], ['zoom'], 14, 0.4, 16, 0.5, 18, 0.62, 20, 0.8]
            lay['icon-padding'] = 3
            lay['icon-optional'] = True
            lay['text-optional'] = True
            lay['text-size'] = ['interpolate', ['linear'], ['zoom'], 15.5, 0, 16, 12, 18, 14, 21, 17]
            lay['text-offset'] = [0, 1.5]
            lay['text-max-width'] = 8
            d['paint'] = {
                'icon-opacity': ['interpolate', ['linear'], ['zoom'], 13.8, 0, 14.3, 1],
                'text-opacity': 1,
                'text-color': '#ffffff' if dark else '#1f1f1f',
                'text-halo-color': '#000000' if dark else '#ffffff',
                'text-halo-width': 1.6, 'text-halo-blur': 0.3,
            }
            out_rows.append(d)
            if kind == 'amenity':
                fuel = json.loads(json.dumps(d))
                fuel['id'] = d['id'].replace('poi-amenity', 'poi-fuel')
                fuel['filter'] = ['==', ['get', 'amenity'], 'fuel']
                fuel['minzoom'] = 12.5
                fuel['layout']['icon-image'] = ['case'] + brand_cases(FUEL, 'pbr-') + ['pb-fuel_pump']
                fuel['layout']['icon-size'] = ['interpolate', ['linear'], ['zoom'], 12.5, 0.4, 14, 0.5, 16, 0.55, 18, 0.65, 20, 0.85]
                fuel['layout']['symbol-sort-key'] = 0
                fuel['layout']['text-field'] = name_label(FUEL)
                fuel['paint']['icon-opacity'] = ['interpolate', ['linear'], ['zoom'], 12.5, 0, 13, 1]
                out_rows.append(fuel)
        with open(os.path.join(OUT, fn), 'w', encoding='utf-8') as f:
            f.write(''.join(json.dumps(r, ensure_ascii=False, separators=(',', ':')) + '\n' for r in out_rows))
    print('icons', len(used), 'brands', len(uniq))

if __name__ == '__main__': main()
