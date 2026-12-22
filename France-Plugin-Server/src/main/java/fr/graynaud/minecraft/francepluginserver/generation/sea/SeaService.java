package fr.graynaud.minecraft.francepluginserver.generation.sea;

import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.VegetationGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.PointGeoPackageService;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.Geometry;
import mil.nga.sf.LineString;
import mil.nga.sf.MultiLineString;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The sea (roadmap 5.1, 5.3, 5.4): which pixels are sea, and how deep.
 * <p>
 * Neither the RGE ALTI nor the BD TOPO has a sea polygon. The RGE ALTI has no data far out at sea, but near the coast it
 * holds the sea surface or the foreshore at low tide (-1 to 0 m in the Camargue), and the coastline of the BD TOPO
 * ({@code limite_terre_mer}) is a set of lines with land on either side. So the sea is filled from the open sea: it starts
 * from the pixels that are certainly sea (no RGE ALTI data, or an EMODnet depth of {@value #OPEN_SEA} m or more) and spreads
 * to the neighbouring pixels at most {@value #LOW} m high in the RGE ALTI, without crossing the high-water line nor the
 * transverse limit of the sea at the mouth of the estuaries. Polders below sea level stay dry: no open sea reaches them.
 * <p>
 * Depth: the EMODnet bathymetry, or the RGE ALTI when it is deeper (the foreshore). The world has only 64 blocks below sea
 * level, so the depth is real down to {@value #REAL_DEPTH} m, then squeezed more and more down to {@value #MAX_BLOCKS}
 * blocks ({@link #blocks}).
 * <p>
 * Ground pixels: R = 0, G = {@link #SEA_GREEN}, B = depth in blocks + 1, below a surface at 0 m. Reefs ({@code Récif}
 * points of {@code detail_orographique}) are rocks just out of the water, sand banks ({@code Banc} points of
 * {@code detail_hydrographique}) a shallow of one block.
 */
public final class SeaService {

    /**
     * Green channel of a sea pixel. Red stays 0 and blue is depth + 1, as for inland water. Must match the plugin's
     * {@code GroundService.SEA_GREEN}.
     */
    public static final int SEA_GREEN = 2;

    /**
     * EMODnet elevation (m) at or below which a pixel is open sea: deep enough for the coarse EMODnet grid (115 m) not to
     * mistake a low shore or a polder for the sea.
     */
    static final double OPEN_SEA = -5;

    /**
     * Highest RGE ALTI elevation (m) the sea spreads to.
     */
    static final double LOW = 0.5;

    /**
     * Elevation (m) of the SHOM coastal model from which a pixel is surely under water (roadmap 5.2): a metre below mean
     * sea level, beyond the small offset between its reference and the RGE ALTI's.
     */
    static final double SURVEYED_SEA = -1;

    /**
     * Highest RGE ALTI elevation (m) that the coastal model may put under water: the top of a tidal sand bank, never a
     * dune.
     */
    static final double MOVED_BANK = 5;

    /**
     * Depth (m) kept as it is.
     */
    static final double REAL_DEPTH = 20;

    /**
     * Deepest sea bed in blocks: 60 blocks below the surface, above the bedrock 64 blocks down.
     */
    static final int MAX_BLOCKS = 60;

    /**
     * How fast the depth is squeezed below {@link #REAL_DEPTH}: 100 m deep gives 37 blocks, 200 m 48 blocks.
     */
    private static final double SQUEEZE = 150;

    private static final int REEF_RADIUS = 2;

    private static final int BANK_RADIUS = 6;

    /**
     * Ground colour of a reef: rock. Must match the plugin's {@code GroundService.ROCHER_COLOR}.
     */
    private static final Color REEF_COLOR = Color.DARK_GRAY;

    private static final String COAST_WHERE = "niveau = 'Plus hautes eaux' OR type_de_limite = 'Limite transversale de la mer'";

    private static final int MARGIN = IgnElevationService.FILTER_SIZE;

    private static final int OFFSET = 256 * 256 * 256;

    private final FeatureIndexManager coast;

    private final PointGeoPackageService reefs;

    private final PointGeoPackageService banks;

    /**
     * Sea pixels and their depth in blocks over a tile widened by {@link IgnElevationService#FILTER_SIZE} pixels, row-major
     * from the north-west corner.
     */
    public record Sea(boolean[] sea, int[] blocks, int width, int height) {

        public boolean isSea(int x, int y) {
            return this.sea[y * this.width + x];
        }

        public int blocks(int x, int y) {
            return this.blocks[y * this.width + x];
        }

        /**
         * Whether one of the 8 neighbours is sea.
         */
        public boolean touchesSea(int x, int y) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx;
                    int ny = y + dy;
                    if ((dx != 0 || dy != 0) && nx >= 0 && ny >= 0 && nx < this.width && ny < this.height && isSea(nx, ny)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static final PerTerritory<SeaService> INSTANCES = new PerTerritory<>(SeaService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static SeaService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private SeaService(Territory territory) {
        this.territory = territory;
        this.reefs = new PointGeoPackageService(territory, "detail_orographique", Set.of("Récif"));
        this.banks = new PointGeoPackageService(territory, "detail_hydrographique", Set.of("Banc"));
        GeoPackage geoPackage = GeoPackageManager.open(false, DataPaths.getDataPath(territory).resolve("limite_terre_mer.gpkg").toFile());
        this.coast = new FeatureIndexManager(geoPackage, geoPackage.getFeatureDao("limite_terre_mer"), false);
        this.coast.index(FeatureIndexType.RTREE);
    }

    /**
     * Depth in blocks of a sea {@code depth} metres deep, at least 1.
     */
    static int blocks(double depth) {
        double squeezed = depth <= REAL_DEPTH ? depth : REAL_DEPTH + (MAX_BLOCKS - REAL_DEPTH) * (1 - Math.exp(-(depth - REAL_DEPTH) / SQUEEZE));
        return (int) Math.clamp(Math.round(squeezed), 1, MAX_BLOCKS);
    }

    /**
     * @param elevation the RGE ALTI of the tile and its margin ({@link IgnElevationService#raw})
     */
    public Sea sea(BoundingBox boundingBox, float[][] elevation) throws IOException {
        int height = elevation.length;
        int width = elevation[0].length;
        BoundingBox area = new BoundingBox(boundingBox.getMinLongitude() - MARGIN, boundingBox.getMinLatitude() - MARGIN,
                                           boundingBox.getMaxLongitude() + MARGIN, boundingBox.getMaxLatitude() + MARGIN);

        // Inland, nothing is low enough to be sea: no bathymetry to download
        boolean anyLow = false;
        for (int y = 0; y < height && !anyLow; y++) {
            for (int x = 0; x < width; x++) {
                if (!(elevation[y][x] > LOW)) {
                    anyLow = true;
                    break;
                }
            }
        }
        if (!anyLow) {
            return new Sea(new boolean[width * height], new int[width * height], width, height);
        }

        float[] bathymetry = BathymetryService.of(this.territory).elevations(boundingBox);
        boolean[] measured = CoastalDemService.of(this.territory).overlay(boundingBox, bathymetry);
        boolean[] coastline = coastline(area, width, height);
        boolean[] green = this.territory == Territory.FXX ? new boolean[width * height] : green(area, width, height);

        boolean[] low = new boolean[width * height];
        boolean[] moved = new boolean[width * height];
        boolean[] sea = new boolean[width * height];
        int[] queue = new int[width * height];
        int head = 0;
        int tail = 0;

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                float rge = elevation[y][x];
                boolean noData = !(rge > IgnElevationService.NO_DATA);
                // A bank of the RGE ALTI that the SHOM coastal model finds under water has moved since (Arcachon passes)
                // (metropolitan France only: overseas the model has cells of 100 m, too coarse to judge a bank)
                moved[i] = this.territory == Territory.FXX && measured != null && measured[i] && bathymetry[i] <= SURVEYED_SEA && rge <= MOVED_BANK;
                low[i] = !coastline[i] && !green[i] && (noData || rge <= LOW || moved[i]);
                // Overseas a whole tile can lie in a lagoon a metre or two deep, without any open sea to start from. No polder there:
                // ground that low is the bed of the sea
                boolean lagoon = this.territory != Territory.FXX && rge <= SURVEYED_SEA && bathymetry[i] <= 0
                                 || this.territory == Territory.SPM && isFlat(elevation, x, y)
                                 // The mouths of the great rivers of French Guiana, at exactly 0 m over whole tiles
                                 || this.territory == Territory.GUF && rge == 0 && isFlat(elevation, x, y);
                // Without EMODnet, the cells of 100 m of the SHOM model reach over the shore: not enough to call low ground sea
                boolean openSea = bathymetry[i] <= OPEN_SEA && (this.territory.hasEmodnet() || rge < 0);
                if (low[i] && (noData || openSea || lagoon)) {
                    sea[i] = true;
                    queue[tail++] = i;
                }
            }
        }

        while (head < tail) {
            int i = queue[head++];
            int x = i % width;
            int y = i / width;
            for (int n : new int[]{x > 0 ? i - 1 : -1, x < width - 1 ? i + 1 : -1, y > 0 ? i - width : -1, y < height - 1 ? i + width : -1}) {
                if (n >= 0 && low[n] && !sea[n]) {
                    sea[n] = true;
                    queue[tail++] = n;
                }
            }
        }

        // The coastline itself: sea where it is low and next to the sea, so that no strip of land is left along it
        boolean[] line = new boolean[width * height];
        for (int i = 0; i < sea.length; i++) {
            int x = i % width;
            int y = i / width;
            float rge = elevation[y][x];
            if (coastline[i] && !green[i] && (!(rge > IgnElevationService.NO_DATA) || rge <= LOW || moved[i])) {
                for (int n : new int[]{x > 0 ? i - 1 : -1, x < width - 1 ? i + 1 : -1, y > 0 ? i - width : -1, y < height - 1 ? i + width : -1}) {
                    if (n >= 0 && sea[n]) {
                        line[i] = true;
                        break;
                    }
                }
            }
        }

        int[] blocks = new int[width * height];
        for (int i = 0; i < sea.length; i++) {
            sea[i] |= line[i];
            if (sea[i]) {
                float rge = elevation[i / width][i % width];
                // Overseas the RGE ALTI holds the lidar of the lagoons, to the metre: the coarse grid (100 m) would cut steps in it
                boolean surveyed = this.territory != Territory.FXX && rge > IgnElevationService.NO_DATA && rge < 0;
                double depth = surveyed ? -rge : Math.max(-bathymetry[i], rge > IgnElevationService.NO_DATA ? -rge : 0);
                blocks[i] = blocks(depth);
            }
        }

        return new Sea(sea, blocks, width, height);
    }

    /**
     * The sea of a tile, from its RGE ALTI.
     */
    public Sea sea(BoundingBox boundingBox) throws IOException {
        return sea(boundingBox, IgnElevationService.of(this.territory).raw(boundingBox));
    }

    /**
     * Paints the sea of a tile on the polygon layer of its ground: over the inland water (an estuary drawn out at sea
     * becomes sea), under the foreshore (painted afterwards, it stays sand).
     */
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        Sea sea;
        try {
            sea = sea(boundingBox);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        int width = sea.width() - 2 * MARGIN;
        int height = sea.height() - 2 * MARGIN;
        int[] pixels = new int[width * height];

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (sea.isSea(x + MARGIN, y + MARGIN)) {
                    pixels[y * width + x] = (SEA_GREEN << 8) + sea.blocks(x + MARGIN, y + MARGIN) + 1 - OFFSET;
                }
            }
        }

        // Sand banks: one block deep; reefs: rock at the surface. Only on the sea.
        for (double[] bank : this.banks.points(boundingBox)) {
            disc(boundingBox, sea, pixels, width, height, bank, BANK_RADIUS, (SEA_GREEN << 8) + 2 - OFFSET);
        }
        for (double[] reef : this.reefs.points(boundingBox)) {
            disc(boundingBox, sea, pixels, width, height, reef, REEF_RADIUS, REEF_COLOR.getRGB());
        }

        // Streams are drawn on the line layer, above the polygons: cleared at sea, where they would dig a trench
        BufferedImage polygons = graphics.getPolygonImage();
        BufferedImage lines = graphics.getLineImage();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (pixels[y * width + x] != 0) {
                    polygons.setRGB(x, y, pixels[y * width + x]);
                    lines.setRGB(x, y, 0);
                }
            }
        }
    }

    private static void disc(BoundingBox boundingBox, Sea sea, int[] pixels, int width, int height, double[] point, int radius, int argb) {
        int cx = (int) Math.floor(GeopackageUtils.getXPixel(boundingBox, point[0]));
        int cy = (int) Math.floor(GeopackageUtils.getYPixel(boundingBox, point[1]));

        for (int y = Math.max(0, cy - radius); y <= Math.min(height - 1, cy + radius); y++) {
            for (int x = Math.max(0, cx - radius); x <= Math.min(width - 1, cx + radius); x++) {
                int dx = x - cx;
                int dy = y - cy;
                if (dx * dx + dy * dy <= radius * radius && sea.isSea(x + MARGIN, y + MARGIN)) {
                    pixels[y * width + x] = argb;
                }
            }
        }
    }

    /**
     * Whether the elevation is exactly the same all around: the RGE ALTI of Saint-Pierre-et-Miquelon draws the sea that way, at
     * 0 or 0.3 m, harbours included.
     */
    private static boolean isFlat(float[][] elevation, int x, int y) {
        float rge = elevation[y][x];
        for (int step = 2; step <= 8; step += 3) {
            if (x < step || y < step || x + step >= elevation[0].length || y + step >= elevation.length || elevation[y][x - step] != rge
                || elevation[y][x + step] != rge || elevation[y - step][x] != rge || elevation[y + step][x] != rge) {
                return false;
            }
        }
        return true;
    }

    /**
     * Overseas: the mangroves and the other vegetated ground. They lie at the level of the sea, which would drown them, and the
     * coastline of the BD TOPO does not go around the mangroves.
     */
    private boolean[] green(BoundingBox area, int width, int height) {
        FeatureTileGraphics graphics = new FeatureTileGraphics(width, height);
        VegetationGeoPackageService.of(this.territory).paintCover(area, graphics);
        WaterGeoPackageService.of(this.territory).paintMangroves(area, graphics);
        BufferedImage image = graphics.createImage();
        graphics.dispose();

        boolean[] green = new boolean[width * height];
        if (image != null) {
            int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
            for (int i = 0; i < pixels.length; i++) {
                green[i] = pixels[i] >>> 24 != 0;
            }
        }
        return green;
    }

    /**
     * The high-water line and the transverse limits of the sea, drawn 2 pixels wide (no gap for the sea to slip through on
     * a diagonal).
     */
    private boolean[] coastline(BoundingBox area, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.setStroke(new BasicStroke(2));

        FeatureIndexResults results = this.coast.query(true, area, COAST_WHERE);
        try {
            for (FeatureRow row : results) {
                GeoPackageGeometryData geometryData = row.getGeometry();
                Geometry geometry = geometryData == null ? null : geometryData.getGeometry();
                List<LineString> lines = new ArrayList<>();
                if (geometry instanceof LineString lineString) {
                    lines.add(lineString);
                } else if (geometry instanceof MultiLineString multiLineString) {
                    lines.addAll(multiLineString.getLineStrings());
                }
                for (LineString lineString : lines) {
                    Path2D.Double path = GeopackageUtils.getPath(area, lineString);
                    if (path != null) {
                        graphics.draw(path);
                    }
                }
            }
        } finally {
            results.close();
            graphics.dispose();
        }

        boolean[] coastline = new boolean[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                coastline[y * width + x] = (image.getRGB(x, y) & 0xFFFFFF) != 0;
            }
        }
        return coastline;
    }
}
