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
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;

import java.awt.Color;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class TrainGeoPackageService implements GeoPackageService {

    private static final Map<Integer, Paint> PAINT_MAP = new HashMap<>();

    private static TrainGeoPackageService INSTANCE;

    private final FeatureIndexManager indexer;

    public static TrainGeoPackageService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new TrainGeoPackageService();
        }

        return INSTANCE;
    }

    private TrainGeoPackageService() {
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("troncon_de_voie_ferree.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("troncon_de_voie_ferree");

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
        int width = Optional.ofNullable((Integer) row.getValue("nombre_de_voies")).orElse(1) * 2;
        return PAINT_MAP.compute(width, (integer, paint1) -> new Paint(Color.LIGHT_GRAY, width));
    }
}
