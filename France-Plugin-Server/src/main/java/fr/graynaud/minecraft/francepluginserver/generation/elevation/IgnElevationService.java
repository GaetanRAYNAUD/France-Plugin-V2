package fr.graynaud.minecraft.francepluginserver.generation.elevation;

import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.TileCacheUtils;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.StreamGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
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

    private static IgnElevationService INSTANCE;

    private static final String ROOT_URL =
            "https://data.geopf.fr/wms-r?LAYERS=RGEALTI-MNT_PYR-ZIP_FXX_LAMB93_WMS&FORMAT=image/geotiff&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES=&CRS=IGNF:LAMB93&WIDTH=";

    private static final CloseableHttpClient HTTP_CLIENT;

    private static final WaterGeoPackageService WATER_SERVICE = WaterGeoPackageService.getInstance();

    private static final StreamGeoPackageService STREAM_SERVICE = StreamGeoPackageService.getInstance();

    private static final int FILTER_SIZE = 2;

    /**
     * Half-width in pixels of the window in which flowing water takes its lowest elevation (see {@link #levelWater}).
     */
    private static final int RIVER_WINDOW = 8;

    private static final int NB_FILTER = (int) Math.pow(2 * FILTER_SIZE + 1, 2);

    private final Path cache;

    private final Path rawCache;

    public static IgnElevationService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new IgnElevationService();
        }

        return INSTANCE;
    }

    static {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        // Up to 6 downloads at once: the 2 prefetch threads never hold back the tiles a player is waiting for.
        connectionManager.setMaxTotal(6);
        connectionManager.setDefaultMaxPerRoute(6);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    private IgnElevationService() {
        this.cache = Main.getCachePath().resolve("elevation");
        this.rawCache = Main.getCachePath().resolve("elevation_raw");
        try {
            Files.createDirectories(this.rawCache);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public Path paint(BoundingBox boundingBox) {
        Path cacheFile = this.cache.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".png");

        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> {
            int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()) + 2 * FILTER_SIZE;
            int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()) + 2 * FILTER_SIZE;

            Path rawCacheFile = TileCacheUtils.getOrCreate(
                    this.rawCache.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".tif"),
                    rawTempFile -> HTTP_CLIENT.execute(new HttpGet(
                            ROOT_URL + width + "&HEIGHT=" + height + "&BBOX=" + (boundingBox.getMinLongitude() - FILTER_SIZE - 0.5) + "," +
                            (boundingBox.getMinLatitude() - FILTER_SIZE - 0.5) + "," + (boundingBox.getMaxLongitude() + FILTER_SIZE + 0.5) + "," +
                            (boundingBox.getMaxLatitude() + FILTER_SIZE + 0.5)), response -> {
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

            // Same extent as the raw data, margin included, so that water pixels line up with elevation pixels.
            WaterGeoPackageService.Surfaces water = WATER_SERVICE.draw(boundingBox, FILTER_SIZE);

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

                    smoothed[y][x] = Math.round(smoothed[y][x]);
                }
            });

            levelWater(smoothed, water);
            sinkStreams(smoothed, water, streams(boundingBox, width, height));

            BufferedImage image = new BufferedImage(width - FILTER_SIZE * 2, height - FILTER_SIZE * 2, BufferedImage.TYPE_INT_RGB);

            for (int y = FILTER_SIZE; y < height - FILTER_SIZE; y++) {
                for (int x = FILTER_SIZE; x < width - FILTER_SIZE; x++) {
                    double i = smoothed[y][x];

                    i = (int) (i * 10);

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
     * Sets the water surface, then raises the land pixels next to water to at least that surface, so that the generated
     * water has a bank on every side instead of spilling out.
     * <ul>
     *     <li>Still water (lake, pond, reservoir, marsh): its flat level.</li>
     *     <li>Flowing water: the lowest elevation of the flowing water within {@value #RIVER_WINDOW} pixels. Along the
     *     shore the elevation model climbs the bank (outline and model do not line up, and smoothing mixes in the land):
     *     left as is, the water would sit on the bank above the river and spill into it.</li>
     * </ul>
     * Only the pixels inside the smoothed area ({@link #FILTER_SIZE} from the edge) are read and written.
     */
    private static void levelWater(double[][] smoothed, WaterGeoPackageService.Surfaces water) {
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
                } else {
                    double m = Double.POSITIVE_INFINITY;
                    for (int a = Math.max(min, y - RIVER_WINDOW); a <= Math.min(maxY - 1, y + RIVER_WINDOW); a++) {
                        m = Math.min(m, rowMin[a][x]);
                    }
                    surfaces[y][x] = m;
                }
            }
        }

        for (int y = min; y < maxY; y++) {
            for (int x = min; x < maxX; x++) {
                double level = surfaces[y][x];

                if (Double.isNaN(level)) {
                    continue;
                }

                smoothed[y][x] = level;

                for (int a = Math.max(min, y - 1); a <= Math.min(maxY - 1, y + 1); a++) {
                    for (int b = Math.max(min, x - 1); b <= Math.min(maxX - 1, x + 1); b++) {
                        if (Double.isNaN(surfaces[a][b]) && smoothed[a][b] < level) {
                            smoothed[a][b] = level;
                        }
                    }
                }
            }
        }
    }

    private static boolean isFlowing(WaterGeoPackageService.Surface surface) {
        return surface != null && surface.level() == null;
    }

    /**
     * Pixels of the streams drawn in the ground tile, on the same extent as the raw data (margin included).
     */
    private static boolean[][] streams(BoundingBox boundingBox, int width, int height) {
        BoundingBox rawBoundingBox = new BoundingBox(boundingBox.getMinLongitude() - FILTER_SIZE, boundingBox.getMinLatitude() - FILTER_SIZE,
                                                     boundingBox.getMaxLongitude() + FILTER_SIZE, boundingBox.getMaxLatitude() + FILTER_SIZE);
        FeatureTileGraphics graphics = new FeatureTileGraphics(width, height);
        STREAM_SERVICE.paint(rawBoundingBox, graphics);
        BufferedImage image = graphics.createImage();
        graphics.dispose();

        boolean[][] streams = new boolean[height][width];
        if (image != null) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    streams[y][x] = (image.getRGB(x, y) >>> 24) != 0;
                }
            }
        }

        return streams;
    }

    /**
     * Lowers each stream pixel (outside the water surfaces) to its lowest land neighbour: streams follow the elevation
     * model, which on a slope leaves land beside them lower than the water, and the water would spill onto it.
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

                    if (a >= FILTER_SIZE && a < maxY && b >= FILTER_SIZE && b < maxX && !streams[a][b] && water.get(b, a) == null) {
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
}
