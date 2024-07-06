package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureDao;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.sf.LineString;
import mil.nga.sf.Point;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class TrainGeoPackageService {

    private static final int FILTER_SIZE = 3;

    private static final IgnElevationService ELEVATION_SERVICE = IgnElevationService.getInstance();

    private final FeatureIndexManager indexer;

    private static TrainGeoPackageService INSTANCE;

    private final Path cache;

    public static TrainGeoPackageService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new TrainGeoPackageService();
        }

        return INSTANCE;
    }

    protected TrainGeoPackageService() {
        this.cache = Main.getCachePath().resolve("trains");
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("troncon_de_voie_ferree.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("troncon_de_voie_ferree");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    public Path paint(BoundingBox boundingBox) {
        Path cacheFile = this.cache.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".png");

        if (!Files.exists(cacheFile)) {
            int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()) + 2 * FILTER_SIZE;
            int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()) + 2 * FILTER_SIZE;

            BufferedImage tmpImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = tmpImage.createGraphics();

            for (FeatureRow row : search(boundingBox)) {
                GeoPackageGeometryData geometryData = row.getGeometry();
                if (geometryData != null) {
                    if (geometryData.getGeometry() instanceof LineString lineString) {
                        for (int i = 0; i < lineString.getPoints().size() - 1; i++) {
                            Point start = lineString.getPoints().get(i);
                            Point end = lineString.getPoints().get(i + 1);

                            double startX = GeopackageUtils.getXPixel(boundingBox, start.getX()) + FILTER_SIZE;
                            double startY = GeopackageUtils.getYPixel(boundingBox, start.getY()) + FILTER_SIZE;
                            double endX = GeopackageUtils.getXPixel(boundingBox, end.getX()) + FILTER_SIZE;
                            double endY = GeopackageUtils.getYPixel(boundingBox, end.getY()) + FILTER_SIZE;

                            GradientPaint paint = new GradientPaint((float) startX, (float) startY, new Color((int) Math.round(start.getZ())), (float) endX,
                                                                    (float) endY, new Color((int) Math.round(end.getZ())));
                            g.setPaint(paint);
                            g.drawLine((int) startX, (int) startY, (int) endX, (int) endY);
                        }
                    }
                }
            }

            g.dispose();
            int[] buffer = ((DataBufferInt) tmpImage.getRaster().getDataBuffer()).getData();

            int[] elevationBuffer;
            try {
                BufferedImage image = ImageIO.read(ELEVATION_SERVICE.paint(boundingBox).toFile());
                BufferedImage elevationImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                Graphics2D elevationGraphics = elevationImage.createGraphics();
                elevationGraphics.drawImage(image, 0, 0, width, height, null);
                elevationGraphics.dispose();
                elevationBuffer = ((DataBufferInt) elevationImage.getRaster().getDataBuffer()).getData();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }

            //Smoothing
            int[][] smoothed = new int[height][width];
            for (int y = FILTER_SIZE; y < height - FILTER_SIZE; y++) {
                for (int x = FILTER_SIZE; x < width - FILTER_SIZE; x++) {
                    if (buffer[y * width + x] == 0) {
                        continue;
                    }

                    int current = colorToValue(buffer[y * width + x]);
                    double mean;
                    double sum = 0;
                    double sd = 0;
                    int nbValid = 0;

                    for (int a = y - FILTER_SIZE; a <= y + FILTER_SIZE; a++) {
                        for (int b = x - FILTER_SIZE; b <= x + FILTER_SIZE; b++) {
                            int v = colorToValue(buffer[a * width + b]);

                            if (v > 0) {
                                sum += v;
                                nbValid++;
                            } else if (Math.abs(elevationBuffer[a * width + b] / 10 - current) <= 1) {
                                sum += elevationBuffer[a * width + b] / 10d;
                                nbValid++;
                            }
                        }
                    }

                    mean = sum / nbValid;

                    for (int a = y - FILTER_SIZE; a <= y + FILTER_SIZE; a++) {
                        for (int b = x - FILTER_SIZE; b <= x + FILTER_SIZE; b++) {
                            int v = colorToValue(buffer[a * width + b]);

                            if (v > 0) {
                                sd += Math.pow(v - mean, 2);
                            } else if (Math.abs(elevationBuffer[a * width + b] / 10 - current) <= 1) {
                                sd += Math.pow(elevationBuffer[a * width + b] / 10d - mean, 2);
                            }
                        }
                    }

                    sd /= nbValid;
                    sd = Math.sqrt(sd);

                    double ci = sd / mean;

                    if (ci <= 1) {
                        smoothed[y][x] = (int) Math.round(mean);
                    } else if (ci >= Math.sqrt(3)) {
                        smoothed[y][x] = colorToValue(buffer[y * width + x]);
                    } else {
                        double k = Math.exp(-(ci - 1) / (Math.sqrt(3) - ci));
                        smoothed[y][x] = (int) Math.round(mean * k + colorToValue(buffer[y * width + x]) * (1 - k));
                    }
                }
            }

            BufferedImage image = new BufferedImage(width - FILTER_SIZE * 2, height - FILTER_SIZE * 2, BufferedImage.TYPE_INT_ARGB);

            for (int y = FILTER_SIZE; y < height - FILTER_SIZE; y++) {
                for (int x = FILTER_SIZE; x < width - FILTER_SIZE; x++) {
                    int i = smoothed[y][x];

                    if (i > 0) {
                        image.setRGB(x - FILTER_SIZE, y - FILTER_SIZE, 0xff000000 | i);
                    } else if (i < 0) {
                        image.setRGB(x - FILTER_SIZE, y - FILTER_SIZE, 0xff000000 | (-i + 1_000_000));
                    }
                }
            }

            try {
                ImageIO.write(image, "png", cacheFile.toFile());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        return cacheFile;
    }

    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(boundingBox);
    }

    private int colorToValue(int color) {
        return ((color >> 16) & 0xFF) * 256 * 256 + ((color >> 8) & 0xFF) * 256 + (color & 0xFF);
    }
}
