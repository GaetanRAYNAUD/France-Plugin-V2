"""Rewrite the BD TOPO GeoPackages of DATA_PATH keeping only the columns the tile server reads.

Usage: python -I tools/slim_geopackages.py <data folder> [layer ...]

Each <layer>.gpkg is rebuilt into <layer>.slim.gpkg next to it, then checked (same row count,
same geometries) and only then swapped in place of the original. slim() can also take the layer
from a GeoPackage holding several (the department archives of the BD TOPO have one file for all
layers): only that layer and its metadata rows are kept. Rows, fids, geometries (with Z)
and the RTREE spatial index are kept as they are: only the attribute columns are dropped.

Needs nothing but Python 3 and its sqlite3 module (SQLite >= 3.35). Keep KEEP in sync with the
*GeoPackageService classes: a column read there and missing here makes the server fail.
"""
import os
import pathlib
import sqlite3
import sys
import time

# Attribute columns read by France-Plugin-Server (fid and geometrie are always kept).
KEEP = {
    'zone_de_vegetation': ['nature'],  # VegetationGeoPackageService
    'surface_hydrographique': ['nature', 'persistance'],  # WaterGeoPackageService (+ geometry Z)
    'troncon_hydrographique': ['nature', 'fictif', 'etat_de_l_objet', 'position_par_rapport_au_sol',
                               'persistance', 'classe_de_largeur'],  # StreamGeoPackageService
    'zone_d_estran': ['nature'],  # BeachGeoPackageService
    'detail_hydrographique': ['nature'],  # SourceGeoPackageService (springs), SeaService (sand banks); optional
    'limite_terre_mer': ['niveau', 'type_de_limite'],  # SeaService (coastline)
    'detail_orographique': ['nature', 'nature_detaillee', 'toponyme', 'importance'],  # SeaService (reefs), PlaceService (names), KarstService (cave entrances); optional
    'lieu_dit_non_habite': ['nature', 'toponyme', 'importance'],  # PlaceService (names); optional
    'parc_ou_reserve': ['nature', 'toponyme'],  # PlaceService (parks); optional
    'plan_d_eau': ['nature', 'toponyme'],  # PlaceService (lake names); optional
    # Roads and railways were removed in December 2026 (nature only, nothing man-made). To bring them back:
    # 'troncon_de_route': ['nature', 'largeur_de_chaussee', 'position_par_rapport_au_sol'],  # RoadGeoPackageService
    # 'troncon_de_voie_ferree': [],  # TrainGeoPackageService (geometry Z only)
}

# Layers the server can do without: skipped when their file is missing.
OPTIONAL = {'detail_hydrographique', 'detail_orographique', 'lieu_dit_non_habite', 'parc_ou_reserve', 'plan_d_eau'}

GEOMETRY = 'geometrie'


def quote(name):
    return '"' + name.replace('"', '""') + '"'


def slim(data, table, source=None):
    """Write <data>/<table>.gpkg with the columns of KEEP only, from source (default: that same file)."""
    output = os.path.join(data, table + '.gpkg')
    source = source or output
    target = os.path.join(data, table + '.slim.gpkg')
    if os.path.exists(target):
        os.remove(target)

    start = time.time()
    db = sqlite3.connect(target, isolation_level=None, uri=True)
    db.execute('PRAGMA journal_mode = OFF')
    db.execute('PRAGMA synchronous = OFF')
    db.execute('ATTACH DATABASE ? AS src', (pathlib.Path(source).resolve().as_uri() + '?mode=ro',))

    # GeoPackage identity: GeoPackageManager.open checks these.
    for pragma in ('application_id', 'user_version'):
        value = db.execute(f'PRAGMA src.{pragma}').fetchone()[0]
        db.execute(f'PRAGMA main.{pragma} = {value}')

    rtree = f'rtree_{table}_{GEOMETRY}'
    objects = db.execute("SELECT type, name, tbl_name, sql FROM src.sqlite_master WHERE sql IS NOT NULL").fetchall()
    layers = {row[0] for row in db.execute('SELECT table_name FROM src.gpkg_contents')}
    if table not in layers:
        raise SystemExit(f'{table}: not in {source}')

    db.execute('BEGIN')

    # Every metadata table (gpkg_*), as is, without the other layers and their spatial indexes.
    copied = set()
    for type_, name, tbl_name, sql in objects:
        if (type_ == 'table' and name != table and name not in layers and not name.startswith('rtree_')
                and not name.startswith('sqlite_')):
            db.execute(sql)
            db.execute(f'INSERT INTO main.{quote(name)} SELECT * FROM src.{quote(name)}')
            copied.add(name)
    for type_, name, tbl_name, sql in objects:
        if type_ == 'index' and tbl_name in copied:
            db.execute(sql)
    # Metadata rows of the other layers
    for name in copied:
        if any(row[1] == 'table_name' for row in db.execute(f'PRAGMA main.table_info({quote(name)})')):
            db.execute(f'DELETE FROM main.{quote(name)} WHERE table_name IS NOT NULL AND table_name != ?', (table,))

    # Feature table with the kept columns only, same types and constraints.
    info = db.execute(f'PRAGMA src.table_info({quote(table)})').fetchall()
    names = [row[1] for row in info]
    missing = [column for column in KEEP[table] if column not in names]
    if missing:
        raise SystemExit(f'{table}: columns not found {missing}')
    columns = ['fid', GEOMETRY] + KEEP[table]
    definitions = []
    for cid, name, type_, notnull, default, pk in info:
        if name not in columns:
            continue
        if pk:
            definitions.append(f'{quote(name)} INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL')
        else:
            definitions.append(f'{quote(name)} {type_}' + (' NOT NULL' if notnull else '')
                               + (f' DEFAULT {default}' if default is not None else ''))
    db.execute(f'CREATE TABLE {quote(table)} ({", ".join(definitions)})')
    selected = ', '.join(quote(column) for column in columns)
    db.execute(f'INSERT INTO main.{quote(table)} ({selected}) SELECT {selected} FROM src.{quote(table)} ORDER BY fid')
    for type_, name, tbl_name, sql in objects:
        if type_ == 'index' and tbl_name == table:
            db.execute(sql)

    # Spatial index: copied, not rebuilt (bounding boxes do not change).
    db.execute(f'CREATE VIRTUAL TABLE {quote(rtree)} USING rtree(id, minx, maxx, miny, maxy)')
    db.execute(f'INSERT INTO main.{quote(rtree)} SELECT id, minx, maxx, miny, maxy FROM src.{quote(rtree)}')
    for type_, name, tbl_name, sql in objects:
        if type_ == 'trigger' and tbl_name == table:
            db.execute(sql)

    db.execute('COMMIT')

    # Checks before swapping.
    for query in (f'SELECT count(*) FROM {{db}}.{quote(table)}',
                  f'SELECT max(fid) FROM {{db}}.{quote(table)}',
                  f'SELECT sum(length({GEOMETRY})) FROM {{db}}.{quote(table)}',
                  f'SELECT count(*) FROM {{db}}.{quote(rtree)}'):
        before = db.execute(query.format(db='src')).fetchone()[0]
        after = db.execute(query.format(db='main')).fetchone()[0]
        if before != after:
            raise SystemExit(f'{table}: mismatch on "{query}": {before} != {after}')
    if db.execute('PRAGMA main.quick_check').fetchone()[0] != 'ok':
        raise SystemExit(f'{table}: quick_check failed')
    db.execute('DETACH DATABASE src')
    db.close()

    old_size, new_size = os.path.getsize(source), os.path.getsize(target)
    os.replace(target, output)
    print(f'{table}: {old_size / 1e9:.2f} Go -> {new_size / 1e9:.2f} Go ({time.time() - start:.0f} s)', flush=True)


def merge(files, table):
    """Append the rows of the same slimmed layer of files[1:] to files[0], under new fids."""
    rtree = f'rtree_{table}_{GEOMETRY}'
    db = sqlite3.connect(files[0], isolation_level=None)
    # The triggers keep the spatial index with functions that sqlite3 does not have: set aside, the index is filled here
    triggers = db.execute("SELECT name, sql FROM sqlite_master WHERE type = 'trigger' AND tbl_name = ?", (table,)).fetchall()
    for name, sql in triggers:
        db.execute(f'DROP TRIGGER {quote(name)}')
    columns = ', '.join(quote(column) for column in [GEOMETRY] + KEEP[table])
    srs = db.execute('SELECT srs_id FROM gpkg_geometry_columns WHERE table_name = ?', (table,)).fetchone()
    for file in files[1:]:
        db.execute('ATTACH DATABASE ? AS other', (file,))
        if db.execute('SELECT srs_id FROM other.gpkg_geometry_columns WHERE table_name = ?', (table,)).fetchone() != srs:
            raise SystemExit(f'{table}: {file} is in another projection')
        offset = db.execute(f'SELECT coalesce(max(fid), 0) FROM main.{quote(table)}').fetchone()[0]
        db.execute('BEGIN')
        db.execute(f'INSERT INTO main.{quote(table)} (fid, {columns}) SELECT fid + ?, {columns} FROM other.{quote(table)}', (offset,))
        db.execute(f'INSERT INTO main.{quote(rtree)} SELECT id + ?, minx, maxx, miny, maxy FROM other.{quote(rtree)}', (offset,))
        db.execute('COMMIT')
        db.execute('DETACH DATABASE other')
    db.execute(f'UPDATE gpkg_contents SET (min_x, max_x, min_y, max_y) = (SELECT min(minx), max(maxx), min(miny), max(maxy) FROM {quote(rtree)})'
               ' WHERE table_name = ?', (table,))
    if any(row[0] == 'gpkg_ogr_contents' for row in db.execute("SELECT name FROM sqlite_master WHERE type = 'table'")):
        db.execute(f'UPDATE gpkg_ogr_contents SET feature_count = (SELECT count(*) FROM {quote(table)}) WHERE table_name = ?', (table,))
    for name, sql in triggers:
        db.execute(sql)
    db.close()


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    data = sys.argv[1]
    for table in sys.argv[2:] or KEEP:
        if table not in KEEP:
            raise SystemExit(f'unknown layer {table}, known: {", ".join(KEEP)}')
        if table in OPTIONAL and not os.path.exists(os.path.join(data, table + '.gpkg')):
            print(f'{table}: no {table}.gpkg, skipped (optional)', flush=True)
            continue
        slim(data, table)


if __name__ == '__main__':
    main()
