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
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.LineString;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferFloat;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.StreamSupport;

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

    private final Path cache;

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
    }

    public Path paint(BoundingBox boundingBox) {
        Path cacheFile = this.cache.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".png");

        if (!Files.exists(cacheFile)) {
            int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
            int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

            try {
                float[][] d = HTTP_CLIENT.execute(new HttpGet(
                        ROOT_URL + width + "&HEIGHT=" + height + "&BBOX=" + (boundingBox.getMinLongitude() - 0.5) + "," + (boundingBox.getMinLatitude() - 0.5)
                        + "," + (boundingBox.getMaxLongitude() + 0.5) + "," + (boundingBox.getMaxLatitude() + 0.5)), response -> {
                    float[] elevations;
                    try (InputStream inputStream = response.getEntity().getContent()) {
                        elevations = ((DataBufferFloat) ImageIO.read(inputStream).getRaster().getDataBuffer()).getData();
                    }

                    float[][] data = new float[width][height];

                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            data[y][x] = (float) (Math.round(elevations[y * width + x] * 2) / 2.0);
                        }
                    }

                    return data;
                });

                FeatureTileGraphics buildingsGraphics = new FeatureTileGraphics((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                       (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()));
                GeopackageUtils.drawImage(boundingBox, BUILDING_SERVICE.search(boundingBox), buildingsGraphics,
                                          featureRow -> new Paint(new Color((int) featureRow.getId()), 0));
                BufferedImage buildingsImage = Optional.ofNullable(buildingsGraphics.createImage())
                                                       .orElseGet(() -> new BufferedImage((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                                          (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()),
                                                                                          BufferedImage.TYPE_INT_ARGB));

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
                    int average = (int) Math.round(entry.getValue().stream().mapToDouble(point -> d[point.getSecond()][point.getFirst()]).sum() /
                                         entry.getValue().size()); //cast to int to align buildings with floor
                    for (Pair<Integer, Integer> point : entry.getValue()) {
                        d[point.getSecond()][point.getFirst()] = average;
                    }
                }

                FeatureTileGraphics waterGraphics = new FeatureTileGraphics((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                            (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()));
                GeopackageUtils.drawImage(boundingBox, WATER_SERVICE.search(boundingBox), waterGraphics, Paint.BLUE);
                BufferedImage waterImage = Optional.ofNullable(waterGraphics.createImage())
                                                   .orElseGet(() -> new BufferedImage((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                                      (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()),
                                                                                      BufferedImage.TYPE_INT_ARGB));

                Map<Integer, List<Float>> trainsLines = new HashMap<>();
                FeatureTileGraphics trainGraphics = new FeatureTileGraphics((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                            (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()));

                List<FeatureRow> trainRows = StreamSupport.stream(TRAIN_SERVICE.search(boundingBox).spliterator(), false).toList();

                for (FeatureRow row : trainRows) {
                    PathIterator iterator = GeopackageUtils.getPath(boundingBox, (LineString) row.getGeometry().getGeometry()).getPathIterator(null, 10);

                    double[] point = new double[2];
                    iterator.currentSegment(point);
                    iterator.next();

                    while (!iterator.isDone()) {
                        Path2D.Double path = new Path2D.Double();
                        path.moveTo(point[0], point[1]);
                        iterator.currentSegment(point);
                        iterator.next();
                        path.lineTo(point[0], point[1]);

                        Color color;

                        do {
                            color = new Color(RANDOM.nextInt(255), RANDOM.nextInt(255), RANDOM.nextInt(255));
                        } while (trainsLines.containsKey(color.getRGB()));

                        trainsLines.put(color.getRGB(), new ArrayList<>());
                        GeopackageUtils.drawLine(trainGraphics, path,
                                                 new Paint(color, Optional.ofNullable((Integer) row.getValue("nombre_de_voies")).orElse(1) * 2), width, height,
                                                 true);
                    }
                }

                BufferedImage trainImage = Optional.ofNullable(trainGraphics.createImage())
                                                   .orElseGet(() -> new BufferedImage((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                                      (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()),
                                                                                      BufferedImage.TYPE_INT_ARGB));
                DataBuffer trainDataBuffer = trainImage.getRaster().getDataBuffer();

                Future<Map<Integer, List<Float>>> firstHalf = EXECUTOR.submit(
                        () -> getElevationMap(0, width / 2, width, height, trainDataBuffer, d, trainsLines.keySet()));
                Future<Map<Integer, List<Float>>> secondHalf = EXECUTOR.submit(
                        () -> getElevationMap(width / 2, width, width, height, trainDataBuffer, d, trainsLines.keySet()));

                try {
                    trainsLines.putAll(firstHalf.get());
                    for (Map.Entry<Integer, List<Float>> entry : secondHalf.get().entrySet()) {
                        trainsLines.get(entry.getKey()).addAll(entry.getValue());
                        Collections.sort(trainsLines.get(entry.getKey()));
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }

                Map<Integer, Integer> leveledTrains = new HashMap<>(trainsLines.size());
                trainsLines.forEach(
                        (color, elevations) -> leveledTrains.put(color,
                                                                 (int) Math.round(elevations.stream().mapToDouble(Float::doubleValue).average().orElse(0d))));

                BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                ((Graphics2D) image.getGraphics()).setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        double i = d[y][x];

                        if (waterImage.getRGB(x, y) != 0) { //Force round elevation for water
                            i = (int) i;
                        } else {
                            int color = trainImage.getRGB(x, y);
                            if (color != 0 && leveledTrains.containsKey(color)) {
                                i = leveledTrains.get(color);
                            }
                        }

                        i = (int) (i * 10);

                        if (i >= 0) {
                            image.setRGB(x, y, (int) i);
                        } else {
                            image.setRGB(x, y, (int) (-i + 1_000_000));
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

    private Map<Integer, List<Float>> getElevationMap(int minX, int maxX, int width, int height, DataBuffer trainBuffer, float[][] elevation,
                                                      Set<Integer> trainsLines) {
        Map<Integer, List<Float>> map = new HashMap<>();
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
