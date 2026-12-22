"""The overseas territories, shared by the download tools (docs/dom-tom.md). Not a script.

The codes, the projections and the frames are those of the two Territory enums (plugin and server). The data of a
territory goes to <data folder>/<code>/, next to that of metropolitan France, which stays in <data folder> itself.
"""
import importlib.util
import math
import pathlib

# epsg: projection of the frame; meridian, south: its UTM zone; center, half: frame in metres;
# zones: departments of the BD TOPO; bdtopo: projection in the names of its archives
OVERSEAS = {
    'SPM': {'epsg': 4467, 'meridian': -57, 'south': False, 'center': (555_000, 5_199_000), 'half': (51_200, 51_200),
            'zones': ['D975'], 'bdtopo': 'RGSPM06U21'},
    'ANT': {'epsg': 5490, 'meridian': -63, 'south': False, 'center': (610_000, 1_798_000), 'half': (160_000, 240_000),
            'zones': ['D971', 'D972', 'D977', 'D978'], 'bdtopo': 'RGAF09UTM20'},
    'GUF': {'epsg': 2972, 'meridian': -51, 'south': False, 'center': (265_000, 440_000), 'half': (200_000, 230_000),
            'zones': ['D973'], 'bdtopo': 'UTM22RGFG95'},
    'MYT': {'epsg': 4471, 'meridian': 45, 'south': True, 'center': (516_000, 8_585_000), 'half': (51_200, 51_200),
            'zones': ['D976'], 'bdtopo': 'RGM04UTM38S'},
    'REU': {'epsg': 2975, 'meridian': 57, 'south': True, 'center': (347_000, 7_663_000), 'half': (51_200, 51_200),
            'zones': ['D974'], 'bdtopo': 'RGR92UTM40S'},
}


def option(args, name):
    """Value of an option of the command line, None without it."""
    if name not in args:
        return None
    index = args.index(name) + 1
    if index >= len(args) or args[index].startswith('--'):
        raise SystemExit(f'{name} needs a value')
    return args[index]


def territory(args):
    """Overseas code of --territory, None for metropolitan France."""
    code = option(args, '--territory')
    if code is None or code == 'FXX':
        return None
    if code not in OVERSEAS:
        raise SystemExit(f'Unknown territory {code}, known: FXX, {", ".join(OVERSEAS)}')
    return code


def folder(data, code):
    """Data folder of a territory, created if needed."""
    path = pathlib.Path(data) / code if code else pathlib.Path(data)
    path.mkdir(parents=True, exist_ok=True)
    return path


def utm(code, lat, lon):
    """WGS 84 degrees to the UTM metres of the territory (Krüger series, GRS 80 ellipsoid)."""
    frame = OVERSEAS[code]
    f = 1 / 298.257222101
    n = f / (2 - f)
    a = 6378137 / (1 + n) * (1 + n ** 2 / 4 + n ** 4 / 64)
    alpha = (n / 2 - 2 * n ** 2 / 3 + 5 * n ** 3 / 16, 13 * n ** 2 / 48 - 3 * n ** 3 / 5, 61 * n ** 3 / 240)
    phi, lam = math.radians(lat), math.radians(lon - frame['meridian'])
    c = 2 * math.sqrt(n) / (1 + n)
    t = math.sinh(math.atanh(math.sin(phi)) - c * math.atanh(c * math.sin(phi)))
    xi, eta = math.atan2(t, math.cos(lam)), math.atanh(math.sin(lam) / math.sqrt(1 + t * t))
    x = eta + sum(k * math.cos(2 * j * xi) * math.sinh(2 * j * eta) for j, k in enumerate(alpha, 1))
    y = xi + sum(k * math.sin(2 * j * xi) * math.cosh(2 * j * eta) for j, k in enumerate(alpha, 1))
    return 500_000 + 0.9996 * a * x, (10_000_000 if frame['south'] else 0) + 0.9996 * a * y


def inside(code, x, y, margin=0):
    frame = OVERSEAS[code]
    return (abs(x - frame['center'][0]) <= frame['half'][0] + margin
            and abs(y - frame['center'][1]) <= frame['half'][1] + margin)
