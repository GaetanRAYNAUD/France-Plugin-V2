package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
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
import mil.nga.sf.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.awt.Graphics2D;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Springs (roadmap 3.4): the {@code Source} points of the BD TOPO {@code detail_hydrographique} layer, one pixel of
 * {@link #SOURCE_COLOR} each in the ground tile. {@code Source captée} (a man-made catchment) is another nature and is
 * left out. The plugin puts a water source block there, which flows down the slope.
 * <p>
 * Optional: without {@code detail_hydrographique.gpkg} in {@code DATA_PATH}, no spring.
 */
public final class SourceGeoPackageService implements GeoPackageService {

    private static final Logger LOGGER = LoggerFactory.getLogger(SourceGeoPackageService.class);

    /**
     * Must match {@code GroundService.SOURCE_COLOR} in the plugin.
     */
    public static final Color SOURCE_COLOR = new Color(0, 255, 255);

    private final FeatureIndexManager indexer;

    private static final PerTerritory<SourceGeoPackageService> INSTANCES = new PerTerritory<>(SourceGeoPackageService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static SourceGeoPackageService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private SourceGeoPackageService(Territory territory) {
        Path file = DataPaths.getDataPath(territory).resolve("detail_hydrographique.gpkg");
        if (!Files.exists(file)) {
            LOGGER.warn("No {}: no springs (BD TOPO layer detail_hydrographique, optional)", file);
            this.indexer = null;
            return;
        }

        GeoPackage geoPackage = GeoPackageManager.open(false, file.toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("detail_hydrographique");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    /**
     * Paints one pixel per spring on the polygon layer: the streams (line layer, above it) and the water surfaces drawn
     * afterwards cover a spring that lies on them.
     */
    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        if (this.indexer == null) {
            return;
        }

        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

        FeatureIndexResults results = search(boundingBox);
        try {
            for (FeatureRow row : results) {
                GeoPackageGeometryData geometryData = row.getGeometry();
                Geometry geometry = geometryData == null ? null : geometryData.getGeometry();

                if (!"Source".equals(row.getValue("nature")) || !(geometry instanceof Point point)) {
                    continue;
                }

                int x = (int) Math.floor(GeopackageUtils.getXPixel(boundingBox, point.getX()));
                int y = (int) Math.floor(GeopackageUtils.getYPixel(boundingBox, point.getY()));

                if (x >= 0 && x < width && y >= 0 && y < height) {
                    fill(graphics, x, y);
                }
            }
        } finally {
            results.close();
        }
    }

    private static synchronized void fill(FeatureTileGraphics graphics, int x, int y) {
        Graphics2D polygonGraphics = graphics.getPolygonGraphics();
        polygonGraphics.setColor(SOURCE_COLOR);
        polygonGraphics.fillRect(x, y, 1, 1);
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(boundingBox);
    }
}
