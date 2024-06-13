package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import kotlin.Pair;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureDao;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.LineString;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Path2D.Double;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

public class WaterGeoPackageService implements GeoPackageService {

    private static final Logger LOGGER = LoggerFactory.getLogger(WaterGeoPackageService.class);

    private static final Random RANDOM = new Random();

    private static final IgnElevationService ELEVATION_SERVICE = IgnElevationService.getInstance();

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors());

    private static WaterGeoPackageService INSTANCE;

    private final FeatureIndexManager indexer;

    private final FeatureIndexManager sectionIndexer;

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

        geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("troncon_hydrographique.gpkg").toFile());
        featureDao = geoPackage.getFeatureDao("troncon_hydrographique");

        this.sectionIndexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.sectionIndexer.index(FeatureIndexType.RTREE);
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

        FeatureTileGraphics tileGraphics = new FeatureTileGraphics(width, height);
        GeopackageUtils.drawImage(boundingBox, search(boundingBox), tileGraphics, Paint.BLUE);

        BufferedImage surfaceImage = Optional.ofNullable(tileGraphics.createImage())
                                             .orElseGet(() -> new BufferedImage((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                                (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()),
                                                                                BufferedImage.TYPE_INT_ARGB));
        DataBuffer surfaceDataBuffer = surfaceImage.getRaster().getDataBuffer();

/*        BufferedImage elevationImage;
        try {
            elevationImage = ImageIO.read(ELEVATION_SERVICE.paint(boundingBox).toFile());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }*/

        graphics.getPolygonGraphics().drawImage(surfaceImage, null, 0, 0);
        Rectangle rectangle = new Rectangle(width, height);

        List<Future<?>> futures = new ArrayList<>();
        for (FeatureRow row : this.sectionIndexer.query(true, boundingBox)) {
            futures.add(EXECUTOR.submit(() -> {
                LOGGER.info("Computing: {}", row.getId());

                BufferedImage workingImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                Graphics2D workingGraphics = workingImage.createGraphics();
                workingGraphics.setStroke(new BasicStroke(0));

                Double path = GeopackageUtils.getPath(boundingBox, (LineString) row.getGeometry().getGeometry());
                PathIterator iterator = path.getPathIterator(null);
                double[] source = new double[2];
                double[] dest = new double[2];

                iterator.currentSegment(source);
                iterator.next();

                while (!iterator.isDone()) {
                    Polygon featurePolygon = new Polygon();
                    iterator.currentSegment(dest);
                    iterator.next();

                    workingGraphics.setColor(new Color(RANDOM.nextInt(255), RANDOM.nextInt(255), 0));
                    int color = workingGraphics.getColor().getRGB();

                    double dx = dest[0] - source[0];
                    double dy = dest[1] - source[1];

                    Pair<Pair<Integer, Integer>, Pair<Integer, Integer>> sideStart = getRectangleSide(source, dx, dy, surfaceDataBuffer, width, height,
                                                                                                      rectangle, workingGraphics, workingImage, color);
                    Pair<Pair<Integer, Integer>, Pair<Integer, Integer>> sideEnd = getRectangleSide(dest, dx, dy, surfaceDataBuffer, width, height, rectangle,
                                                                                                    workingGraphics, workingImage, color);

                    if (sideStart == null || sideEnd == null) {
                        //Todo manage
                        return;
                    }

                    if (sideStart.getSecond() == null && sideEnd.getSecond() == null) {
                        //Todo manage
                        return;
                    }

                    if (sideStart.getSecond() == null) {
                        int dxx = sideEnd.getFirst().getFirst() + sideEnd.getSecond().getFirst();
                        int dyy = sideEnd.getFirst().getSecond() + sideEnd.getSecond().getSecond();
                        sideStart = new Pair<>(sideStart.getFirst(),
                                               new Pair<>(sideStart.getFirst().getFirst() + dxx, sideStart.getFirst().getSecond() + dyy));
                    }

                    if (sideEnd.getSecond() == null) {
                        int dxx = sideStart.getFirst().getFirst() + sideStart.getSecond().getFirst();
                        int dyy = sideStart.getFirst().getSecond() + sideStart.getSecond().getSecond();
                        sideEnd = new Pair<>(sideEnd.getFirst(),
                                             new Pair<>(sideEnd.getFirst().getFirst() + dxx, sideEnd.getFirst().getSecond() + dyy));
                    }

                    featurePolygon.addPoint(sideStart.getFirst().getFirst(), sideStart.getFirst().getSecond());
                    featurePolygon.addPoint(sideStart.getSecond().getFirst(), sideStart.getSecond().getSecond());
                    featurePolygon.addPoint(sideEnd.getSecond().getFirst(), sideEnd.getSecond().getSecond());
                    featurePolygon.addPoint(sideEnd.getFirst().getFirst(), sideEnd.getFirst().getSecond());

                    graphics.getPolygonGraphics().setColor(workingGraphics.getColor());
                    graphics.getPolygonGraphics().fill(featurePolygon);

                    source = dest.clone();
                }
            }));
        }

        for (Future<?> future : futures) {
            try {
                future.get();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(true, boundingBox);
    }

    private Pair<Integer, Integer> findLastNotWaterPoint(List<Integer> xList, List<Integer> yList, DataBuffer dataBuffer, int width, int color,
                                                         DataBuffer surfaceDataBuffer) {
        AtomicReference<Pair<Integer, Integer>> point = new AtomicReference<>();
        a:
        for (Integer i : xList) {
            for (Integer j : yList) {
                if (dataBuffer.getElem(j * width + i) == color) {
                    if (surfaceDataBuffer.getElem(j * width + i) != 0) {
                        break a;
                    }
                    point.set(new Pair<>(i, j));
                }
            }
        }

        return point.get();
    }

    private Pair<Integer, Integer> getRotatedPath(double[] source, double theta, double dx, double dy, DataBuffer surfaceDataBuffer, int width,
                                                  Rectangle rectangle) {
        Path2D.Double sourcePath = new Path2D.Double();
        AffineTransform at = new AffineTransform();
        double[] edge = new double[2];
        Path2D.Double rotated;
        int ratio = 3;
        at.rotate(theta, source[0] - dx / dy * 3, source[1] - 3);

        do {
            sourcePath.reset();
            sourcePath.moveTo(source[0] - dx / dy * 3, source[1] - 3);
            sourcePath.lineTo(source[0] + dx / dy * ratio, source[1] + ratio);

            rotated = (Path2D.Double) sourcePath.createTransformedShape(at);
            PathIterator rotatedIterator = rotated.getPathIterator(null);
            rotatedIterator.next();
            rotatedIterator.currentSegment(edge);
            ratio += 3;

            if (!rectangle.contains(edge[0], edge[1])) {
                break;
            }
        } while ((rectangle.contains(edge[0], edge[1]) && surfaceDataBuffer.getElem((int) edge[1] * width + (int) edge[0]) != 0));

        return new Pair<>((int) Math.floor(edge[0]), (int) Math.floor(edge[1]));
    }

    private Pair<Pair<Integer, Integer>, Pair<Integer, Integer>> getRectangleSide(double[] source, double dx, double dy,
                                                                                  DataBuffer surfaceDataBuffer, int width, int height,
                                                                                  Rectangle rectangle, Graphics2D workingGraphics, BufferedImage workingImage,
                                                                                  int color) {
        Pair<Integer, Integer> rotatedStart = getRotatedPath(source, Math.PI / 2.0, dx, dy, surfaceDataBuffer, width, rectangle);
        Pair<Integer, Integer> rotatedEnd = getRotatedPath(source, 3 * Math.PI / 2.0, dx, dy, surfaceDataBuffer, width, rectangle);

        Line2D.Double line = new Line2D.Double(rotatedStart.getFirst(), rotatedStart.getSecond(), rotatedEnd.getFirst(), rotatedEnd.getSecond());
        Area area = new Area(line);
        area.intersect(area);

        Path2D.Double rotatedFull = new Path2D.Double();
        rotatedFull.moveTo(rotatedStart.getFirst(), rotatedStart.getSecond());
        rotatedFull.lineTo(rotatedEnd.getFirst(), rotatedEnd.getSecond());

        if (workingGraphics.hit(rectangle, rotatedFull, true)) {
            workingGraphics.draw(rotatedFull);

            DataBuffer dataBuffer = workingImage.getRaster().getDataBuffer();

            List<Integer> xStream;
            List<Integer> yStream;
            if (rotatedEnd.getFirst() > rotatedStart.getFirst()) {
                if (rotatedStart.getFirst() >= 0 && rotatedEnd.getFirst() < width) {
                    xStream = IntStream.rangeClosed(rotatedStart.getFirst(), rotatedEnd.getFirst()).boxed().toList();
                } else {
                    xStream = IntStream.range(0, width).boxed().toList();
                }
            } else {
                if (rotatedEnd.getFirst() >= 0 && rotatedStart.getFirst() < width) {
                    xStream = IntStream.rangeClosed(rotatedEnd.getFirst(), rotatedStart.getFirst()).boxed().toList();
                } else {
                    xStream = IntStream.range(0, width).boxed().sorted(Comparator.reverseOrder()).toList();
                }
            }

            if (rotatedEnd.getSecond() > rotatedStart.getSecond()) {
                if (rotatedStart.getSecond() >= 0 && rotatedEnd.getSecond() < height) {
                    yStream = IntStream.rangeClosed(rotatedStart.getSecond(), rotatedEnd.getSecond()).boxed().toList();
                } else {
                    yStream = IntStream.range(0, height).boxed().toList();
                }
            } else {
                if (rotatedEnd.getSecond() >= 0 && rotatedStart.getSecond() < height) {
                    yStream = IntStream.rangeClosed(rotatedEnd.getSecond(), rotatedStart.getSecond()).boxed().toList();
                } else {
                    yStream = IntStream.range(0, height).boxed().sorted(Comparator.reverseOrder()).toList();
                }
            }

            Pair<Integer, Integer> firstStartPoint = findLastNotWaterPoint(xStream, yStream, dataBuffer, width, color, surfaceDataBuffer);
            Pair<Integer, Integer> secondStartPoint = findLastNotWaterPoint(xStream.reversed(), yStream.reversed(), dataBuffer, width, color,
                                                                            surfaceDataBuffer);

            return new Pair<>(firstStartPoint, secondStartPoint);
        }

        return null;
    }
}
