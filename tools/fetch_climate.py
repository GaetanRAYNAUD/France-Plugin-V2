"""Build climate_stations.csv, the station climate normals read by the tile server (roadmap 1.4).

Usage: python -I tools/fetch_climate.py <data folder> [--territory REU]

Downloads the Météo-France climate sheets ("fiches climatologiques", 1991-2020 normals, open licence,
https://www.data.gouv.fr/datasets/fiches-climatologiques), about 1,600 files of 6 KB, and keeps the
metropolitan stations that have a mean temperature. Each row: station number, Lambert 93 X and Y,
altitude (m), annual mean temperature (°C), annual precipitation (mm, empty when not measured).

--territory SPM, ANT, GUF, MYT or REU: the stations of an overseas territory (tools/territories.py), in its own
projection, written into <data folder>/<code>/; the stations without a rainfall are left out there.

Needs nothing but Python 3. Rerun it to refresh the normals; the biome tiles then need clearing.
"""
import concurrent.futures
import importlib.util
import json
import math
import pathlib
import re
import sys
import urllib.request

ROOT = 'https://meteofrance.s3.sbg.io.cloud.ovh.net/data/synchro_ftp/REF_STATION/'
LIST = ROOT + 'liste_fiches_clim.geojson'

# Metropolitan France, Corsica included (degrees)
LON_MIN, LON_MAX, LAT_MIN, LAT_MAX = -5.5, 10.0, 41.0, 51.5


def lambert93(lat, lon):
    """WGS 84 degrees to Lambert 93 metres (IGN formulas, GRS 80 ellipsoid)."""
    e = 0.0818191910428158
    n = 0.7256077650532670
    c = 11754255.426096
    phi = math.radians(lat)
    latitude = math.log(math.tan(math.pi / 4 + phi / 2) * ((1 - e * math.sin(phi)) / (1 + e * math.sin(phi))) ** (e / 2))
    r = c * math.exp(-n * latitude)
    gamma = n * (math.radians(lon) - math.radians(3))
    return 700000 + r * math.sin(gamma), 12655612.049876 - r * math.cos(gamma)


def tool(name):
    """Another module of this folder: with python -I the folder is not on the path."""
    spec = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).resolve().parent / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def fetch(url):
    with urllib.request.urlopen(url, timeout=60) as response:
        return response.read()


def annual(lines, title):
    """Last column (Année) of the line following the block whose title starts with `title`."""
    for i, line in enumerate(lines):
        if line.startswith(title):
            for following in lines[i + 1:i + 4]:
                cells = [cell.strip() for cell in following.split(';')]
                if len(cells) >= 14 and cells[0] == '':
                    try:
                        return float(cells[13])
                    except ValueError:
                        return None
    return None


def station(feature, territories=None, code=None):
    number = feature['properties']['num']
    lon, lat = feature['geometry']['coordinates'][:2]
    if code:
        if abs(lon - territories.OVERSEAS[code]['meridian']) > 10:
            return None
        x, y = territories.utm(code, lat, lon)
        if not territories.inside(code, x, y):
            return None
    elif LON_MIN <= lon <= LON_MAX and LAT_MIN <= lat <= LAT_MAX:
        x, y = lambert93(lat, lon)
    else:
        return None
    try:
        text = fetch(ROOT + 'FICHECLIM_' + number + '.data').decode('utf-8', errors='replace')
    except Exception as error:  # a missing sheet is reported and skipped
        print('skipped', number, error, file=sys.stderr)
        return None
    lines = text.splitlines()
    altitude = re.search(r'alt\s*:\s*(-?\d+)\s*m', text)
    temperature = annual(lines, 'Température moyenne (Moyenne')
    if altitude is None or temperature is None:
        return None
    precipitation = annual(lines, 'Précipitations : Hauteur moyenne mensuelle')
    if code and precipitation is None:
        return None
    return number, round(x), round(y), int(altitude.group(1)), temperature, precipitation


def main():
    if len(sys.argv) < 2 or sys.argv[1].startswith('--'):
        sys.exit(__doc__)
    territories = tool('territories')
    code = territories.territory(sys.argv[2:])
    target = territories.folder(sys.argv[1], code) / 'climate_stations.csv'
    features = json.loads(fetch(LIST))['features']
    with concurrent.futures.ThreadPoolExecutor(8) as executor:
        rows = [row for row in executor.map(lambda feature: station(feature, territories, code), features) if row is not None]
    rows.sort()
    with open(target, 'w', encoding='utf-8', newline='\n') as file:
        file.write('station;x;y;altitude;temperature;precipitation\n')
        for number, x, y, altitude, temperature, precipitation in rows:
            file.write(f'{number};{x};{y};{altitude};{temperature};{"" if precipitation is None else precipitation}\n')
    print(len(rows), 'stations written to', target)


if __name__ == '__main__':
    main()
