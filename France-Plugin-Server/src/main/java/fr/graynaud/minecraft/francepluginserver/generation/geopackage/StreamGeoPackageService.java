package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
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
import java.awt.image.BufferedImage;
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
                                        + "AND nature IN ('Ecoulement naturel', 'Canal', 'Ecoulement canalisé', 'Ravine')";

    /**
     * In French Guiana and Saint-Pierre-et-Miquelon, « Retenue » is also the nature of one natural reach in five: without
     * them the streams are cut in pieces.
     */
    private static final String WHERE_WITH_POOLS = WHERE.replace("'Ravine'", "'Ravine', 'Retenue'");

    private static final String CENTER_LINES = "nature IN ('Ecoulement naturel', 'Canal', 'Ecoulement canalisé', 'Ravine')";

    private static final Map<String, Paint> PAINTS = Map.of("Entre 5 et 15 m", paint(5),
                                                            "Entre 15 et 50 m", paint(10));

    private static final Paint DEFAULT_PAINT = paint(2);

    private final FeatureIndexManager indexer;

    private final String where;

    private static final PerTerritory<StreamGeoPackageService> INSTANCES = new PerTerritory<>(StreamGeoPackageService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static StreamGeoPackageService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private StreamGeoPackageService(Territory territory) {
        this.where = territory == Territory.GUF || territory == Territory.SPM ? WHERE_WITH_POOLS : WHERE;
        GeoPackage geoPackage = GeoPackageManager.open(false, DataPaths.getDataPath(territory).resolve("troncon_hydrographique.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("troncon_hydrographique");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    private static Paint paint(int width) {
        return new Paint(COLOR, width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        // Drawn with the margin of the elevation tile, so that both tiles get exactly the same stream pixels
        int margin = IgnElevationService.FILTER_SIZE;
        boolean[][] streams = draw(boundingBox, margin);

        for (int y = margin; y < streams.length - margin; y++) {
            for (int x = margin; x < streams[y].length - margin; x++) {
                if (streams[y][x]) {
                    graphics.getPolygonImage().setRGB(x - margin, y - margin, COLOR.getRGB());
                }
            }
        }
    }

    /**
     * Stream pixels of {@code boundingBox} widened by {@code margin} pixels on each side.
     */
    public boolean[][] draw(BoundingBox boundingBox, int margin) {
        BoundingBox area = new BoundingBox(boundingBox.getMinLongitude() - margin, boundingBox.getMinLatitude() - margin,
                                           boundingBox.getMaxLongitude() + margin, boundingBox.getMaxLatitude() + margin);
        int width = (int) (area.getMaxLongitude() - area.getMinLongitude());
        int height = (int) (area.getMaxLatitude() - area.getMinLatitude());
        FeatureTileGraphics graphics = new FeatureTileGraphics(width, height);

        for (FeatureRow row : search(area)) {
            String widthClass = (String) row.getValue("classe_de_largeur");
            Paint paint = widthClass != null ? PAINTS.getOrDefault(widthClass, DEFAULT_PAINT) : DEFAULT_PAINT;
            GeopackageUtils.drawFeatureOnPolygonLayer(area, graphics, row, paint);
        }

        BufferedImage image = graphics.createImage();
        graphics.dispose();
        boolean[][] streams = new boolean[height][width];

        if (image != null) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    streams[y][x] = (image.getRGB(x, y) >>> 24) != 0;
                }
            }
        }

        return streams;
    }

    /**
     * Centre lines of the flowing water, wide rivers included ({@code fictif = 1} inside the water surfaces): their Z is the
     * water level along the course.
     */
    public FeatureIndexResults centerLines(BoundingBox boundingBox) {
        return this.indexer.query(boundingBox, CENTER_LINES);
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(boundingBox, this.where);
    }
}
