package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.Main;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.GeoPackage;
import mil.nga.geopackage.GeoPackageManager;
import mil.nga.geopackage.features.index.FeatureIndexManager;
import mil.nga.geopackage.features.index.FeatureIndexResults;
import mil.nga.geopackage.features.index.FeatureIndexType;
import mil.nga.geopackage.features.user.FeatureDao;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;

import java.awt.Color;
import java.io.File;

public class CemeteryGeoPackageService implements GeoPackageService {

    private static final Paint PAINT = new Paint(Color.MAGENTA, 0);

    private static CemeteryGeoPackageService INSTANCE;

    private final FeatureIndexManager indexer;

    public static CemeteryGeoPackageService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new CemeteryGeoPackageService();
        }

        return INSTANCE;
    }

    private CemeteryGeoPackageService() {
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("cimetiere.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("cimetiere");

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
