package fr.graynaud.minecraft.francepluginserver.generation.elevation;

import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.BuildingGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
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
import java.awt.image.DataBufferFloat;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class IgnElevationService {

    private static IgnElevationService INSTANCE;

    private static final String ROOT_URL =
            "https://data.geopf.fr/wms-r?LAYERS=RGEALTI-MNT_PYR-ZIP_FXX_LAMB93_WMS&FORMAT=image/geotiff&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES=&CRS=IGNF:LAMB93&WIDTH=";

    private static final CloseableHttpClient HTTP_CLIENT;

    private static final BuildingGeoPackageService BUILDING_SERVICE = BuildingGeoPackageService.getInstance();

    private static final WaterGeoPackageService WATER_SERVICE = WaterGeoPackageService.getInstance();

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
                    int average = (int) (entry.getValue().stream().mapToDouble(point -> d[point.getSecond()][point.getFirst()]).sum() /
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

                BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                ((Graphics2D) image.getGraphics()).setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        double i = d[y][x];
                        if (waterImage.getRGB(x, y) != 0) { //Force round elevation for water
                            i = (int) i;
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
}
