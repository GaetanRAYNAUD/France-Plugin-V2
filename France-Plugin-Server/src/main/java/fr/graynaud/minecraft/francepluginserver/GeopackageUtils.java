package fr.graynaud.minecraft.francepluginserver;

import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.Geometry;
import mil.nga.sf.GeometryType;
import mil.nga.sf.LineString;
import mil.nga.sf.MultiLineString;
import mil.nga.sf.MultiPolygon;
import mil.nga.sf.Point;
import mil.nga.sf.Polygon;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.function.Function;

public class GeopackageUtils {

    private static final Logger log = LoggerFactory.getLogger(GeopackageUtils.class);

    public static void drawImage(BoundingBox boundingBox, Iterable<FeatureRow> resultSet, FeatureTileGraphics graphics, Paint paint) {
        drawImage(boundingBox, resultSet, graphics, featureRow -> paint);
    }

    public static void drawImage(BoundingBox boundingBox, Iterable<FeatureRow> resultSet, FeatureTileGraphics graphics,
                                 Function<FeatureRow, Paint> paintFunction) {
        for (FeatureRow featureRow : resultSet) {
            drawFeature(boundingBox, graphics, featureRow, paintFunction.apply(featureRow));
        }
    }

    public static void drawFeature(BoundingBox boundingBox, FeatureTileGraphics graphics, FeatureRow featureRow, Paint paint) {
        try {
            GeoPackageGeometryData geomData = featureRow.getGeometry();

            if (geomData != null && boundingBox.intersects(geomData.getBoundingBox(), true)) {
                Geometry geometry = geomData.getGeometry();

                if (geometry != null) {
                    drawGeometry(boundingBox, graphics, geometry, paint);
                }
            }
        } catch (Exception e) {
            log.error("Failed to draw feature in tile: {}", e.getMessage(), e);
        }
    }

    /**
     * Draws the lines of a feature on the polygon layer instead of the line layer. {@link FeatureTileGraphics#createImage()}
     * puts the line layer above the polygon layer, so this lets polygons drawn afterwards cover these lines.
     */
    public static void drawFeatureOnPolygonLayer(BoundingBox boundingBox, FeatureTileGraphics graphics, FeatureRow featureRow, Paint paint) {
        try {
            GeoPackageGeometryData geomData = featureRow.getGeometry();

            if (geomData == null || !boundingBox.intersects(geomData.getBoundingBox(), true)) {
                return;
            }

            Geometry geometry = geomData.getGeometry();
            int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
            int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

            if (geometry instanceof LineString lineString) {
                drawLineOnPolygonLayer(graphics, getPath(boundingBox, lineString), paint, width, height);
            } else if (geometry instanceof MultiLineString multiLineString) {
                for (LineString lineString : multiLineString.getLineStrings()) {
                    drawLineOnPolygonLayer(graphics, getPath(boundingBox, lineString), paint, width, height);
                }
            }
        } catch (Exception e) {
            log.error("Failed to draw feature in tile: {}", e.getMessage(), e);
        }
    }

    private static synchronized void drawLineOnPolygonLayer(FeatureTileGraphics graphics, Path2D.Double line, Paint paint, int width, int height) {
        Graphics2D polygonGraphics = graphics.getPolygonGraphics();

        polygonGraphics.setColor(paint.getColor());
        polygonGraphics.setStroke(paint.getStroke());
        polygonGraphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);

        if (polygonGraphics.hit(new Rectangle(width, height), line, true)) {
            polygonGraphics.draw(line);
        }
    }

    public static void drawGeometry(BoundingBox boundingBox, FeatureTileGraphics graphics, Geometry geometry, Paint paint) {
        GeometryType geometryType = geometry.getGeometryType();
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

        switch (geometryType) {
            case POLYGON:
                drawPolygon(graphics, boundingBox, (Polygon) geometry, width, height, paint);
                break;
            case MULTIPOLYGON:
                for (Polygon p : ((MultiPolygon) geometry).getPolygons()) {
                    drawPolygon(graphics, boundingBox, p, width, height, paint);
                }
                break;
            case LINESTRING:
                drawLineString(boundingBox, graphics, (LineString) geometry, paint, width, height, true);
                break;
            case MULTILINESTRING:
                for (LineString lineString : ((MultiLineString) geometry).getLineStrings()) {
                    drawLineString(boundingBox, graphics, lineString, paint, width, height, true);
                }
                break;
        }
    }

    public static synchronized void drawPolygon(FeatureTileGraphics graphics, BoundingBox boundingBox, Polygon polygon, int width, int height, Paint paint) {
        Path2D.Double shape = getShape(boundingBox, polygon);

        Graphics2D polygonGraphics = graphics.getPolygonGraphics();

        polygonGraphics.setColor(paint.getColor());
        polygonGraphics.setStroke(paint.getStroke());
        polygonGraphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        polygonGraphics.fill(shape);

        if (polygonGraphics.hit(new Rectangle(width, height), shape, true)) {
            polygonGraphics.draw(shape);
        }
    }

    public static synchronized void drawPolygon(FeatureTileGraphics graphics, BoundingBox boundingBox, Polygon polygon, int width, int height, Paint fillPaint, Paint strokePaint) {
        Path2D.Double shape = getShape(boundingBox, polygon);

        Graphics2D polygonGraphics = graphics.getPolygonGraphics();

        polygonGraphics.setColor(fillPaint.getColor());
        polygonGraphics.setStroke(fillPaint.getStroke());
        polygonGraphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        polygonGraphics.fill(shape);

        if (polygonGraphics.hit(new Rectangle(width, height), shape, true)) {
            polygonGraphics.setColor(strokePaint.getColor());
            polygonGraphics.setStroke(strokePaint.getStroke());
            polygonGraphics.draw(shape);
        }
    }

    /**
     * The polygon as one path, its holes as sub-paths filled with the even-odd rule. Same pixels as subtracting each
     * hole from the outer ring with {@link java.awt.geom.Area}, which took a minute on a polygon with thousands of holes.
     */
    public static Path2D.Double getShape(BoundingBox boundingBox, Polygon polygon) {
        Path2D.Double shape = new Path2D.Double(Path2D.WIND_EVEN_ODD);

        for (LineString ring : polygon.getRings()) {
            Path2D.Double path = getPath(boundingBox, ring);

            if (path != null) {
                path.closePath();
                shape.append(path, false);
            }
        }

        return shape;
    }

    public static Path2D.Double getPath(BoundingBox boundingBox, LineString lineString) {
        Path2D.Double path = null;

        for (Point point : lineString.getPoints()) {
            double x = getXPixel(boundingBox, point.getX());
            double y = getYPixel(boundingBox, point.getY());

            if (path == null) {
                path = new Path2D.Double();
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }

        return path;
    }

    public static Path2D.Double drawLineString(BoundingBox boundingBox, FeatureTileGraphics graphics, LineString lineString, Paint paint, int width, int height,
                                      boolean antiAliasing) {
        return drawLine(graphics, getPath(boundingBox, lineString), paint, width, height, antiAliasing);
    }

    public static synchronized Path2D.Double drawLine(FeatureTileGraphics graphics, Path2D.Double line, Paint paint, int width, int height,
                                                      boolean antiAliasing) {
        Graphics2D lineGraphics = graphics.getLineGraphics();

        lineGraphics.setColor(paint.getColor());
        lineGraphics.setStroke(paint.getStroke());

        if (antiAliasing) {
            lineGraphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        }

        if (lineGraphics.hit(new Rectangle(width, height), line, true)) {
            lineGraphics.draw(line);
        }

        return line;
    }

    public static double getXPixel(BoundingBox boundingBox, double longitude) {
        return longitude - boundingBox.getMinLongitude();
    }

    public static double getYPixel(BoundingBox boundingBox, double latitude) {
        return boundingBox.getMaxLatitude() - latitude;
    }
}
