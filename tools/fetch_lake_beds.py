"""Build the lake bed grids read by the tile server (roadmap 6.2).

Usage: python -I tools/fetch_lake_beds.py <data folder>

Downloads swissBATHY3D (swisstopo, open data: the lake beds of the Swiss lakes, 2 m grid in LV95,
heights in LN02) for the lakes that reach France: Lac Léman only (about 400 MB, kept in
<data folder>/downloads/swissbathy3d/ so that a rerun downloads nothing). No French lake has an open
bathymetric model of its own: the other lakes keep the depth model of the server.

Writes <data folder>/lake_beds/<lake>.png, a 16-bit greyscale PNG in Lambert 93 (EPSG:2154), one
pixel per CELL metres, rows from the north: the bed elevation in decimetres, 0 without data; and
<data folder>/lake_beds/<lake>.json, {"minX", "maxY", "cell", "width", "height"} of the grid.
Only every STEP-th sample of the source is read (10 m spacing): the beds are smooth, and reading the
1.5 GB of text in full takes minutes in plain Python. The elevation and ground tiles need clearing
after a rerun.
"""
import json
import math
import pathlib
import struct
import sys
import urllib.request
import zipfile
import zlib

LAKES = {
    'leman': 'https://data.geo.admin.ch/ch.swisstopo.swissbathy3d/swissbathy3d_lacleman/swissbathy3d_lacleman_2056_5728.esriasciigrid.zip',
}
CELL = 10
STEP = 5  # Source samples are 2 m apart: one in 5 is 10 m
BLOCK = 32  # Output pixels between two exact coordinate transforms, linear in between


def download(url, target):
    if target.exists():
        return
    target.parent.mkdir(parents=True, exist_ok=True)
    partial = target.with_suffix('.part')
    print('Downloading', url)
    with urllib.request.urlopen(url) as response, open(partial, 'wb') as out:
        while chunk := response.read(1 << 20):
            out.write(chunk)
    partial.rename(target)


def read_tiles(archive):
    """LV95 tiles of the archive at CELL metres: {(x0, y0 of the lower left corner): (size, rows from the south)}."""
    tiles = {}
    with zipfile.ZipFile(archive) as zf:
        names = [n for n in zf.namelist() if n.endswith('.asc')]
        for count, name in enumerate(names, 1):
            with zf.open(name) as f:
                header = {}
                for _ in range(6):
                    key, value = f.readline().split()
                    header[key.decode().lower()] = float(value)
                nrows = int(header['nrows'])
                nodata = header['nodata_value']
                rows = []
                for r in range(nrows):
                    line = f.readline()
                    if r % STEP == 0:
                        values = line.split()[::STEP]
                        rows.append([None if float(v) == nodata else float(v) for v in values])
                rows.reverse()  # From the south
                size = int(header['cellsize']) * STEP
                tiles[(int(header['xllcorner']), int(header['yllcorner']))] = (size, rows)
            if count % 100 == 0:
                print(f'  {count}/{len(names)} tiles read')
    return tiles


def lambert_to_wgs84(x, y):
    n = 0.7256077650532670
    c = 11754255.426096
    xs, ys = 700000.0, 12655612.049876
    e = 0.0818191910428158
    r = math.hypot(x - xs, y - ys)
    gamma = math.atan((x - xs) / (ys - y))
    lon = gamma / n + math.radians(3)
    latiso = -1 / n * math.log(abs(r / c))
    phi = 2 * math.atan(math.exp(latiso)) - math.pi / 2
    for _ in range(8):
        phi = 2 * math.atan(((1 + e * math.sin(phi)) / (1 - e * math.sin(phi))) ** (e / 2) * math.exp(latiso)) - math.pi / 2
    return math.degrees(phi), math.degrees(lon)


def wgs84_to_lv95(lat, lon):
    """swisstopo's approximate formulas (about a metre)."""
    p = (lat * 3600 - 169028.66) / 10000
    l = (lon * 3600 - 26782.5) / 10000
    east = 2600072.37 + 211455.93 * l - 10938.51 * l * p - 0.36 * l * p * p - 44.54 * l ** 3
    north = 1200147.07 + 308807.95 * p + 3745.25 * l * l + 76.63 * p * p - 194.56 * l * l * p + 119.79 * p ** 3
    return east, north


def lv95_to_lambert(east, north):
    """Inverse of lambert_to_wgs84 ∘ wgs84_to_lv95 by Newton steps, for the bounds of the grid."""
    x, y = 960000.0, 6560000.0
    for _ in range(20):
        e0, n0 = wgs84_to_lv95(*lambert_to_wgs84(x, y))
        e1, n1 = wgs84_to_lv95(*lambert_to_wgs84(x + 1, y))
        e2, n2 = wgs84_to_lv95(*lambert_to_wgs84(x, y + 1))
        a, b, c, d = e1 - e0, e2 - e0, n1 - n0, n2 - n0
        det = a * d - b * c
        de, dn = east - e0, north - n0
        x += (d * de - b * dn) / det
        y += (-c * de + a * dn) / det
    return x, y


def sample(tiles, east, north):
    key = (int(east // 1000) * 1000, int(north // 1000) * 1000)
    tile = tiles.get(key)
    if tile is None:
        return None
    size, rows = tile
    fx = (east - key[0]) / size
    fy = (north - key[1]) / size
    i, j = int(fy), int(fx)
    if i >= len(rows) or j >= len(rows[i]):
        return None
    # Bilinear inside the tile, nearest where a neighbour is missing
    i1, j1 = min(i + 1, len(rows) - 1), min(j + 1, len(rows[i]) - 1)
    corners = (rows[i][j], rows[i][j1], rows[i1][j], rows[i1][j1])
    if None in corners:
        return rows[i][j]
    tx, ty = fx - j, fy - i
    return (corners[0] * (1 - tx) + corners[1] * tx) * (1 - ty) + (corners[2] * (1 - tx) + corners[3] * tx) * ty


def write_png(path, width, height, rows):
    raw = b''.join(b'\x00' + struct.pack(f'>{width}H', *row) for row in rows)

    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))

    with open(path, 'wb') as out:
        out.write(b'\x89PNG\r\n\x1a\n')
        out.write(chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 16, 0, 0, 0, 0)))
        out.write(chunk(b'IDAT', zlib.compress(raw, 9)))
        out.write(chunk(b'IEND', b''))


def build(name, url, data):
    archive = data / 'downloads' / 'swissbathy3d' / f'{name}.zip'
    download(url, archive)
    tiles = read_tiles(archive)

    # Lambert bounds of the LV95 tiles
    corners = [lv95_to_lambert(e + dx, n + dy) for e, n in tiles for dx in (0, 1000) for dy in (0, 1000)]
    min_x = math.floor(min(c[0] for c in corners) / CELL) * CELL
    max_x = math.ceil(max(c[0] for c in corners) / CELL) * CELL
    min_y = math.floor(min(c[1] for c in corners) / CELL) * CELL
    max_y = math.ceil(max(c[1] for c in corners) / CELL) * CELL
    width, height = (max_x - min_x) // CELL, (max_y - min_y) // CELL
    print(f'{name}: {len(tiles)} tiles, grid {width}x{height} from ({min_x}, {max_y})')

    def lv95(col, row):
        return wgs84_to_lv95(*lambert_to_wgs84(min_x + (col + 0.5) * CELL, max_y - (row + 0.5) * CELL))

    rows = []
    filled = 0
    for row in range(height):
        out = [0] * width
        r0 = row - row % BLOCK
        r1 = r0 + BLOCK
        t = (row - r0) / BLOCK
        for c0 in range(0, width, BLOCK):
            c1 = c0 + BLOCK
            a, b, c, d = lv95(c0, r0), lv95(c1, r0), lv95(c0, r1), lv95(c1, r1)
            for col in range(c0, min(c1, width)):
                s = (col - c0) / BLOCK
                east = (a[0] * (1 - s) + b[0] * s) * (1 - t) + (c[0] * (1 - s) + d[0] * s) * t
                north = (a[1] * (1 - s) + b[1] * s) * (1 - t) + (c[1] * (1 - s) + d[1] * s) * t
                value = sample(tiles, east, north)
                if value is not None:
                    out[col] = max(1, min(65535, round(value * 10)))
                    filled += 1
        rows.append(out)
        if row % 500 == 0:
            print(f'  row {row}/{height}')

    target = data / 'lake_beds'
    target.mkdir(exist_ok=True)
    write_png(target / f'{name}.png', width, height, rows)
    (target / f'{name}.json').write_text(json.dumps({'minX': min_x, 'maxY': max_y, 'cell': CELL, 'width': width, 'height': height}))
    print(f'{name}: {filled} pixels with a bed written to {target}')


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    data = pathlib.Path(sys.argv[1])
    for name, url in LAKES.items():
        build(name, url, data)


if __name__ == '__main__':
    main()
