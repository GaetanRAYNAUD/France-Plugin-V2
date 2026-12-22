package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureDao;
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;

import java.awt.Color;
import java.io.File;
import java.util.Map;

public class BeachGeoPackageService implements GeoPackageService {

    private static final Map<String, Paint> PAINT_MAP = Map.of("Graviers ou galets", new Paint(Color.GRAY, 0),
                                                               "Rocher", new Paint(Color.DARK_GRAY, 0),
                                                               "Sable", new Paint(Color.YELLOW, 0));

    private final FeatureIndexManager indexer;

    private static final PerTerritory<BeachGeoPackageService> INSTANCES = new PerTerritory<>(BeachGeoPackageService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static BeachGeoPackageService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private BeachGeoPackageService(Territory territory) {
        GeoPackage geoPackage = GeoPackageManager.open(false, DataPaths.getDataPath(territory).resolve("zone_d_estran.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("zone_d_estran");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        GeopackageUtils.drawImage(boundingBox, search(boundingBox), graphics, this::paintMapper);
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(boundingBox);
    }

    private Paint paintMapper(FeatureRow row) {
        String nature = (String) row.getValue("nature");
        return nature != null ? PAINT_MAP.getOrDefault(nature, new Paint(Color.GRAY)) : new Paint(Color.GRAY);
    }
}
