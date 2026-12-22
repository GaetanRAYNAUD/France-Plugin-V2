package fr.graynaud.minecraft.francepluginserver.generation.elevation;

import java.io.UncheckedIOException;
import java.awt.Color;
import fr.graynaud.minecraft.francepluginserver.generation.sea.CoastalDemService;
import fr.graynaud.minecraft.francepluginserver.generation.sea.BathymetryService;
import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.CacheLayer;
import fr.graynaud.minecraft.francepluginserver.generation.TileCacheUtils;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.StreamGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.sea.SeaService;
import fr.graynaud.minecraft.francepluginserver.generation.sea.SeaService.Sea;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.Geometry;
import mil.nga.sf.LineString;
import mil.nga.sf.MultiLineString;
import mil.nga.sf.Point;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import java.util.List;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferFloat;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.stream.IntStream;

public class IgnElevationService {

    private static final Random RANDOM = new Random();

    private static final String ROOT_URL = "https://data.geopf.fr/wms-r?FORMAT=image/geotiff&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES=";

    private static final CloseableHttpClient HTTP_CLIENT;

    public static final int FILTER_SIZE = 2;

    /**
     * Half-width in pixels of the window in which flowing water takes its lowest elevation (see {@link #levelWater}).
     */
    private static final int RIVER_WINDOW = 8;

    /**
     * How far the overflow of a river step runs on the lower level: 7 blocks of flowing water, plus one.
     */
    private static final int STEP_REACH = 8;

    /**
     * Most metres a bank is raised to hold flowing water; where the land beside is lower still, the water goes down to it.
     */
    private static final int MAX_BANK_RAISE = 3;

    /**
     * Pixels around a flowing water pixel in which {@link #lowerToBanks} looks for land lower than its level.
     */
    private static final int LOWERING_REACH = 3;

    /**
     * Passes of {@link #lowerToBanks}: the first from the land, the second from the water the first lowered.
     */
    private static final int LOWERING_PASSES = 2;

    /**
     * Extra pixels around the tile in which centre lines are looked for: a pixel takes the level of the nearest one, so
     * the margin must exceed the distance from a shore to the centre line of the widest rivers.
     */
    private static final int RIVER_MARGIN = 300;

    private static final double UNKNOWN_Z = -1000;

    /**
     * Below this, an elevation pixel is the RGE ALTI no-data value (-99999).
     */
    public static final float NO_DATA = -1000;

    private static final int NB_FILTER = (int) Math.pow(2 * FILTER_SIZE + 1, 2);



    private static final PerTerritory<IgnElevationService> INSTANCES = new PerTerritory<>(IgnElevationService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static IgnElevationService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    static {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        // Up to 6 downloads at once: the 2 prefetch threads never hold back the tiles a player is waiting for.
        connectionManager.setMaxTotal(6);
        connectionManager.setDefaultMaxPerRoute(6);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    private final Territory territory;

    private final WaterGeoPackageService water;

    private final StreamGeoPackageService streams;

    /**
     * Elevation (m) in the world model from which the ground of the neighbouring countries is land.
     */
    private static final float ABROAD_SHORE = 0.6f;

    private static final float ABROAD_CANOPY = 20;

    /**
     * No ground of French Guiana reaches it (851 m).
     */
    private static final float MAX_GUIANA_ELEVATION = 1_000;

    /**
     * Pixels spoilt by the interpolation of the WMS around those without data.
     */
    private static final int BORDER_WIDTH = 5;

    private IgnElevationService(Territory territory) {
        this.territory = territory;
        this.water = WaterGeoPackageService.of(territory);
        this.streams = StreamGeoPackageService.of(territory);
    }

    public Path paint(BoundingBox boundingBox) {
        Path cacheFile = CacheLayer.ELEVATION.tile(this.territory, boundingBox, "png");

        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> {
            int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()) + 2 * FILTER_SIZE;
            int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()) + 2 * FILTER_SIZE;

            float[][] data = raw(boundingBox);
            Sea sea = SeaService.of(this.territory).sea(boundingBox, data);

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    // The sea surface is at 0 m (roadmap 5.1). The RGE ALTI has no data far out at sea (-99999): left as it
                    // was, it dropped those columns to the bottom of the world and pulled the shore down when smoothing.
                    if (sea.isSea(x, y) || !(data[y][x] > NO_DATA)) {
                        data[y][x] = 0;
                    }
                }
            }

            // Same extent as the raw data, margin included, so that water pixels line up with elevation pixels.
            // Drawn with the margin of the ground tile, then cut down: Java2D does not always fill the same pixels for a
            // polygon drawn on a canvas shifted by a few pixels, and both tiles must agree on every water pixel.
            WaterGeoPackageService.Surfaces water = this.water.draw(boundingBox, WaterGeoPackageService.DEPTH_MARGIN)
                                                                 .shrink(WaterGeoPackageService.DEPTH_MARGIN - FILTER_SIZE);

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (water.get(x, y) != null) { //Force round elevation for water
                        data[y][x] = (int) data[y][x];
                    }
                }
            }

            //Smoothing
            double[][] smoothed = new double[height][width];
            IntStream.range(FILTER_SIZE, height - FILTER_SIZE).parallel().forEach(y -> {
                for (int x = FILTER_SIZE; x < width - FILTER_SIZE; x++) {
                    double mean;
                    double sum = 0;
                    double sd = 0;

                    for (int a = y - FILTER_SIZE; a <= y + FILTER_SIZE; a++) {
                        for (int b = x - FILTER_SIZE; b <= x + FILTER_SIZE; b++) {
                            sum += data[a][b];
                        }
                    }

                    mean = sum / NB_FILTER;

                    for (int a = y - FILTER_SIZE; a <= y + FILTER_SIZE; a++) {
                        for (int b = x - FILTER_SIZE; b <= x + FILTER_SIZE; b++) {
                            sd += Math.pow((data[a][b] - mean), 2);
                        }
                    }

                    sd /= NB_FILTER;
                    sd = Math.sqrt(sd);

                    double ci = sd / mean;

                    if (ci <= 1) {
                        smoothed[y][x] = mean;
                    } else if (ci >= Math.sqrt(3)) {
                        smoothed[y][x] = data[y][x];
                    } else {
                        double k = Math.exp(-(ci - 1) / (Math.sqrt(3) - ci));
                        smoothed[y][x] = mean * k + data[y][x] * (1 - k);
                    }

                    // Kept to the decimetre: the plugin lays a slab where the ground is half a block higher (roadmap 8.3)
                    smoothed[y][x] = Math.round(smoothed[y][x] * 10) / 10.0;
                }
            });

            levelWater(smoothed, water, riverLevels(boundingBox));
            sinkStreams(smoothed, water, this.streams.draw(boundingBox, FILTER_SIZE));
            levelSea(smoothed, sea);

            BufferedImage image = new BufferedImage(width - FILTER_SIZE * 2, height - FILTER_SIZE * 2, BufferedImage.TYPE_INT_RGB);

            for (int y = FILTER_SIZE; y < height - FILTER_SIZE; y++) {
                for (int x = FILTER_SIZE; x < width - FILTER_SIZE; x++) {
                    double i = smoothed[y][x];

                    i = Math.round(i * 10);

                    if (i >= 0) {
                        image.setRGB(x - FILTER_SIZE, y - FILTER_SIZE, (int) i);
                    } else {
                        image.setRGB(x - FILTER_SIZE, y - FILTER_SIZE, (int) (-i + 1_000_000));
                    }
                }
            }

            ImageIO.write(image, "png", tempFile.toFile());
        });
    }

    /**
     * The RGE ALTI elevation of {@code boundingBox} widened by {@link #FILTER_SIZE} pixels, in metres, rows from the north,
     * downloaded once into {@code cache/elevation_raw/}. Values below {@value #NO_DATA} are the RGE ALTI no-data value
     * (far out at sea). The land of the neighbours of French Guiana is filled in ({@link #fillAbroad}).
     */
    public float[][] raw(BoundingBox boundingBox) throws IOException {
        float[][] data = download(boundingBox);
        if (this.territory == Territory.GUF) {
            fillAbroad(boundingBox, data);
        }
        return data;
    }

    /**
     * Gives Suriname and Brazil, where the RGE ALTI has nothing, the relief of the world model of NOAA (coarse and smooth,
     * {@link CoastalDemService}), so that the forest goes on beyond the border rivers.
     *
     * @return the pixels filled, laid out as the elevation; {@code null} when there is none
     */
    private boolean[][] fillAbroad(BoundingBox boundingBox, float[][] data) throws IOException {
        int height = data.length;
        int width = data[0].length;
        double minX = boundingBox.getMinLongitude() - FILTER_SIZE;
        double maxY = boundingBox.getMaxLatitude() + FILTER_SIZE;
        float[] world = null;
        boolean[][] filled = null;

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (data[y][x] > NO_DATA || !this.territory.isAbroad(minX + x, maxY - y)) {
                    continue;
                }
                if (world == null) {
                    world = BathymetryService.of(this.territory).elevations(boundingBox);
                    CoastalDemService.of(this.territory).overlay(boundingBox, world);
                    filled = new boolean[height][width];
                }
                float metres = world[y * width + x];
                if (metres > ABROAD_SHORE) {
                    // The RGE ALTI follows the top of the canopy there, some 20 m above the world model
                    data[y][x] = metres + Math.min(ABROAD_CANOPY, metres / 2);
                    filled[y][x] = true;
                }
            }
        }
        return filled;
    }

    /**
     * Paints in forest the land of the neighbouring countries, before the layers of the BD TOPO, which stop at the border.
     */
    public void paintAbroad(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        if (this.territory != Territory.GUF) {
            return;
        }
        boolean[][] filled;
        try {
            filled = fillAbroad(boundingBox, download(boundingBox));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (filled == null) {
            return;
        }
        BufferedImage image = graphics.getPolygonImage();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (filled[y + FILTER_SIZE][x + FILTER_SIZE]) {
                    image.setRGB(x, y, Color.GREEN.getRGB());
                }
            }
        }
    }

    private float[][] download(BoundingBox boundingBox) throws IOException {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()) + 2 * FILTER_SIZE;
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()) + 2 * FILTER_SIZE;

        Path rawCacheFile = TileCacheUtils.getOrCreate(
                CacheLayer.ELEVATION_RAW.tile(this.territory, boundingBox, "tif"),
                rawTempFile -> HTTP_CLIENT.execute(new HttpGet(
                        // One pixel per metre: the BBOX spans exactly width × height metres, so that each pixel is sampled at
                        // the centre of its block, like the vector layers drawn with Java2D.
                        ROOT_URL + "&LAYERS=" + this.territory.elevationLayer(boundingBox) + "&CRS=" + this.territory.elevationCrs() + "&WIDTH=" + width + "&HEIGHT=" + height + "&BBOX=" + (boundingBox.getMinLongitude() - FILTER_SIZE) + "," +
                        (boundingBox.getMinLatitude() - FILTER_SIZE) + "," + (boundingBox.getMaxLongitude() + FILTER_SIZE) + "," +
                        (boundingBox.getMaxLatitude() + FILTER_SIZE)), response -> {
                    if (response.getCode() != 200) {
                        throw new IOException("IGN WMS returned HTTP " + response.getCode());
                    }
                    try (OutputStream outputStream = Files.newOutputStream(rawTempFile)) {
                        response.getEntity().writeTo(outputStream);
                    }
                    return null;
                }));

        float[] rawData;
        try (InputStream inputStream = Files.newInputStream(rawCacheFile)) {
            rawData = ((DataBufferFloat) ImageIO.read(inputStream).getRaster().getDataBuffer()).getData();
        }

        float[][] data = new float[height][width];
        for (int y = 0; y < height; y++) {
            System.arraycopy(rawData, y * width, data[y], 0, width);
        }
        if (this.territory == Territory.GUF) {
            trimBorder(data);
        }
        return data;
    }

    /**
     * Clears the pixels next to those without data: the WMS interpolates between the ground and the no-data value there, which
     * gives heights of thousands of metres either way.
     */
    private static void trimBorder(float[][] data) {
        int height = data.length;
        int width = data[0].length;
        boolean[][] missing = new boolean[height][width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                missing[y][x] = !(data[y][x] > NO_DATA && data[y][x] < MAX_GUIANA_ELEVATION);
            }
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean border = missing[y][x] && !(y > 0 && missing[y - 1][x] && y < height - 1 && missing[y + 1][x]
                                                    && x > 0 && missing[y][x - 1] && x < width - 1 && missing[y][x + 1]);
                if (!missing[y][x]) {
                    continue;
                }
                data[y][x] = 10 * NO_DATA;
                if (!border) {
                    continue;
                }
                for (int j = Math.max(0, y - BORDER_WIDTH); j <= Math.min(height - 1, y + BORDER_WIDTH); j++) {
                    for (int i = Math.max(0, x - BORDER_WIDTH); i <= Math.min(width - 1, x + BORDER_WIDTH); i++) {
                        data[j][i] = 10 * NO_DATA;
                    }
                }
            }
        }
    }

    /**
     * Sea pixels at 0 m, whatever the smoothing mixed in, and the land pixels next to the sea at least at 0 m: the sea has a
     * shore on every side instead of spilling onto land below sea level (the foreshore of the RGE ALTI goes down to several
     * metres below 0 at low tide). Only the smoothed area is read and written.
     */
    private static void levelSea(double[][] smoothed, Sea sea) {
        int height = smoothed.length;
        int width = smoothed[0].length;

        for (int y = FILTER_SIZE; y < height - FILTER_SIZE; y++) {
            for (int x = FILTER_SIZE; x < width - FILTER_SIZE; x++) {
                if (sea.isSea(x, y)) {
                    smoothed[y][x] = 0;
                } else if (smoothed[y][x] < 0 && sea.touchesSea(x, y)) {
                    smoothed[y][x] = 0;
                }
            }
        }
    }

    /**
     * Sets the water surface, then raises the land pixels next to water to at least that surface, so that the generated
     * water has a bank on every side instead of spilling out.
     * <ul>
     *     <li>Still water (lake, pond, reservoir, marsh): its flat level.</li>
     *     <li>Flowing water: the Z of the nearest centre line ({@link #riverLevels}), so that the surface only steps down
     *     across the course, the same way in every tile. Without a centre line in reach: the lowest elevation of the
     *     flowing water within {@value #RIVER_WINDOW} pixels. The elevation model itself climbs the bank along the shore
     *     (outline and model do not line up, and smoothing mixes in the land): left as is, the water would sit on the bank
     *     above the river and spill into it.</li>
     * </ul>
     * Only the pixels inside the smoothed area ({@link #FILTER_SIZE} from the edge) are read and written.
     */
    private static void levelWater(double[][] smoothed, WaterGeoPackageService.Surfaces water, double[][] riverLevels) {
        int height = water.height();
        int width = water.width();
        int min = FILTER_SIZE;
        int maxY = height - FILTER_SIZE;
        int maxX = width - FILTER_SIZE;

        // Square-window minimum over flowing water pixels, separable: rows, then columns
        double[][] rowMin = new double[height][width];
        for (int y = min; y < maxY; y++) {
            for (int x = min; x < maxX; x++) {
                double m = Double.POSITIVE_INFINITY;
                for (int b = Math.max(min, x - RIVER_WINDOW); b <= Math.min(maxX - 1, x + RIVER_WINDOW); b++) {
                    if (isFlowing(water.get(b, y))) {
                        m = Math.min(m, smoothed[y][b]);
                    }
                }
                rowMin[y][x] = m;
            }
        }

        double[][] surfaces = new double[height][width];
        for (int y = min; y < maxY; y++) {
            for (int x = min; x < maxX; x++) {
                WaterGeoPackageService.Surface surface = water.get(x, y);

                if (surface == null) {
                    surfaces[y][x] = Double.NaN;
                } else if (surface.level() != null) {
                    surfaces[y][x] = surface.level() / 10.0;
                } else if (!Double.isNaN(riverLevels[y][x])) {
                    surfaces[y][x] = Math.round(riverLevels[y][x]);
                } else {
                    double m = Double.POSITIVE_INFINITY;
                    for (int a = Math.max(min, y - RIVER_WINDOW); a <= Math.min(maxY - 1, y + RIVER_WINDOW); a++) {
                        m = Math.min(m, rowMin[a][x]);
                    }
                    surfaces[y][x] = Math.round(m); // Water surfaces stay on whole metres
                }

            }
        }

        lowerToBanks(smoothed, water, surfaces, min, maxX, maxY);

        double[][] higherNear = maxNear(surfaces, min, maxX, maxY);

        for (int y = min; y < maxY; y++) {
            for (int x = min; x < maxX; x++) {
                double level = surfaces[y][x];

                if (Double.isNaN(level)) {
                    continue;
                }

                smoothed[y][x] = level;

                // Below a step, the water of the higher level runs out one block above this surface for up to 7 blocks
                // (roadmap 6.4): the bank there is one block higher, so that it stays in the bed.
                double bank = higherNear[y][x] > level ? level + 1 : level;

                for (int a = Math.max(min, y - 1); a <= Math.min(maxY - 1, y + 1); a++) {
                    for (int b = Math.max(min, x - 1); b <= Math.min(maxX - 1, x + 1); b++) {
                        if (Double.isNaN(surfaces[a][b]) && smoothed[a][b] < bank) {
                            smoothed[a][b] = bank;
                        }
                    }
                }
            }
        }
    }

    /**
     * Highest water surface within {@value #STEP_REACH} pixels of each pixel (square window, separable), -∞ without water.
     */
    private static double[][] maxNear(double[][] surfaces, int min, int maxX, int maxY) {
        int height = surfaces.length;
        int width = surfaces[0].length;
        double[][] rows = new double[height][width];
        for (int y = min; y < maxY; y++) {
            for (int x = min; x < maxX; x++) {
                double m = Double.NEGATIVE_INFINITY;
                for (int b = Math.max(min, x - STEP_REACH); b <= Math.min(maxX - 1, x + STEP_REACH); b++) {
                    if (!Double.isNaN(surfaces[y][b])) {
                        m = Math.max(m, surfaces[y][b]);
                    }
                }
                rows[y][x] = m;
            }
        }

        double[][] near = new double[height][width];
        for (int y = min; y < maxY; y++) {
            for (int x = min; x < maxX; x++) {
                double m = Double.NEGATIVE_INFINITY;
                for (int a = Math.max(min, y - STEP_REACH); a <= Math.min(maxY - 1, y + STEP_REACH); a++) {
                    m = Math.max(m, rows[a][x]);
                }
                near[y][x] = m;
            }
        }
        return near;
    }

    /**
     * Where the outline strays from the valley of the elevation model (a stream across a slope, a waterfall), the flowing
     * level can lie metres above the land beside it: the water goes down to the lowest land within
     * {@value #LOWERING_REACH} pixels, rather than being held up by a wall of raised bank. The reach takes in the whole
     * width of a stream; a second pass also takes the water lowered by the first one, for the middle of a wider bed. No
     * more passes: spread from water to water, the lowering would carry a waterfall up the whole river above it. A lower bank of up to {@value #MAX_BANK_RAISE} m (flat plains, quays) is still
     * raised, so that wide rivers do not step down at their edges.
     */
    private static void lowerToBanks(double[][] smoothed, WaterGeoPackageService.Surfaces water, double[][] surfaces, int min, int maxX, int maxY) {
        boolean[][] down = new boolean[surfaces.length][surfaces[0].length];
        for (int pass = 0; pass < LOWERING_PASSES; pass++) {
            double[][] lowered = new double[surfaces.length][];
            boolean[][] nowDown = new boolean[surfaces.length][surfaces[0].length];
            for (int y = min; y < maxY; y++) {
                lowered[y] = surfaces[y].clone();
                for (int x = min; x < maxX; x++) {
                    if (!isFlowing(water.get(x, y))) {
                        continue;
                    }

                    double low = Double.POSITIVE_INFINITY;
                    for (int a = Math.max(min, y - LOWERING_REACH); a <= Math.min(maxY - 1, y + LOWERING_REACH); a++) {
                        for (int b = Math.max(min, x - LOWERING_REACH); b <= Math.min(maxX - 1, x + LOWERING_REACH); b++) {
                            if (Double.isNaN(surfaces[a][b])) {
                                low = Math.min(low, smoothed[a][b]);
                            } else if (down[a][b]) {
                                low = Math.min(low, surfaces[a][b]);
                            }
                        }
                    }

                    if (low < surfaces[y][x] - MAX_BANK_RAISE) {
                        lowered[y][x] = Math.floor(low);
                        nowDown[y][x] = true;
                    }
                }
            }
            for (int y = min; y < maxY; y++) {
                surfaces[y] = lowered[y];
                for (int x = min; x < maxX; x++) {
                    down[y][x] |= nowDown[y][x];
                }
            }
        }
    }

    private static boolean isFlowing(WaterGeoPackageService.Surface surface) {
        return surface != null && surface.level() == null;
    }

    /**
     * Lowers each stream pixel (outside the water surfaces) to its lowest neighbour outside the water surfaces: streams
     * follow the elevation model, which on a slope leaves land beside them lower than the water, and the water would spill
     * onto it. Stream neighbours count too, so that a whole stream steps down
     * with its banks.
     */
    private static void sinkStreams(double[][] smoothed, WaterGeoPackageService.Surfaces water, boolean[][] streams) {
        int maxY = water.height() - FILTER_SIZE;
        int maxX = water.width() - FILTER_SIZE;
        double[][] sunk = new double[smoothed.length][];

        for (int y = 0; y < smoothed.length; y++) {
            sunk[y] = smoothed[y].clone();
        }

        for (int y = FILTER_SIZE; y < maxY; y++) {
            for (int x = FILTER_SIZE; x < maxX; x++) {
                if (!streams[y][x] || water.get(x, y) != null) {
                    continue;
                }

                double level = smoothed[y][x];
                int[][] neighbours = {{y - 1, x}, {y + 1, x}, {y, x - 1}, {y, x + 1}};

                for (int[] n : neighbours) {
                    int a = n[0];
                    int b = n[1];

                    if (a >= FILTER_SIZE && a < maxY && b >= FILTER_SIZE && b < maxX && water.get(b, a) == null) {
                        level = Math.min(level, smoothed[a][b]);
                    }
                }

                sunk[y][x] = level;
            }
        }

        for (int y = 0; y < smoothed.length; y++) {
            smoothed[y] = sunk[y];
        }
    }

    /**
     * Water level (metres) of each flowing water pixel, on the extent of the raw data: the Z of the nearest centre line
     * point, nearest along the water (chamfer 3-4 propagation through flowing water pixels only, so a river never takes
     * the level of another one across the land). Centre line Z is interpolated between vertices. {@code NaN} where no
     * centre line is in reach.
     */
    private double[][] riverLevels(BoundingBox boundingBox) {
        WaterGeoPackageService.Surfaces water = this.water.draw(boundingBox, RIVER_MARGIN);
        int width = water.width();
        int height = water.height();
        BoundingBox area = new BoundingBox(boundingBox.getMinLongitude() - RIVER_MARGIN, boundingBox.getMinLatitude() - RIVER_MARGIN,
                                           boundingBox.getMaxLongitude() + RIVER_MARGIN, boundingBox.getMaxLatitude() + RIVER_MARGIN);
        int infinity = Integer.MAX_VALUE / 2;
        int[] distances = new int[width * height];
        double[] levels = new double[width * height];
        java.util.Arrays.fill(distances, infinity);
        java.util.Arrays.fill(levels, Double.NaN);

        for (FeatureRow row : this.streams.centerLines(area)) {
            GeoPackageGeometryData geometryData = row.getGeometry();
            Geometry geometry = geometryData == null ? null : geometryData.getGeometry();
            List<LineString> lines = geometry instanceof LineString line ? List.of(line)
                                     : geometry instanceof MultiLineString multiLine ? multiLine.getLineStrings() : List.of();

            for (LineString line : lines) {
                List<Point> points = line.getPoints();

                for (int i = 1; i < points.size(); i++) {
                    Point from = points.get(i - 1);
                    Point to = points.get(i);

                    if (from.getZ() == null || to.getZ() == null || from.getZ() <= UNKNOWN_Z || to.getZ() <= UNKNOWN_Z) {
                        continue;
                    }

                    double x0 = GeopackageUtils.getXPixel(area, from.getX());
                    double y0 = GeopackageUtils.getYPixel(area, from.getY());
                    double x1 = GeopackageUtils.getXPixel(area, to.getX());
                    double y1 = GeopackageUtils.getYPixel(area, to.getY());
                    int steps = (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0))) + 1;

                    for (int s = 0; s <= steps; s++) {
                        double t = (double) s / steps;
                        int x = (int) Math.floor(x0 + (x1 - x0) * t);
                        int y = (int) Math.floor(y0 + (y1 - y0) * t);

                        if (x >= 0 && x < width && y >= 0 && y < height && isFlowing(water.get(x, y))) {
                            distances[y * width + x] = 0;
                            levels[y * width + x] = from.getZ() + (to.getZ() - from.getZ()) * t;
                        }
                    }
                }
            }
        }

        int[] dx = {-1, 0, 1, -1};
        int[] dy = {-1, -1, -1, 0};
        int[] cost = {4, 3, 4, 3};

        for (int pass = 0; pass < 2; pass++) {
            int sign = pass == 0 ? 1 : -1;

            for (int k = 0; k < width * height; k++) {
                int index = pass == 0 ? k : width * height - 1 - k;
                int x = index % width;
                int y = index / width;

                if (distances[index] == 0 || !isFlowing(water.get(x, y))) {
                    continue;
                }

                for (int n = 0; n < 4; n++) {
                    int nx = x + sign * dx[n];
                    int ny = y + sign * dy[n];

                    if (nx >= 0 && nx < width && ny >= 0 && ny < height) {
                        int neighbour = ny * width + nx;
                        if (distances[neighbour] + cost[n] < distances[index]) {
                            distances[index] = distances[neighbour] + cost[n];
                            levels[index] = levels[neighbour];
                        }
                    }
                }
            }
        }

        int offset = RIVER_MARGIN - FILTER_SIZE;
        int rawWidth = width - 2 * offset;
        int rawHeight = height - 2 * offset;
        double[][] result = new double[rawHeight][rawWidth];

        for (int y = 0; y < rawHeight; y++) {
            for (int x = 0; x < rawWidth; x++) {
                result[y][x] = levels[(y + offset) * width + x + offset];
            }
        }

        return result;
    }
}
