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
import mil.nga.geopackage.geom.GeoPackageGeometryData;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.MultiPolygon;
import mil.nga.sf.Polygon;

import java.awt.Color;
import java.util.Optional;

public class BuildingGeoPackageService implements GeoPackageService {

    private static final Paint PAINT = new Paint(Color.ORANGE, 0);

    private static BuildingGeoPackageService instance;

    private final FeatureIndexManager indexer;

    public static BuildingGeoPackageService getInstance() {
        if (instance == null) {
            instance = new BuildingGeoPackageService();
        }

        return instance;
    }

    private BuildingGeoPackageService() {
        GeoPackage geoPackage = GeoPackageManager.open(false, Main.getDataPath().resolve("batiment.gpkg").toFile());
        FeatureDao featureDao = geoPackage.getFeatureDao("batiment");

        this.indexer = new FeatureIndexManager(geoPackage, featureDao, false);
        this.indexer.index(FeatureIndexType.RTREE);
    }

    @Override
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

        for (FeatureRow row : search(boundingBox)) {
            GeoPackageGeometryData geomData = row.getGeometry();

            if (geomData != null && boundingBox.intersects(geomData.getBoundingBox(), true)) {
                int h = (int) Math.round(Optional.ofNullable(row.getValue("hauteur"))
                                                 .map(Double.class::cast)
                                                 .or(() -> Optional.ofNullable(row.getValue("nombre_d_etages")).map(Integer.class::cast).map(d -> d * 2.1))
                                                 .orElse(2.2d));
                int wallCode = getWallCode((String) row.getValue("materiaux_des_murs"));
                int roofCode = getRoofCode((String) row.getValue("materiaux_de_la_toiture")) * 10;

                if (geomData.getGeometry() instanceof MultiPolygon multiPolygon) {
                    for (Polygon polygon : multiPolygon.getPolygons()) {
                        GeopackageUtils.drawPolygon(graphics, boundingBox, polygon, width, height, new Paint(new Color(h % 256, h / 256, roofCode)),
                                                    new Paint(new Color(h % 256, h / 256, wallCode + roofCode)));
                    }
                }
            }
        }
    }

    @Override
    public FeatureIndexResults search(BoundingBox boundingBox) {
        return this.indexer.query(true, boundingBox);
    }

    private int getWallCode(String s) {
        if (s == null) {
            return 4; //Diorite
        }

        if (s.startsWith("1")) {
            return 6; //Stone brick
        } else if (s.startsWith("3")) {
            return 1; //Stone
        } else if (s.startsWith("4")) {
            return 2; //Brick
        } else if (s.startsWith("2")) {
            return 3; //Cobble
        } else if (s.startsWith("5")) {
            return 4; //Diorite
        } else if (s.startsWith("6")) {
            return 5; //Wood
        }

        if (s.endsWith("1")) {
            return 6; //Stone brick
        } else if (s.endsWith("3")) {
            return 1; //Stone
        } else if (s.endsWith("4")) {
            return 2; //Brick
        } else if (s.endsWith("2")) {
            return 3; //Cobble
        } else if (s.endsWith("5")) {
            return 4; //Diorite
        } else if (s.endsWith("6")) {
            return 5; //Wood
        }

        return 4; //Diorite
    }

    private int getRoofCode(String s) {
        if (s == null) {
            return 1; //Granite
        }

        if (s.startsWith("1")) {
            return 1; //Granite
        } else if (s.startsWith("2")) {
            return 2; //Blackstone
        } else if (s.startsWith("4")) {
            return 3; //Stone
        } else if (s.startsWith("3")) {
            return 3; //Stone
        }

        if (s.endsWith("1")) {
            return 1; //Granite
        } else if (s.endsWith("2")) {
            return 2; //Blackstone
        } else if (s.endsWith("3")) {
            return 3; //Stone
        } else if (s.endsWith("4")) {
            return 3; //Stone
        }

        return 1; //Granite
    }
}
