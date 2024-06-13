package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureDao;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;

import java.awt.*;

public class VegetationGeoPackageService implements GeoPackageService {

    private static final Paint PAINT = new Paint(Color.GREEN, 0);

    private static VegetationGeoPackageService INSTANCE;

    private final FeatureIndexManager indexer;

    public static VegetationGeoPackageService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new VegetationGeoPackageService();
        }

        return INSTANCE;
    }

    private VegetationGeoPackageService() {
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("zone_de_vegetation.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("zone_de_vegetation");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);

        //Nature = Vigne
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        GeopackageUtils.drawImage(boundingBox, search(boundingBox), graphics, PAINT);
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(true, boundingBox);
    }
}
