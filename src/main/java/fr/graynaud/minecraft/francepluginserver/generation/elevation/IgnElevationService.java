package fr.graynaud.minecraft.francepluginserver.generation.elevation;

import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.BuildingGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.TrainGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import io.javalin.util.NamedVirtualThreadFactory;
import kotlin.Pair;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferFloat;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

public class IgnElevationService {

    private static final Random RANDOM = new Random();

    private static IgnElevationService INSTANCE;

    private static final String ROOT_URL =
            "https://data.geopf.fr/wms-r?LAYERS=RGEALTI-MNT_PYR-ZIP_FXX_LAMB93_WMS&FORMAT=image/geotiff&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES=&CRS=IGNF:LAMB93&WIDTH=";

    private static final CloseableHttpClient HTTP_CLIENT;

    private static final BuildingGeoPackageService BUILDING_SERVICE = BuildingGeoPackageService.getInstance();

    private static final WaterGeoPackageService WATER_SERVICE = WaterGeoPackageService.getInstance();

    private static final TrainGeoPackageService TRAIN_SERVICE = TrainGeoPackageService.getInstance();

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(new NamedVirtualThreadFactory("elevation"));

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
        connectionManager.setMaxTotal(4);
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

        if (!Files.exists(cacheFile)) {
            int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()) + 2 * FILTER_SIZE;
            int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()) + 2 * FILTER_SIZE;

            Path rawCacheFile = this.rawCache.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".tif");

            try {
                if (!Files.exists(rawCacheFile)) {
                    HTTP_CLIENT.execute(new HttpGet(
                            ROOT_URL + width + "&HEIGHT=" + height + "&BBOX=" + (boundingBox.getMinLongitude() - FILTER_SIZE - 0.5) + "," +
                            (boundingBox.getMinLatitude() - FILTER_SIZE - 0.5) + "," + (boundingBox.getMaxLongitude() + FILTER_SIZE + 0.5) + "," +
                            (boundingBox.getMaxLatitude() + FILTER_SIZE + 0.5)), response -> {
                        try (OutputStream outputStream = Files.newOutputStream(rawCacheFile)) {
                            response.getEntity().writeTo(outputStream);
                        }
                        return null;
                    });
                }

                float[] rawData;
                try (InputStream inputStream = Files.newInputStream(rawCacheFile)) {
                    rawData = ((DataBufferFloat) ImageIO.read(inputStream).getRaster().getDataBuffer()).getData();
                }

                float[][] data = new float[height][width];

                for (int y = 0; y < height; y++) {
                    System.arraycopy(rawData, y * width, data[y], 0, width);
                }

                FeatureTileGraphics buildingsGraphics = new FeatureTileGraphics(width, height);
                GeopackageUtils.drawImage(boundingBox, BUILDING_SERVICE.search(boundingBox), buildingsGraphics,
                                          featureRow -> new Paint(new Color((int) featureRow.getId()), 0));
                BufferedImage buildingsImage = Optional.ofNullable(buildingsGraphics.createImage())
                                                       .orElseGet(() -> new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));

                Map<Integer, List<Pair<Integer, Integer>>> points = new HashMap<>();
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int color = buildingsImage.getRGB(x, y);

                        if (color != 0) {
                            points.putIfAbsent(color, new ArrayList<>());
                            points.get(color).add(new Pair<>(x, y));
                        }
                    }
                }

                for (Map.Entry<Integer, List<Pair<Integer, Integer>>> entry : points.entrySet()) {
                    int average = (int) Math.round(entry.getValue().stream().mapToDouble(point -> data[point.getSecond()][point.getFirst()]).sum() /
                                         entry.getValue().size()); //cast to int to align buildings with floor
                    for (Pair<Integer, Integer> point : entry.getValue()) {
                        data[point.getSecond()][point.getFirst()] = average;
                    }
                }

                FeatureTileGraphics waterGraphics = new FeatureTileGraphics(width, height);
                GeopackageUtils.drawImage(boundingBox, WATER_SERVICE.search(boundingBox), waterGraphics, Paint.BLUE);
                BufferedImage waterImage = Optional.ofNullable(waterGraphics.createImage())
                                                   .orElseGet(() -> new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));

                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        double i = data[y][x];

                        if (waterImage.getRGB(x, y) != 0) { //Force round elevation for water
                            data[y][x] = (int) i;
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

                BufferedImage image = new BufferedImage(width - FILTER_SIZE * 2, height - FILTER_SIZE * 2, BufferedImage.TYPE_INT_RGB);
                ((Graphics2D) image.getGraphics()).setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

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

                try {
                    ImageIO.write(image, "png", cacheFile.toFile());
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        return cacheFile;
    }

    private Map<Integer, List<Double>> getElevationMap(int minX, int maxX, int width, int height, DataBuffer trainBuffer, double[][] elevation,
                                                      Set<Integer> trainsLines) {
        Map<Integer, List<Double>> map = new HashMap<>();
        for (Integer i : trainsLines) {
            map.put(i, new ArrayList<>(height));
        }

        for (int x = minX; x < maxX; x++) {
            for (int y = 0; y < height; y++) {
                int color = trainBuffer.getElem(y * width + x);

                if (trainsLines.contains(color)) {
                    map.get(color).add(elevation[y][x]);
                }
            }
        }

        return map;
    }
}
