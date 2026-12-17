"""Build deposits.csv, the mineral deposits read by the tile server (roadmap 4.2).

Usage: python -I tools/fetch_deposits.py <data folder>

Downloads the deposits of the BRGM « Gisements France » database from the BRGM WFS
(geoservices.brgm.fr/geologie, layer GITES_PT): one point per deposit and substance, with the
substance code (Fe, Cu, Au, Coal, Pb, Zn...) and its size class (taille 0 small to 3 very large).
The service returns at most 1,000 features per request: France is queried in boxes, split again
while a box hits that limit, and points are deduplicated by gid.

Writes a CSV with x and y in Lambert 93 (metres, rounded), substance, taille and name, every
substance kept: the tile server decides which ones have a Minecraft ore.

Needs nothing but Python 3. Rerun it to refresh; the geology tiles then need a new version.
"""
import csv
import math
import pathlib
import sys
import urllib.request
import xml.etree.ElementTree as ElementTree

URL = ('http://geoservices.brgm.fr/geologie?SERVICE=WFS&VERSION=1.0.0&REQUEST=GetFeature'
       '&TYPENAME=GITES_PT&BBOX={},{},{},{}')
LIMIT = 1000
NS = {'gml': 'http://www.opengis.net/gml', 'ms': 'http://mapserver.gis.umn.edu/mapserver'}

# Metropolitan France, Corsica included (degrees)
LAT_MIN, LAT_MAX, LON_MIN, LON_MAX = 41.0, 51.5, -5.5, 10.0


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


def fetch(lon_min, lat_min, lon_max, lat_max, deposits):
    # WFS 1.0.0 in EPSG:4326: BBOX and coordinates are longitude, latitude
    with urllib.request.urlopen(URL.format(lon_min, lat_min, lon_max, lat_max), timeout=300) as response:
        root = ElementTree.fromstring(response.read())
    members = root.findall('gml:featureMember', NS)
    if len(members) >= LIMIT:
        lon_mid = (lon_min + lon_max) / 2
        lat_mid = (lat_min + lat_max) / 2
        for box in ((lon_min, lat_min, lon_mid, lat_mid), (lon_mid, lat_min, lon_max, lat_mid),
                    (lon_min, lat_mid, lon_mid, lat_max), (lon_mid, lat_mid, lon_max, lat_max)):
            fetch(*box, deposits)
        return
    for member in members:
        feature = member.find('ms:GITES_PT', NS)
        gid = feature.findtext('ms:gid', namespaces=NS)
        substance = feature.findtext('ms:c_substance', namespaces=NS)
        coordinates = feature.findtext('ms:msGeometry/gml:Point/gml:coordinates', namespaces=NS)
        if gid in deposits or not substance or not coordinates:
            continue
        lon, lat = (float(value) for value in coordinates.split(','))
        x, y = lambert93(lat, lon)
        deposits[gid] = [round(x), round(y), substance, int(feature.findtext('ms:taille', default='0', namespaces=NS) or 0),
                         feature.findtext('ms:nom_gite', default='', namespaces=NS)]


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    target = pathlib.Path(sys.argv[1]) / 'deposits.csv'
    deposits = {}
    lat = LAT_MIN
    while lat < LAT_MAX:
        lon = LON_MIN
        while lon < LON_MAX:
            fetch(lon, lat, lon + 1.5, lat + 1.5, deposits)
            lon += 1.5
        lat += 1.5
    with open(target, 'w', encoding='utf-8', newline='') as file:
        writer = csv.writer(file)
        writer.writerow(['x', 'y', 'substance', 'taille', 'nom'])
        writer.writerows(sorted(deposits.values()))
    print(len(deposits), 'deposits written to', target)


if __name__ == '__main__':
    main()
