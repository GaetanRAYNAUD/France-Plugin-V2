"""Build the coastal elevation grids read by the tile server (roadmap 5.2).

Usage: python -I tools/fetch_coastal_dems.py <data folder> [--territory REU] [--keep]

Downloads the SHOM coastal topo-bathymetric models of mainland France (HOMONIM, TANDEM and PAPI
projects, Licence Ouverte Etalab): one continuous land-sea grid per zone, 20 m (5 or 10 m around some
ports), in WGS84, heights in metres above mean sea level (the "NM" version, the same reference as the
RGE ALTI; the "PBMA" version is referred to the lowest tides and is not used). About 1 GB of 7z
archives in all, kept in <data folder>/downloads/shom_coastal/ until the grids are written, then
deleted (--keep keeps them). Only the ASCII grid is extracted from each archive, with 7-Zip
(7z on the PATH, or C:\\Program Files\\7-Zip\\7z.exe).

--territory ANT, GUF, MYT or REU: the 100 m HOMONIM model of an overseas territory instead, written into
<data folder>/<code>/coastal_dems/ (20 to 80 MB to download). There is none for Saint-Pierre-et-Miquelon.

Litto3D, the 1 m model of the same coasts, is not used: the SHOM serves it only as coloured WMS
images, or as 1 km² tiles whose total is hundreds of GB.

Writes <data folder>/coastal_dems/<zone>.png, a 16-bit greyscale PNG on the WGS84 grid of the
source, rows from the north: the elevation in decimetres plus OFFSET, 0 without data; and
<data folder>/coastal_dems/<zone>.json, {"west", "north", "cell", "width", "height"} of the grid in
degrees. The ground and elevation tiles need clearing (a new cache version) after a rerun.
"""
from array import array
import importlib.util
import json
import pathlib
import shutil
import struct
import subprocess
import sys
import urllib.request
import zlib

BASE = 'https://services.data.shom.fr/INSPIRE/telechargement/prepackageGroup/'
ZONES = {
    'pas_de_calais': 'MNT_COTIER_DETROIT_PDC_20m_TANDEM_PACK_DL/prepackage/MNT_COTIER_DETROIT_PAS-DE-CALAIS_TANDEM_NM',
    'boulogne': 'MNT_COTIER_PORT_BSM_TANDEM_10m_PBMA_4326_PACK_DL/prepackage/MNT_COTIER_PORT_BSM_TANDEM_NM',
    'golfe_normand_breton': 'MNT_COTIER_GNB_PAPI_SM_20m_PACK_DL/prepackage/MNT_COTIER_GOLFE_NORMAND_BRETON_PAPI_NM',
    'saint_malo': 'MNT_COTIER_PORT_SM_PAPI_SM_5m_PACK_DL/prepackage/MNT_COTIER_PORT_SAINT-MALO_PAPI_NM',
    'morbihan': 'MNT_COTIER_MORBIHAN_TANDEM_20m_PBMA_4326_PACK_DL/prepackage/MNT_COTIER_MORBIHAN_TANDEM_NM',
    'pertuis': 'MNT_COTIER_PERTUIS_HOMONIM_20m_PBMA_4326_PACK_DL/prepackage/MNT_COTIER_PERTUIS_HOMONIM_NM',
    'ile_de_re': 'MNT_COTIER_ILE_DE_RE_5m_PBMA_PACK_DL/prepackage/MNT_COTIER_ILE_DE_RE_HOMONIM_NM',
    'gironde_aval': 'MNT_COTIER_GIRONDE_AVAL_20m_PACK_DL/prepackage/MNT_COTIER_ESTUAIRE_GIRONDE_AVAL_HOMONIM_NM',
    'gironde_amont': 'MNT_COTIER_GIRONDE_AMONT_20m_PACK_DL/prepackage/MNT_COTIER_ESTUAIRE_GIRONDE_AMONT_HOMONIM_NM',
    'arcachon': 'MNT_COTIER_ARCACHON_HOMONIM_20m_PACK_DL/prepackage/MNT_COTIER_ARCACHON_HOMONIM_NM',
    'saint_jean_de_luz': 'MNT_COTIER_BAIE_SJL_TANDEM_20m_PACK_DL/prepackage/MNT_COTIER_BAIE_SAINT_JEAN_DE_LUZ_TANDEM_NM',
}
OVERSEAS = {
    'ANT': {'antilles': 'MNT_ANTS100m_HOMONIM_PACK_DL/prepackage/MNT_FACADE_ANTS_HOMONIM_NM'},
    'GUF': {'guyane': 'MNT_GUY100m_HOMONIM_PACK_DL/prepackage/MNT_FACADE_GUYANE_HOMONIM_NM'},
    'MYT': {'mayotte': 'MNT_MAY100m_HOMONIM_PACK_DL/prepackage/MNT_FACADE_MAYOTTE_HOMONIM_NM'},
    'REU': {'reunion': 'MNT_REU100m_HOMONIM_PACK_DL/prepackage/MNT_FACADE_REUNION_HOMONIM_NM'},
}
OFFSET = 20000  # Stored value = decimetres + OFFSET: from -1,999.9 m to +4,553.5 m, 0 for no data


def tool(name):
    """Another module of this folder: with python -I the folder is not on the path."""
    spec = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).resolve().parent / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def url(path):
    return BASE + path + '/file/' + path.rsplit('/', 1)[1] + '.7z'


def download(source, target):
    if target.exists():
        return
    target.parent.mkdir(parents=True, exist_ok=True)
    partial = target.with_suffix('.part')
    print('Downloading', source)
    with urllib.request.urlopen(source) as response, open(partial, 'wb') as out:
        while chunk := response.read(1 << 20):
            out.write(chunk)
    partial.rename(target)


def seven_zip():
    found = shutil.which('7z')
    if found:
        return found
    default = pathlib.Path('C:/Program Files/7-Zip/7z.exe')
    if default.exists():
        return str(default)
    sys.exit('7-Zip not found: install it, or put 7z on the PATH')


def extract_grid(archive, folder):
    """The .asc grid of the archive, extracted alone into folder."""
    folder.mkdir(parents=True, exist_ok=True)
    subprocess.run([seven_zip(), 'e', '-y', f'-o{folder}', str(archive), '*.asc', '-r'], check=True, stdout=subprocess.DEVNULL)
    grids = sorted(folder.glob('*.asc'))
    if len(grids) != 1:
        sys.exit(f'{archive}: expected one .asc grid, found {len(grids)}')
    return grids[0]


def write_png(path, width, height, rows):
    def big_endian(row):
        swapped = array('H', row)
        if sys.byteorder == 'little':
            swapped.byteswap()
        return swapped.tobytes()

    raw = b''.join(b'\x00' + big_endian(row) for row in rows)

    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))

    with open(path, 'wb') as out:
        out.write(b'\x89PNG\r\n\x1a\n')
        out.write(chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 16, 0, 0, 0, 0)))
        out.write(chunk(b'IDAT', zlib.compress(raw, 6)))
        out.write(chunk(b'IEND', b''))


def convert(grid, target):
    """Writes the PNG and JSON of an ESRI ASCII grid: rows from the north, as in the grid."""
    with open(grid, 'rb') as f:
        header = {}
        for _ in range(6):
            key, value = f.readline().split()
            header[key.decode().lower()] = float(value)
        width = int(header['ncols'])
        height = int(header['nrows'])
        cell = header['cellsize']
        nodata = header['nodata_value']
        rows = []
        valid = 0
        for _ in range(height):
            row = array('H')
            for value in f.readline().split():
                metres = float(value)
                if metres == nodata or abs(metres) > 1e6:
                    row.append(0)
                else:
                    row.append(min(65535, max(1, round(metres * 10) + OFFSET)))
                    valid += 1
            if len(row) != width:
                sys.exit(f'{grid}: a row has {len(row)} values instead of {width}')
            rows.append(row)

    write_png(target.with_suffix('.png'), width, height, rows)
    # Some grids give the centre of the lower left cell instead of its corner
    west = header['xllcorner'] if 'xllcorner' in header else header['xllcenter'] - cell / 2
    south = header['yllcorner'] if 'yllcorner' in header else header['yllcenter'] - cell / 2
    target.with_suffix('.json').write_text(json.dumps({'west': west, 'north': south + height * cell,
                                                       'cell': cell, 'width': width, 'height': height}))
    print(f'  {target.stem}: {width}×{height} cells of {cell}°, {valid} with data')


def main():
    if len(sys.argv) < 2 or sys.argv[1].startswith('--'):
        sys.exit(__doc__)
    territories = tool('territories')
    code = territories.territory(sys.argv[2:])
    if code and code not in OVERSEAS:
        sys.exit(f'No SHOM model for {code}: EMODnet alone')
    zones = OVERSEAS[code] if code else ZONES
    data = territories.folder(sys.argv[1], code)
    keep = '--keep' in sys.argv[2:]
    downloads = data / 'downloads' / 'shom_coastal'
    output = data / 'coastal_dems'
    output.mkdir(parents=True, exist_ok=True)

    for zone, path in zones.items():
        if (output / (zone + '.json')).exists():
            continue
        archive = downloads / (zone + '.7z')
        download(url(path), archive)
        extracted = downloads / zone
        if extracted.exists():
            shutil.rmtree(extracted)
        convert(extract_grid(archive, extracted), output / zone)
        shutil.rmtree(extracted)

    if not keep:
        shutil.rmtree(downloads)
    size = sum(f.stat().st_size for f in output.iterdir())
    print(f'Done: {len(zones)} zones in {output}, {size / 1e6:.0f} MB')


if __name__ == '__main__':
    main()
