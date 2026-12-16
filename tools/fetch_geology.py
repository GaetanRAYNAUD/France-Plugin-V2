"""Build geology.json, the rock types read by the tile server (roadmap 2.1).

Usage: python -I tools/fetch_geology.py <data folder>

Downloads the simplified lithology of France at 1:1,000,000 from the BRGM WFS
(geoservices.brgm.fr/geologie, layer LITHO_1M_SIMPLIFIEE, about 2,200 polygons in 11 classes:
clays, limestones, chalk, sandstones, sands, basalts, granites, ophiolites, gneiss, micaschists,
schists). The service returns at most 1,000 features per request: France is queried in boxes,
split again while a box hits that limit, and polygons are deduplicated by OBJECTID.

Writes a GeoJSON FeatureCollection of Polygons with a "code" property (CODE_GEOL), in Lambert 93
coordinates (metres, rounded): first ring the outline, the next ones the holes.

Needs nothing but Python 3. Rerun it to refresh; the geology tiles then need clearing.
"""
import json
import math
import pathlib
import sys
import urllib.request
import xml.etree.ElementTree as ElementTree

URL = ('http://geoservices.brgm.fr/geologie?SERVICE=WFS&VERSION=1.1.0&REQUEST=GetFeature'
       '&TYPENAME=ms:LITHO_1M_SIMPLIFIEE&BBOX={},{},{},{},EPSG:4326')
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


def ring(element):
    """posList of a LinearRing (latitude longitude pairs) to a list of Lambert 93 [x, y]."""
    values = [float(value) for value in element.find('.//gml:posList', NS).text.split()]
    points = []
    for i in range(0, len(values) - 1, 2):
        x, y = lambert93(values[i], values[i + 1])
        points.append([round(x), round(y)])
    return points


def fetch(lat_min, lon_min, lat_max, lon_max, polygons):
    with urllib.request.urlopen(URL.format(lat_min, lon_min, lat_max, lon_max), timeout=300) as response:
        root = ElementTree.fromstring(response.read())
    members = root.findall('gml:featureMember', NS)
    if len(members) >= LIMIT:
        lat_mid = (lat_min + lat_max) / 2
        lon_mid = (lon_min + lon_max) / 2
        for box in ((lat_min, lon_min, lat_mid, lon_mid), (lat_min, lon_mid, lat_mid, lon_max),
                    (lat_mid, lon_min, lat_max, lon_mid), (lat_mid, lon_mid, lat_max, lon_max)):
            fetch(*box, polygons)
        return
    for member in members:
        feature = member.find('ms:LITHO_1M_SIMPLIFIEE', NS)
        object_id = feature.findtext('ms:OBJECTID', namespaces=NS)
        code = feature.findtext('ms:CODE_GEOL', namespaces=NS)
        if object_id in polygons or not code:
            continue
        parts = []
        for polygon in feature.iter('{http://www.opengis.net/gml}Polygon'):
            rings = [ring(polygon.find('gml:exterior', NS))]
            rings += [ring(interior) for interior in polygon.findall('gml:interior', NS)]
            parts.append(rings)
        polygons[object_id] = [{'code': int(code), 'rings': rings} for rings in parts]


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    target = pathlib.Path(sys.argv[1]) / 'geology.json'
    polygons = {}
    lat = LAT_MIN
    while lat < LAT_MAX:
        lon = LON_MIN
        while lon < LON_MAX:
            fetch(lat, lon, lat + 1.5, lon + 1.5, polygons)
            lon += 1.5
        lat += 1.5
    features = [{'type': 'Feature', 'properties': {'code': part['code']},
                 'geometry': {'type': 'Polygon', 'coordinates': part['rings']}}
                for parts in polygons.values() for part in parts]
    with open(target, 'w', encoding='utf-8') as file:
        json.dump({'type': 'FeatureCollection', 'features': features}, file, separators=(',', ':'))
    print(len(polygons), 'features,', len(features), 'polygons written to', target)


if __name__ == '__main__':
    main()
