package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import io.javalin.util.NamedVirtualThreadFactory;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureDao;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.Geometry;
import mil.nga.sf.LineString;
import mil.nga.sf.MultiPolygon;
import mil.nga.sf.Point;
import mil.nga.sf.Polygon;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class WaterGeoPackageService implements GeoPackageService {

    private static final int OFFSET = 256 * 256 * 256;

    private static final Random RANDOM = new Random();

    private static final IgnElevationService ELEVATION_SERVICE = IgnElevationService.getInstance();

    private static WaterGeoPackageService INSTANCE;

    private final FeatureIndexManager indexer;

    public static WaterGeoPackageService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new WaterGeoPackageService();
        }

        return INSTANCE;
    }

    private WaterGeoPackageService() {
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("surface_hydrographique.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("surface_hydrographique");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);

        FeatureRow row = featureDao.query("fid = 132984").getRow();
        Geometry geometry = row.getGeometry().getGeometry();
        row.getId();
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

        DataBuffer elevationBuffer;
        try {
            BufferedImage image = ImageIO.read(ELEVATION_SERVICE.paint(boundingBox).toFile());
            BufferedImage elevationImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D elevationGraphics = elevationImage.createGraphics();
            elevationGraphics.drawImage(image, 0, 0, width, height, null);
            elevationGraphics.dispose();
            elevationBuffer = elevationImage.getRaster().getDataBuffer();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        Map<Integer, Integer> leveledBorders = new HashMap<>();
        Rectangle rectangle = new Rectangle((int) boundingBox.getMinLongitude(), (int) boundingBox.getMinLatitude(), width, height);

        FeatureTileGraphics surfaceGraphics = new FeatureTileGraphics(width, height);

        for (FeatureRow row : search(boundingBox)) {
            GeoPackageGeometryData geometryData = row.getGeometry();
            if (geometryData != null) {
                if (geometryData.getGeometry() instanceof MultiPolygon multiPolygon) {
                    for (Polygon polygon : multiPolygon.getPolygons()) {
                        Color color = new Color(RANDOM.nextInt(255), RANDOM.nextInt(255), RANDOM.nextInt(255));
                        GeopackageUtils.drawFeature(boundingBox, surfaceGraphics, row, new Paint(color));

                        List<Double> elevations = new ArrayList<>();
                        for (LineString ring : polygon.getRings()) {
                            for (Point point : ring.getPoints()) {
                                if (rectangle.contains(point.getX(), point.getY())) {
                                    elevations.add(point.getZ());
                                }
                            }
                        }

                        elevations.sort(null);

                        if (!elevations.isEmpty()) {
                            leveledBorders.put(color.getRGB(), (int) Math.ceil(elevations.get((int) Math.ceil(95 / 100.0 * elevations.size()) - 1)) * 10);
                        }
                    }
                }
            }
        }

        BufferedImage surfaceImage = Optional.ofNullable(surfaceGraphics.createImage())
                                             .orElseGet(() -> new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));
        graphics.getPolygonGraphics().setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        DataBuffer surfaceDataBuffer = surfaceImage.getRaster().getDataBuffer();

        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                int color = surfaceDataBuffer.getElem(y * width + x);

                Integer elevation = leveledBorders.get(color);
                if (elevation != null) {
                    graphics.getPolygonImage().setRGB(x, y, Math.max(0, (elevation - elevationBuffer.getElem(y * width + x)) / 10) + 1 - OFFSET);
                }
            }
        }
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(true, boundingBox);
    }

    private int anyNeighbourIsNotWater(DataBuffer dataBuffer, int x, int y, int width, int height) {
        if (dataBuffer.getElem(y * width + x) == 0) {
            return y * width + x;
        }

        if (y > 0 && dataBuffer.getElem((y - 1) * width + x) == 0) {
            return (y - 1) * width + x;
        }

        if (y < height - 1 && dataBuffer.getElem((y + 1) * width + x) == 0) {
            return (y + 1) * width + x;
        }

        if (x > 0 && dataBuffer.getElem(y * width + x - 1) == 0) {
            return y * width + x - 1;
        }

        if (x < width - 1 && dataBuffer.getElem(y * width + x + 1) == 0) {
            return y * width + x + 1;
        }

        if (y > 0 && x > 0 && dataBuffer.getElem((y - 1) * width + x - 1) == 0) {
            return (y - 1) * width + x - 1;
        }

        if (y < height - 1 && x < width - 1 && dataBuffer.getElem((y + 1) * width + x + 1) == 0) {
            return (y + 1) * width + x + 1;
        }

        if (y > 0 && x < width - 1 && dataBuffer.getElem((y - 1) * width + x + 1) == 0) {
            return (y - 1) * width + x + 1;
        }

        if (y < height - 1 && x > 0 && dataBuffer.getElem((y + 1) * width + x - 1) == 0) {
            return (y + 1) * width + x - 1;
        }

        return -1;
    }

    private Map<Integer, List<Integer>> getMinMap(int minX, int maxX, int width, int height, DataBuffer surfaceDataBuffer, DataBuffer elevationBuffer,
                                                  Set<Integer> borders) {
        Map<Integer, List<Integer>> minMap = new HashMap<>();
        for (Integer i : borders) {
            minMap.put(i, new ArrayList<>(height));
        }

        for (int x = minX; x < maxX; x++) {
            for (int y = 0; y < height; y++) {
                int color = surfaceDataBuffer.getElem(y * width + x);
                int outsidePixel;

                if (borders.contains(color) && (outsidePixel = anyNeighbourIsNotWater(surfaceDataBuffer, x, y, width, height)) >= 0) {
                    int elevation = elevationBuffer.getElem(outsidePixel);

                    if (elevation > 1_000_000) {
                        elevation -= 1_000_000;
                    }

                    minMap.get(color).add(elevation);
                }
            }
        }

        return minMap;
    }
}
