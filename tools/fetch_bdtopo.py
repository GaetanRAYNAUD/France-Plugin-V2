"""Download the BD TOPO layers read by the tile server and slim them (roadmap 10.3).

Usage: python -I tools/fetch_bdtopo.py <data folder> [--territory REU | --zone FXX] [--edition YYYY-MM-DD] [--keep]

Finds the latest edition of the IGN archive BDTOPO_*_TOUSTHEMES_GPKG_LAMB93_<zone>_<date> on the
download service of the Géoplateforme (Atom feeds of https://data.geopf.fr/telechargement/resource/BDTOPO,
Licence Ouverte Etalab 2.0), or the edition given, then:

1. downloads its parts (.7z, or .7z.001 to .7z.00N) into <data folder>/bdtopo_download/, resuming a
   part cut short and skipping a part already complete;
2. extracts from it only the layers listed in KEEP of tools/slim_geopackages.py (the FXX archive has
   one GeoPackage per layer, a department archive a single one for all layers);
3. writes them slimmed by tools/slim_geopackages.py into <data folder>, replacing the files there;
4. deletes the downloaded parts, unless --keep.

Stop the tile server first: on Windows a GeoPackage it has open cannot be replaced.

The zone FXX is the whole of metropolitan France: about 23.5 GiB to download, 42 GB once extracted
(before slimming), so about 70 GB free during the run. A department (D090...) is enough to try the
script, but a department without a shore has no zone_d_estran, which the server needs.

--territory SPM, ANT, GUF, MYT or REU: an overseas territory (tools/territories.py), written into
<data folder>/<code>/ and never over the files of metropolitan France. The four departments of the
Antilles are merged into one set of layers. From 7 MB to 220 MB to download.

Needs Python 3 and 7-Zip (7z on the PATH, or in C:\\Program Files\\7-Zip).
"""
import importlib.util
import os
import pathlib
import re
import shutil
import sqlite3
import subprocess
import sys
import urllib.request
import xml.etree.ElementTree as ElementTree

FEED = 'https://data.geopf.fr/telechargement/resource/BDTOPO'
ATOM = '{http://www.w3.org/2005/Atom}'
LENGTH = '{https://data.geopf.fr/annexes/ressources/xsd/gpf_dl.xsd}length'
CHUNK = 1 << 20
# The Géoplateforme refuses the default Python user agent (HTTP 403)
USER_AGENT = {'User-Agent': 'france-minecraft-fetch-bdtopo/1.0'}


def tool(name):
    """Another module of this folder: with python -I the folder is not on the path."""
    spec = importlib.util.spec_from_file_location(name, pathlib.Path(__file__).resolve().parent / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def atom(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers=USER_AGENT), timeout=120) as response:
        return ElementTree.fromstring(response.read())


def editions(zone, projection='LAMB93'):
    """{date: archive name} of the TOUSTHEMES GPKG archives of the zone, going through every page of the feed."""
    pattern = re.compile(rf'^BDTOPO_[\d-]+_TOUSTHEMES_GPKG_{projection}_{re.escape(zone)}_(\d{{4}}-\d{{2}}-\d{{2}})$')
    names = {}
    page = 1
    while True:
        feed = atom(f'{FEED}?zone={zone}&format=GPKG&page={page}')
        for title in feed.iter(ATOM + 'title'):
            match = pattern.match(title.text or '')
            if match:
                names[match.group(1)] = title.text
        pages = int(feed.get('{https://data.geopf.fr/annexes/ressources/xsd/gpf_dl.xsd}pagecount', '1'))
        if page >= pages:
            break
        page += 1
    if not names:
        raise SystemExit(f'No TOUSTHEMES GPKG {projection} archive for the zone {zone}')
    return names


def parts(name):
    """(url, size) of each file of the archive, in order."""
    feed = atom(f'{FEED}/{name}')
    files = [(link.get('href'), int(link.get(LENGTH, '0'))) for link in feed.iter(ATOM + 'link')
             if link.get('href', '').startswith('https://data.geopf.fr/telechargement/download/')]
    if not files:
        raise SystemExit(f'No file to download for {name}')
    return sorted(files)


def download(url, size, target):
    done = target.stat().st_size if target.exists() else 0
    if size and done == size:
        print(f'{target.name}: already there', flush=True)
        return
    if size and done > size:
        target.unlink()
        done = 0

    request = urllib.request.Request(url, headers={**USER_AGENT, **({'Range': f'bytes={done}-'} if done else {})})
    with urllib.request.urlopen(request, timeout=300) as response:
        if done and response.status != 206:  # the server ignored the range: start again
            done = 0
        with open(target, 'ab' if done else 'wb') as out:
            while chunk := response.read(CHUNK):
                out.write(chunk)
                done += len(chunk)
                if done % (512 * CHUNK) < CHUNK:
                    print(f'{target.name}: {done / 1e9:.1f} / {size / 1e9:.1f} Go', flush=True)

    if size and target.stat().st_size != size:
        raise SystemExit(f'{target.name}: {target.stat().st_size} bytes instead of {size}, run again to resume')
    print(f'{target.name}: done', flush=True)


def has_layer(geopackage, layer):
    db = sqlite3.connect(geopackage.resolve().as_uri() + '?mode=ro', uri=True)
    try:  # closed explicitly: an open file cannot be deleted on Windows
        return db.execute('SELECT 1 FROM gpkg_contents WHERE table_name = ?', (layer,)).fetchone() is not None
    finally:
        db.close()


def seven_zip():
    found = shutil.which('7z') or shutil.which('7za')
    if found:
        return found
    default = pathlib.Path(os.environ.get('ProgramFiles', r'C:\Program Files')) / '7-Zip' / '7z.exe'
    if default.exists():
        return str(default)
    raise SystemExit('7-Zip not found: install it, or put 7z on the PATH')


def fetch(zone, projection, edition, downloads, target, slim):
    """Download the archive of a zone and write its layers, slimmed, into target. Returns the layers it does not have."""
    layers = list(slim.KEEP)
    available = editions(zone, projection)
    edition = edition or max(available)
    if edition not in available:
        raise SystemExit(f'No edition {edition} for {zone}, available: {", ".join(sorted(available))}')
    name = available[edition]
    print(f'Archive {name}', flush=True)

    downloads.mkdir(parents=True, exist_ok=True)
    files = parts(name)
    for url, size in files:
        download(url, size, downloads / url.rsplit('/', 1)[1])

    first = downloads / files[0][0].rsplit('/', 1)[1]
    extracted = downloads / ('extracted_' + zone)
    # The FXX archive has one GeoPackage per layer, a department archive one BDT_*.gpkg for all of them.
    # e: no folders, -r: the names match at any depth, -aoa: replace existing files
    command = ([seven_zip(), 'e', str(first), f'-o{extracted}', '-r', '-aoa', '-y']
               + [layer + '.gpkg' for layer in layers] + ['BDT_*.gpkg'])
    print('Extracting ' + ', '.join(layers), flush=True)
    subprocess.run(command, check=True, stdout=subprocess.DEVNULL)

    whole = next(iter(sorted(extracted.glob('BDT_*.gpkg'))), None)
    missing = []
    for layer in layers:
        source = extracted / (layer + '.gpkg')
        if not source.exists():
            source = whole if whole and has_layer(whole, layer) else None
        if source is None:
            missing.append(layer)
            continue
        slim.slim(str(target), layer, str(source))
    return missing


def main():
    args = sys.argv[1:]
    if not args or args[0].startswith('--'):
        raise SystemExit(__doc__)
    territories = tool('territories')
    slim = tool('slim_geopackages')
    code = territories.territory(args)
    data = territories.folder(args[0], code)
    downloads = data / 'bdtopo_download'
    edition = territories.option(args, '--edition')

    if code:
        if '--zone' in args:
            raise SystemExit('--zone and --territory exclude each other')
        frame = territories.OVERSEAS[code]
        missing = []
        # Everything is prepared aside, then swapped in: an interrupted run leaves the files in place alone
        prepared = downloads / 'prepared'
        for zone in frame['zones']:
            folder = prepared / zone
            folder.mkdir(parents=True, exist_ok=True)
            missing.append(set(fetch(zone, frame['bdtopo'], edition, downloads, folder, slim)))
        for layer in slim.KEEP:
            sources = [prepared / zone / (layer + '.gpkg') for zone, absent in zip(frame['zones'], missing) if layer not in absent]
            if sources:
                slim.merge([str(source) for source in sources], layer)
                os.replace(sources[0], data / (layer + '.gpkg'))
        missing = [layer for layer in slim.KEEP if all(layer in absent for absent in missing)]
    else:
        missing = fetch(territories.option(args, '--zone') or 'FXX', 'LAMB93', edition, downloads, data, slim)

    required = [layer for layer in missing if layer not in slim.OPTIONAL]
    if missing:
        print('Not in the archive: ' + ', '.join(missing)
              + ('. The server needs ' + ', '.join(required) + ' to start.' if required else ''), flush=True)

    if '--keep' not in args:
        shutil.rmtree(downloads)
    print(f'BD TOPO ready in {data}. Bump GROUND in CacheLayer (server) so that the tiles are drawn again.', flush=True)


if __name__ == '__main__':
    main()
