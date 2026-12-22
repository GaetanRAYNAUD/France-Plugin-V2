package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.sf.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Points of an optional BD TOPO layer with a {@code nature} column, for example the reefs of {@code detail_orographique}
 * or the sand banks of {@code detail_hydrographique}. Without the file, no point.
 */
public final class PointGeoPackageService {

    private static final Logger LOGGER = LoggerFactory.getLogger(PointGeoPackageService.class);

    private final FeatureIndexManager indexer;

    private final Set<String> natures;

    /**
     * @param layer   BD TOPO layer, read from {@code <layer>.gpkg} in the data folder of the territory
     * @param natures values of {@code nature} kept
     */
    public PointGeoPackageService(Territory territory, String layer, Set<String> natures) {
        this.natures = natures;
        Path file = DataPaths.getDataPath(territory).resolve(layer + ".gpkg");
        if (!Files.exists(file)) {
            LOGGER.warn("No {}: no {} (BD TOPO layer {}, optional)", file, natures, layer);
            this.indexer = null;
            return;
        }

        GeoPackage geoPackage = GeoPackageManager.open(false, file.toFile());
        this.indexer = new FeatureIndexManager(geoPackage, geoPackage.getFeatureDao(layer), false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    /**
     * Coordinates {x, y}, in the projection of the territory, of the points of the kept natures in {@code boundingBox}.
     */
    public List<double[]> points(BoundingBox boundingBox) {
        List<double[]> points = new ArrayList<>();
        if (this.indexer == null) {
            return points;
        }

        FeatureIndexResults results = this.indexer.query(boundingBox);
        try {
            for (FeatureRow row : results) {
                GeoPackageGeometryData geometryData = row.getGeometry();
                if (geometryData != null && geometryData.getGeometry() instanceof Point point && this.natures.contains(row.getValue("nature"))) {
                    points.add(new double[]{point.getX(), point.getY()});
                }
            }
        } finally {
            results.close();
        }
        return points;
    }
}
