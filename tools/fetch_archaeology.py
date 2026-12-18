"""Build archaeology.csv, the archaeological sites read by the tile server (roadmap 11.7).

Usage: python -I tools/fetch_archaeology.py <data folder> [--keep]

Joins two sources. First the Mérimée base of the French Ministry of Culture (buildings protected as historic monuments,
« Immeubles protégés au titre des Monuments Historiques », open licence, about 100 MB, published on
data.gouv.fr) into <data folder>/downloads/merimee/, keeps the archaeological sites (domain « site
archéologique », megaliths, oppida, decorated caves, and the ancient theatres, villas or camps dated to
Prehistory or Antiquity), and writes their position in Lambert 93 (metres, rounded) with their period:

    0  Prehistory and Protohistory (megaliths, decorated caves, oppida, Iron Age)
    1  Antiquity (Gallo-Roman villas, temples, theatres, towns)
    2  other or undated (medieval sites, sites without a period)

Then the « Vestige archéologique » zones of the BD TOPO layer zone_d_activite_ou_d_interet (oppida, Roman
camps, bridges and theatres, feudal mottes, and many without detail), about 2,200, asked to the WFS of the
IGN Géoplateforme (no need to download the whole BD TOPO), each at the middle of its outline. Mérimée has the
megaliths and the periods, the BD TOPO the oppida and many remains Mérimée lacks: a BD TOPO zone within
DUPLICATE metres of a Mérimée site is left out.

The plugin buries suspicious gravel and sand there, with the vanilla archaeology loot that suits the period.
Deletes the download afterwards, unless --keep. Needs nothing but Python 3.
"""
import csv
import math
import pathlib
import re
import sys
import json
import urllib.parse
import urllib.request

WFS = 'https://data.geopf.fr/wfs/ows'
PAGE = 1000
DUPLICATE = 300
SOURCE = 'https://ministere-culture.s3.sbg.io.cloud.ovh.net/POP/merimee.csv'

# Always archaeological, whatever the period field says
SITES = {'dolmen', 'menhir', 'allée couverte', 'tumulus', 'cromlech', 'alignement', 'polissoir', 'mégalithe', 'oppidum',
         'grotte ornée', 'roche ornée', 'abri sous roche', 'palafitte', 'villa antique', 'temple antique', 'nécropole'}
# Archaeological only when dated to Prehistory or Antiquity (otherwise modern theatres, medieval town walls…)
DATED = {'théâtre', 'amphithéâtre', 'villa', 'camp', 'enceinte', 'grotte', 'agglomération', 'civitas', 'abri', 'sanctuaire'}
PREHISTORIC_SITES = {'dolmen', 'menhir', 'allée couverte', 'tumulus', 'cromlech', 'alignement', 'polissoir', 'mégalithe',
                     'grotte ornée', 'roche ornée', 'abri sous roche', 'palafitte', 'oppidum'}
ANTIQUE_SITES = {'villa antique', 'temple antique', 'civitas', 'théâtre', 'amphithéâtre', 'agglomération'}

PREHISTORIC = re.compile(r'préhistoire|protohistoire|olithique|âge du|age du', re.I)
ANTIQUE = re.compile(r'antiquité|gallo-romain', re.I)


def lambert93(lat, lon):
    """WGS 84 degrees to Lambert 93 metres (x, y), IGN formulas, GRS 80 ellipsoid."""
    e = 0.0818191910428158
    n = 0.7256077650532670
    c = 11754255.426096
    phi = math.radians(lat)
    latitude = math.atanh(math.sin(phi)) - e * math.atanh(e * math.sin(phi))
    r = c * math.exp(-n * latitude)
    gamma = n * math.radians(lon - 3)
    return 700000 + r * math.sin(gamma), 12655612.049876 - r * math.cos(gamma)


def period(denominations, dating):
    if PREHISTORIC.search(dating) or denominations & PREHISTORIC_SITES:
        return 0
    if ANTIQUE.search(dating) or denominations & ANTIQUE_SITES:
        return 1
    return 2


def bdtopo_period(detail):
    """Period of a BD TOPO remain from its detailed nature: Roman 1, oppidum 0, feudal motte or none 2."""
    detail = (detail or '').lower()
    if 'romain' in detail:
        return 1
    if 'oppidum' in detail:
        return 0
    return 2


def bdtopo():
    """The « Vestige archéologique » zones of the BD TOPO: (x, y, period) at the middle of each outline."""
    remains = []
    start = 0
    while True:
        query = urllib.parse.urlencode({
            'SERVICE': 'WFS', 'VERSION': '2.0.0', 'REQUEST': 'GetFeature',
            'TYPENAMES': 'BDTOPO_V3:zone_d_activite_ou_d_interet',
            'CQL_FILTER': "nature='Vestige archéologique'",
            'PROPERTYNAME': 'nature_detaillee,geometrie', 'SRSNAME': 'EPSG:2154',
            'SORTBY': 'cleabs', 'COUNT': PAGE, 'STARTINDEX': start, 'OUTPUTFORMAT': 'application/json'})
        with urllib.request.urlopen(WFS + '?' + query, timeout=300) as response:
            features = json.load(response)['features']
        for feature in features:
            geometry = feature['geometry'] or {}
            polygons = geometry.get('coordinates') or []
            if geometry.get('type') == 'Polygon':
                polygons = [polygons]
            points = [point for polygon in polygons for point in polygon[0]]
            if not points:
                continue
            x = (min(p[0] for p in points) + max(p[0] for p in points)) / 2
            y = (min(p[1] for p in points) + max(p[1] for p in points)) / 2
            if 0 < x < 1_300_000 and 6_000_000 < y < 7_200_000:  # metropolitan France: the layer has the overseas too
                remains.append((round(x), round(y), bdtopo_period(feature['properties'].get('nature_detaillee'))))
        if len(features) < PAGE:
            return remains
        start += PAGE


def main():
    args = sys.argv[1:]
    if not args or args[0].startswith('--'):
        raise SystemExit(__doc__)
    data = pathlib.Path(args[0])
    folder = data / 'downloads' / 'merimee'
    folder.mkdir(parents=True, exist_ok=True)
    source = folder / 'merimee.csv'
    if not source.exists():
        print('Downloading ' + SOURCE, flush=True)
        partial = folder / 'merimee.csv.part'
        urllib.request.urlretrieve(SOURCE, partial)
        partial.replace(source)

    csv.field_size_limit(1 << 30)
    sites = []
    with open(source, encoding='utf-8', newline='') as file:
        for row in csv.DictReader(file, delimiter='|'):
            denominations = {d.strip().lower() for d in (row.get('Denomination_de_l_edifice') or '').split(';')} - {''}
            dating = row.get('Siecle_de_la_campagne_principale_de_construction') or ''
            archaeological = ('archéolog' in (row.get('Domaine') or '').lower() or denominations & SITES
                              or (denominations & DATED and (PREHISTORIC.search(dating) or ANTIQUE.search(dating))))
            position = (row.get('coordonnees_au_format_WGS84') or '').split(',')
            if not archaeological or len(position) != 2:
                continue
            try:
                lat, lon = float(position[0]), float(position[1])
            except ValueError:
                continue
            if not (41 <= lat <= 51.5 and -5.5 <= lon <= 10):  # metropolitan France
                continue
            x, y = lambert93(lat, lon)
            sites.append((round(x), round(y), period(denominations, dating)))

    merimee = len(set(sites))
    grid = {}
    for x, y, _ in sites:
        grid.setdefault((x // DUPLICATE, y // DUPLICATE), []).append((x, y))
    print('Asking the BD TOPO remains to ' + WFS, flush=True)
    remains = [(x, y, p) for x, y, p in bdtopo()
               if not any(math.hypot(x - a, y - b) < DUPLICATE
                          for i in (-1, 0, 1) for j in (-1, 0, 1)
                          for a, b in grid.get((x // DUPLICATE + i, y // DUPLICATE + j), []))]
    sites = sorted(set(sites) | set(remains))
    print(f'Mérimée {merimee} sites, BD TOPO {len(remains)} more remains', flush=True)
    target = data / 'archaeology.csv'
    with open(target, 'w', encoding='utf-8', newline='') as file:
        writer = csv.writer(file)
        writer.writerow(['x', 'y', 'period'])
        writer.writerows(sites)
    counts = [sum(1 for s in sites if s[2] == p) for p in range(3)]
    print(f'{len(sites)} sites written to {target} (prehistoric {counts[0]}, antique {counts[1]}, other {counts[2]})', flush=True)

    if '--keep' not in args:
        source.unlink()
        folder.rmdir()


if __name__ == '__main__':
    main()
