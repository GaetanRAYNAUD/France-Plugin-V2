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

import java.awt.Color;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;

public class TrainGeoPackageService implements GeoPackageService {

    private static final Map<Integer, Paint> PAINT_MAP = new HashMap<>();

    private static final Paint TRACK_PAINT = new Paint(Color.LIGHT_GRAY, 1);

    protected final FeatureIndexManager indexer;

    private static TrainGeoPackageService INSTANCE;

    public static TrainGeoPackageService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new TrainGeoPackageService();
        }

        return INSTANCE;
    }

    protected TrainGeoPackageService() {
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("troncon_de_voie_ferree.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("troncon_de_voie_ferree");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);

        FeatureIndexResults rows = this.indexer.query(true, new String[]{"nombre_de_voies"});

        for (FeatureRow row : rows) {
            int width = Optional.ofNullable((Integer) row.getValue("nombre_de_voies")).orElse(1) * 2;
            PAINT_MAP.put(width, new Paint(Color.GRAY, width));
        }
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        List<FeatureRow> rows = StreamSupport.stream(search(boundingBox).spliterator(), false).toList();
        rows = rows.stream()
                   .filter(row -> Optional.ofNullable(row.getValue("position_par_rapport_au_sol"))
                                          .map(String.class::cast)
                                          .map(Integer::valueOf)
                                          .filter(i -> i >= 0)
                                          .isPresent())
                   .toList();
        GeopackageUtils.drawImage(boundingBox, rows, graphics, row -> {
            int width = Optional.ofNullable((Integer) row.getValue("nombre_de_voies")).orElse(1) * 2;
            return PAINT_MAP.get(width);
        });
        GeopackageUtils.drawImage(boundingBox, rows, graphics, TRACK_PAINT);
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(boundingBox);
    }
}
