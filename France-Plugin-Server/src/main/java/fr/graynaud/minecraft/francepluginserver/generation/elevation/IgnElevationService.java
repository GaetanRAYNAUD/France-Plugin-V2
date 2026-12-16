package fr.graynaud.minecraft.francepluginserver.generation.elevation;

import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.TileCacheUtils;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import mil.nga.geopackage.BoundingBox;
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

    private static final int FILTER_SIZE = 2;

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

            flattenStillWater(smoothed, water);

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
     * Sets every pixel of a still water body (lake, pond, reservoir, marsh) to its flat level, and raises the land pixels
     * around it to at least that level, so that the generated water has a bank on every side instead of spilling out.
     */
    private static void flattenStillWater(double[][] smoothed, WaterGeoPackageService.Surfaces water) {
        int height = water.height();
        int width = water.width();

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                WaterGeoPackageService.Surface surface = water.get(x, y);

                if (surface == null || surface.level() == null) {
                    continue;
                }

                double level = surface.level() / 10.0;
                smoothed[y][x] = level;

                for (int a = Math.max(0, y - 1); a <= Math.min(height - 1, y + 1); a++) {
                    for (int b = Math.max(0, x - 1); b <= Math.min(width - 1, x + 1); b++) {
                        if (water.get(b, a) == null && smoothed[a][b] < level) {
                            smoothed[a][b] = level;
                        }
                    }
                }
            }
        }
    }
}
