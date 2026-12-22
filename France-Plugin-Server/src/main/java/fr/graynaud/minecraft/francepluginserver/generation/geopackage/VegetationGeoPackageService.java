package fr.graynaud.minecraft.francepluginserver.generation.geopackage;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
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
import java.util.Map;

public class VegetationGeoPackageService implements GeoPackageService {

    /**
     * Ground colour of a mangrove (overseas), a forest rooted in mud and shallow water. Must match the plugin's
     * {@code GroundService.MANGROVE_COLOR}.
     */
    public static final Color MANGROVE_COLOR = new Color(0, 60, 0);

    private static final Paint CONIFERS = new Paint(new Color(0, 100, 0), 0); //Sapin

    /**
     * Ground colour of each BD TOPO {@code nature}. Must match the constants of the plugin's {@code GroundService}.
     * Natures missing from this map have no tree in the game (vineyard, orchard, hop field, rice field, sugar cane, banana
     * plantation, grassy heath):
     * they are not painted and become plain grass, like any pixel without data. Hedges ("Haie", formerly (0,30,0)) are
     * left out too: man-made, see "Éléments artificiels retirés" in docs/architecture.md.
     */
    private static final Map<String, Paint> PAINTS = Map.of("Forêt fermée de feuillus", Paint.GREEN, //Chêne, bouleau
                                                            "Bois", Paint.GREEN,
                                                            "Forêt fermée de conifères", CONIFERS,
                                                            "Forêt fermée mixte", new Paint(new Color(0, 120, 0), 0), //Feuillus et sapins
                                                            "Forêt ouverte", new Paint(new Color(0, 80, 0), 0), //Feuillus clairsemés
                                                            "Peupleraie", new Paint(new Color(0, 80, 0), 0), //Plantation: open forest, not rows of poplars
                                                            "Lande ligneuse", new Paint(new Color(0, 200, 0), 0), //Buissons
                                                            "Mangrove", new Paint(MANGROVE_COLOR, 0));

    /**
     * Small woods of the overseas departments: firs in Saint-Pierre-et-Miquelon, broadleaves elsewhere.
     */
    private static final String WOODS = "Zone arborée";

    private final Territory territory;

    private final FeatureIndexManager indexer;

    private static final PerTerritory<VegetationGeoPackageService> INSTANCES = new PerTerritory<>(VegetationGeoPackageService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static VegetationGeoPackageService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private VegetationGeoPackageService(Territory territory) {
        this.territory = territory;
        GeoPackage geoPackage = GeoPackageManager.open(false, DataPaths.getDataPath(territory).resolve("zone_de_vegetation.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("zone_de_vegetation");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        for (FeatureRow row : search(boundingBox)) {
            String nature = (String) row.getValue("nature");
            Paint paint = nature == null ? null : WOODS.equals(nature) ? this.territory == Territory.SPM ? CONIFERS : Paint.GREEN : PAINTS.get(nature);

            if (paint != null) {
                GeopackageUtils.drawFeature(boundingBox, graphics, row, paint);
            }
        }
    }

    /**
     * Draws every vegetated surface, crops included: ground that the sea must not flood, however low it lies.
     */
    public void paintCover(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        for (FeatureRow row : search(boundingBox)) {
            GeopackageUtils.drawFeature(boundingBox, graphics, row, Paint.GREEN);
        }
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(new String[]{"nature", "geometrie"}, boundingBox);
    }
}
