"""Build charm50.gpkg, the 1:50,000 geological maps read by the tile server (roadmap 2.1).

Usage: python -I tools/fetch_charm50.py <data folder> [archive ...]

With archive names (019, 02A, 059_062...) only those are fetched.

Downloads the BRGM harmonised 1:50,000 geological maps (BD Charm-50, Licence Ouverte), one
archive per department (https://infoterre.brgm.fr/telechargements/BDCharm50/GEO050K_HARM_XXX.zip),
about 2.7 GB in all. The server serves about 1 MB/s per connection, so PARALLEL archives are
downloaded at once. Nord and Pas-de-Calais come in one archive, so does Île-de-France; Corsica is
02A and 02B. Each archive is read in memory and thrown away: only the formation polygons
(S_FGEOL layer) are kept.

Writes <data folder>/charm50.gpkg, a GeoPackage in Lambert 93 (EPSG:2154) with:
- formation_geologique (fid, geometrie, formation): one polygon per shapefile record, all its rings
  in one polygon (the server fills with the even-odd rule, so holes and islands need no grouping);
- formation (id, departement, notation, descr): the legend, one row per distinct formation of a
  department. The server turns descr into a rock type: its rules can change without downloading
  again.
Stops and resumes: departments already in the file are skipped. Needs nothing but Python 3 and its
sqlite3 module with RTREE (standard builds). The geology tiles need clearing after a rerun.
"""
import concurrent.futures
import io
import pathlib
import sqlite3
import struct
import sys
import tempfile
import urllib.error
import urllib.request
import zipfile

URL = 'https://infoterre.brgm.fr/telechargements/BDCharm50/GEO050K_HARM_{}.zip'
ARCHIVES = ([f'{n:03d}' for n in range(1, 96) if n not in (20, 59, 62, 75, 77, 78, 91, 92, 93, 94, 95)]
            + ['02A', '02B', '059_062', '075_077_078_091_092_093_094_095'])
TABLE = 'formation_geologique'
GEOMETRY = 'geometrie'
SRS = 2154
PARALLEL = 8


def create(connection):
    connection.executescript(f"""
        PRAGMA application_id = 1196444487;
        PRAGMA user_version = 10200;
        CREATE TABLE IF NOT EXISTS gpkg_spatial_ref_sys (srs_name TEXT NOT NULL, srs_id INTEGER PRIMARY KEY,
            organization TEXT NOT NULL, organization_coordsys_id INTEGER NOT NULL, definition TEXT NOT NULL, description TEXT);
        INSERT OR IGNORE INTO gpkg_spatial_ref_sys VALUES ('Undefined cartesian SRS', -1, 'NONE', -1, 'undefined', NULL),
            ('Undefined geographic SRS', 0, 'NONE', 0, 'undefined', NULL),
            ('WGS 84', 4326, 'EPSG', 4326, 'GEOGCS["WGS 84",DATUM["WGS_1984",SPHEROID["WGS 84",6378137,298.257223563]],PRIMEM["Greenwich",0],UNIT["degree",0.0174532925199433]]', NULL),
            ('RGF93 / Lambert-93', {SRS}, 'EPSG', {SRS}, 'PROJCS["RGF93 / Lambert-93",GEOGCS["RGF93",DATUM["Reseau_Geodesique_Francais_1993",SPHEROID["GRS 1980",6378137,298.257222101]],PRIMEM["Greenwich",0],UNIT["degree",0.0174532925199433]],PROJECTION["Lambert_Conformal_Conic_2SP"],PARAMETER["standard_parallel_1",49],PARAMETER["standard_parallel_2",44],PARAMETER["latitude_of_origin",46.5],PARAMETER["central_meridian",3],PARAMETER["false_easting",700000],PARAMETER["false_northing",6600000],UNIT["metre",1]]', NULL);
        CREATE TABLE IF NOT EXISTS gpkg_contents (table_name TEXT NOT NULL PRIMARY KEY, data_type TEXT NOT NULL,
            identifier TEXT UNIQUE, description TEXT DEFAULT '', last_change DATETIME NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
            min_x DOUBLE, min_y DOUBLE, max_x DOUBLE, max_y DOUBLE, srs_id INTEGER);
        CREATE TABLE IF NOT EXISTS gpkg_geometry_columns (table_name TEXT NOT NULL, column_name TEXT NOT NULL,
            geometry_type_name TEXT NOT NULL, srs_id INTEGER NOT NULL, z TINYINT NOT NULL, m TINYINT NOT NULL,
            CONSTRAINT pk_geom_cols PRIMARY KEY (table_name, column_name));
        CREATE TABLE IF NOT EXISTS gpkg_extensions (table_name TEXT, column_name TEXT, extension_name TEXT NOT NULL,
            definition TEXT NOT NULL, scope TEXT NOT NULL, CONSTRAINT ge_tce UNIQUE (table_name, column_name, extension_name));
        CREATE TABLE IF NOT EXISTS {TABLE} (fid INTEGER PRIMARY KEY AUTOINCREMENT, {GEOMETRY} POLYGON, formation INTEGER);
        CREATE TABLE IF NOT EXISTS formation (id INTEGER PRIMARY KEY, departement TEXT NOT NULL, notation TEXT, descr TEXT);
        CREATE VIRTUAL TABLE IF NOT EXISTS rtree_{TABLE}_{GEOMETRY} USING rtree(id, minx, maxx, miny, maxy);
        INSERT OR IGNORE INTO gpkg_contents (table_name, data_type, identifier, srs_id) VALUES ('{TABLE}', 'features', '{TABLE}', {SRS});
        INSERT OR IGNORE INTO gpkg_geometry_columns VALUES ('{TABLE}', '{GEOMETRY}', 'POLYGON', {SRS}, 0, 0);
        INSERT OR IGNORE INTO gpkg_extensions VALUES ('{TABLE}', '{GEOMETRY}', 'gpkg_rtree_index', 'http://www.geopackage.org/spec120/#extension_rtree', 'write-only');
    """)


def dbf_rows(data):
    count, header_length, record_length = struct.unpack('<IHH', data[4:12])
    fields = []
    offset = 32
    while data[offset] != 0x0D:
        fields.append((data[offset:offset + 11].split(b'\0')[0].decode('ascii'), data[offset + 16]))
        offset += 32
    for i in range(count):
        record = data[header_length + i * record_length:header_length + (i + 1) * record_length]
        position = 1
        row = {}
        for name, length in fields:
            row[name] = record[position:position + length].decode('cp1252').strip()
            position += length
        yield row


def shp_polygons(data):
    """Yields (rings, envelope) of each record, None for null shapes."""
    offset = 100
    while offset < len(data):
        _, length = struct.unpack('>ii', data[offset:offset + 8])
        content = data[offset + 8:offset + 8 + length * 2]
        offset += 8 + length * 2
        shape_type = struct.unpack('<i', content[:4])[0]
        if shape_type not in (5, 15, 25):
            yield None
            continue
        envelope = struct.unpack('<4d', content[4:36])
        parts_count, points_count = struct.unpack('<ii', content[36:44])
        parts = list(struct.unpack(f'<{parts_count}i', content[44:44 + 4 * parts_count])) + [points_count]
        points = struct.unpack(f'<{2 * points_count}d', content[44 + 4 * parts_count:44 + 4 * parts_count + 16 * points_count])
        rings = [points[2 * parts[i]:2 * parts[i + 1]] for i in range(parts_count)]
        yield rings, envelope


def geopackage_blob(rings, envelope):
    """GeoPackage binary: header with an XY envelope, then a little-endian WKB polygon."""
    min_x, min_y, max_x, max_y = envelope
    blob = bytearray(b'GP\x00\x03') + struct.pack('<i4d', SRS, min_x, max_x, min_y, max_y)
    blob += struct.pack('<BII', 1, 3, len(rings))
    for ring in rings:
        blob += struct.pack('<I', len(ring) // 2) + struct.pack(f'<{len(ring)}d', *ring)
    return bytes(blob)


def load(connection, archive, data):
    with zipfile.ZipFile(io.BytesIO(data)) as zip_file:
        names = {name.rsplit('.', 1)[-1].lower(): name for name in zip_file.namelist() if '_S_FGEOL_' in name}
        shp = zip_file.read(names['shp'])
        dbf = zip_file.read(names['dbf'])

    formations = {}
    next_id = connection.execute('SELECT coalesce(max(id), 0) + 1 FROM formation').fetchone()[0]
    count = 0
    for row, shape in zip(dbf_rows(dbf), shp_polygons(shp)):
        if shape is None:
            continue
        key = (row.get('NOTATION', ''), row.get('DESCR', ''))
        if key not in formations:
            formations[key] = next_id
            connection.execute('INSERT INTO formation VALUES (?, ?, ?, ?)', (next_id, archive, key[0], key[1]))
            next_id += 1
        rings, envelope = shape
        cursor = connection.execute(f'INSERT INTO {TABLE} ({GEOMETRY}, formation) VALUES (?, ?)', (geopackage_blob(rings, envelope), formations[key]))
        connection.execute(f'INSERT INTO rtree_{TABLE}_{GEOMETRY} VALUES (?, ?, ?, ?, ?)',
                           (cursor.lastrowid, envelope[0], envelope[2], envelope[1], envelope[3]))
        count += 1
    return count, len(formations)


def download(archive):
    with tempfile.TemporaryFile() as temporary:
        with urllib.request.urlopen(URL.format(archive), timeout=600) as response:
            while chunk := response.read(1 << 20):
                temporary.write(chunk)
        temporary.seek(0)
        return temporary.read()


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    target = pathlib.Path(sys.argv[1]) / 'charm50.gpkg'
    connection = sqlite3.connect(target)
    create(connection)
    done = {row[0] for row in connection.execute('SELECT DISTINCT departement FROM formation')}

    todo = [archive for archive in sys.argv[2:] or ARCHIVES if archive not in done]
    with concurrent.futures.ThreadPoolExecutor(PARALLEL) as executor:
        downloads = {executor.submit(download, archive): archive for archive in todo}
        # SQLite is written from this thread only, one archive at a time, as downloads end
        for future in concurrent.futures.as_completed(downloads):
            archive = downloads[future]
            try:
                data = future.result()
            except urllib.error.HTTPError as error:
                print(archive, 'skipped:', error, flush=True)
                continue
            polygons, formations = load(connection, archive, data)
            connection.commit()
            print(archive, polygons, 'polygons,', formations, 'formations', flush=True)

    connection.execute(f"""UPDATE gpkg_contents SET min_x = (SELECT min(minx) FROM rtree_{TABLE}_{GEOMETRY}),
        max_x = (SELECT max(maxx) FROM rtree_{TABLE}_{GEOMETRY}), min_y = (SELECT min(miny) FROM rtree_{TABLE}_{GEOMETRY}),
        max_y = (SELECT max(maxy) FROM rtree_{TABLE}_{GEOMETRY}) WHERE table_name = '{TABLE}'""")
    connection.commit()
    connection.close()
    print('written to', target)


if __name__ == '__main__':
    main()
