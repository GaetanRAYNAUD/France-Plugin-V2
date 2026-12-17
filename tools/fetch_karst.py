"""Build karst.csv, the underground rivers read by the tile server (roadmap 3.3).

Usage: python -I tools/fetch_karst.py <data folder>

Reads the losses (« Perte », where a river disappears underground) and resurgences
(« Résurgence ») of the BD TOPO layer detail_hydrographique in <data folder>/detail_hydrographique.gpkg,
asks their elevation to the IGN altimetry service (data.geopf.fr/altimetrie, RGE ALTI), then
links each loss to the closest resurgence at least MIN_DROP metres lower and at most MAX_DISTANCE
metres away (straight line). The BD TOPO does not say which resurgence a loss feeds: this is the
most plausible guess without the dye tracing results (example: the Doubs and the Loue, 12 km).

Writes a CSV with, per underground river, the loss and the resurgence in Lambert 93 (metres,
rounded) with their elevation (metres, one decimal). Losses without a resurgence are left out.

Needs nothing but Python 3. Rerun it after detail_hydrographique changes.
"""
import csv
import json
import math
import pathlib
import sqlite3
import struct
import sys
import time
import urllib.request

ALTI = ('https://data.geopf.fr/altimetrie/1.0/calcul/alti/rest/elevation.json'
        '?lon={}&lat={}&resource=ign_rge_alti_wld&zonly=true')
BATCH = 100
MIN_DROP = 5
MAX_DISTANCE = 25000


def wgs84(x, y):
    """Lambert 93 metres to WGS 84 degrees (latitude, longitude), IGN formulas, GRS 80 ellipsoid."""
    e = 0.0818191910428158
    n = 0.7256077650532670
    c = 11754255.426096
    dx = x - 700000
    dy = y - 12655612.049876
    r = math.hypot(dx, dy)
    gamma = math.atan2(dx, -dy)
    longitude = math.radians(3) + gamma / n
    isometric = -math.log(r / c) / n
    latitude = 2 * math.atan(math.exp(isometric)) - math.pi / 2
    for _ in range(20):
        e_sin = e * math.sin(latitude)
        latitude = 2 * math.atan(((1 + e_sin) / (1 - e_sin)) ** (e / 2) * math.exp(isometric)) - math.pi / 2
    return math.degrees(latitude), math.degrees(longitude)


def point(blob):
    """X and Y of a GeoPackage point geometry (standard header, envelope, then little or big endian WKB)."""
    envelope = (blob[3] >> 1) & 7
    wkb = blob[8 + [0, 32, 48, 48, 64][envelope]:]
    order = '<' if wkb[0] == 1 else '>'
    return struct.unpack(order + '2d', wkb[5:21])


def elevations(points):
    values = []
    for i in range(0, len(points), BATCH):
        batch = [wgs84(x, y) for x, y in points[i:i + BATCH]]
        url = ALTI.format('|'.join(f'{lon:.6f}' for lat, lon in batch), '|'.join(f'{lat:.6f}' for lat, lon in batch))
        with urllib.request.urlopen(url, timeout=120) as response:
            values += json.load(response)['elevations']
        time.sleep(0.2)
    return values


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    data = pathlib.Path(sys.argv[1])
    connection = sqlite3.connect(data / 'detail_hydrographique.gpkg')
    rows = connection.execute("SELECT nature, geometrie FROM detail_hydrographique WHERE nature IN ('Perte', 'Résurgence')").fetchall()
    connection.close()

    points = [point(blob) for nature, blob in rows]
    heights = elevations(points)
    losses = [(x, y, z) for (nature, _), (x, y), z in zip(rows, points, heights) if nature == 'Perte' and z > -99]
    resurgences = [(x, y, z) for (nature, _), (x, y), z in zip(rows, points, heights) if nature != 'Perte' and z > -99]

    rivers = []
    for x, y, z in losses:
        best = None
        for rx, ry, rz in resurgences:
            distance = math.hypot(rx - x, ry - y)
            if rz <= z - MIN_DROP and distance <= MAX_DISTANCE and (best is None or distance < best[0]):
                best = (distance, rx, ry, rz)
        if best:
            rivers.append([round(x), round(y), round(z, 1), round(best[1]), round(best[2]), round(best[3], 1)])

    target = data / 'karst.csv'
    with open(target, 'w', encoding='utf-8', newline='') as file:
        writer = csv.writer(file)
        writer.writerow(['loss_x', 'loss_y', 'loss_z', 'resurgence_x', 'resurgence_y', 'resurgence_z'])
        writer.writerows(sorted(rivers))
    print(f'{len(rivers)} underground rivers ({len(losses)} losses, {len(resurgences)} resurgences) written to {target}')


if __name__ == '__main__':
    main()
