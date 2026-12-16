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
import mil.nga.geopackage.features.user.FeatureRow;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.Geometry;

import java.awt.Color;
import java.util.AbstractMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class RoadGeoPackageService implements GeoPackageService {

    private static final Map<Map.Entry<Integer, String>, Paint> PAINT_MAP = new HashMap<>();

    private static final Color DEFAULT = new Color(1, 1, 1);

    private static final Map<String, Color> COLOR_MAP = Map.of("Sentier", new Color(88, 41, 0),
                                                               "Chemin", new Color(88, 41, 0),
                                                               "Piste cyclable", DEFAULT,
                                                               "Rond-point", DEFAULT,
                                                               "Route à 1 chaussée", DEFAULT,
                                                               "Route à 2 chaussées", DEFAULT,
                                                               "Route empierrée", DEFAULT,
                                                               "Type autoroutier ", DEFAULT);

    private static RoadGeoPackageService INSTANCE;

    private final FeatureIndexManager indexer;

    public static RoadGeoPackageService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new RoadGeoPackageService();
        }

        return INSTANCE;
    }

    private RoadGeoPackageService() {
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("troncon_de_route.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("troncon_de_route");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        GeopackageUtils.drawImage(boundingBox, search(boundingBox), graphics, this::paintMapper);
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(boundingBox, "position_par_rapport_au_sol == 0");
    }

    private Paint paintMapper(FeatureRow row) {
        int width = ((Double) Optional.ofNullable(row.getValue("largeur_de_chaussee")).orElse(1d)).intValue();
        String nature = (String) row.getValue("nature");
        Map.Entry<Integer, String> pair = new AbstractMap.SimpleImmutableEntry<>(width, nature);
        Paint paint = PAINT_MAP.get(pair);

        if (paint != null) {
            return paint;
        }

        Color color = nature != null ? COLOR_MAP.getOrDefault(nature, DEFAULT) : DEFAULT;
        PAINT_MAP.put(pair, new Paint(color, width));

        return PAINT_MAP.get(pair);
    }
}
