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

import java.awt.BasicStroke;
import java.awt.Color;
import java.util.Map;

/**
 * Small streams and canals ({@code troncon_hydrographique}), too narrow to be in {@code surface_hydrographique}.
 * Drawn as water one block deep (blue = depth + 1, same encoding as {@link WaterGeoPackageService}), on the polygon
 * layer and before the water surfaces, so that a river polygon keeps its own depth where both overlap.
 */
public class StreamGeoPackageService implements GeoPackageService {

    private static final Color COLOR = new Color(0, 0, 2);

    private static final String WHERE = "fictif = 0 AND position_par_rapport_au_sol = '0' AND etat_de_l_objet = 'En service' "
                                        + "AND persistance = 'Permanent' "
                                        + "AND nature IN ('Ecoulement naturel', 'Canal', 'Ecoulement canalisé')";

    private static final Map<String, Paint> PAINTS = Map.of("Entre 5 et 15 m", paint(5),
                                                            "Entre 15 et 50 m", paint(10));

    private static final Paint DEFAULT_PAINT = paint(2);

    private static StreamGeoPackageService INSTANCE;

    private final FeatureIndexManager indexer;

    public static StreamGeoPackageService getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new StreamGeoPackageService();
        }

        return INSTANCE;
    }

    private StreamGeoPackageService() {
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("troncon_hydrographique.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("troncon_hydrographique");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    private static Paint paint(int width) {
        return new Paint(COLOR, width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        for (FeatureRow row : search(boundingBox)) {
            String widthClass = (String) row.getValue("classe_de_largeur");
            Paint paint = widthClass != null ? PAINTS.getOrDefault(widthClass, DEFAULT_PAINT) : DEFAULT_PAINT;
            GeopackageUtils.drawFeatureOnPolygonLayer(boundingBox, graphics, row, paint);
        }
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(boundingBox, WHERE);
    }
}
