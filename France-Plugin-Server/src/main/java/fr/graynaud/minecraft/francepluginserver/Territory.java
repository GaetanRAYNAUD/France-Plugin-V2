package fr.graynaud.minecraft.francepluginserver;

import fr.graynaud.minecraft.francepluginserver.projection.Lambert93;
import fr.graynaud.minecraft.francepluginserver.projection.Projection;
import fr.graynaud.minecraft.francepluginserver.projection.Utm;
import mil.nga.geopackage.BoundingBox;

import java.util.Optional;

/**
 * The parts of France the server can draw (roadmap 9.4, docs/dom-tom.md), each in its own projection. A request names one
 * by its {@code territory} parameter, metropolitan France by default. The codes and the extents are part of the contract
 * with the plugin's {@code Territory}.
 * <p>
 * Metropolitan France reads its data in {@code $DATA_PATH} itself, the others in {@code $DATA_PATH/<code>/}: a territory
 * without that folder is not installed ({@link #isInstalled()}).
 */
public enum Territory {

    FXX("EPSG:2154", new BoundingBox(99_000, 6_000_000, 1_250_000, 7_110_000), Lambert93::toWgs84, "RGEALTI-MNT_PYR-ZIP_FXX_LAMB93_WMS", "IGNF:LAMB93",
        "LAMB93"),
    /** Saint-Pierre-et-Miquelon. */
    SPM("EPSG:4467", around(555_000, 5_199_000, 51_200, 51_200), new Utm(-57, false), "RGEALTI-MNT_PYR-ZIP_SPM_RGSPM06U21_WMS", "EPSG:4467", null),
    /** Guadeloupe, Martinique, Saint-Martin and Saint-Barthélemy. */
    ANT("EPSG:5490", around(610_000, 1_798_000, 160_000, 240_000), new Utm(-63, false),
        "RGEALTI-MNT_PYR-ZIP_GLP_WGS84UTM20_WMS", "EPSG:5490", "WGS84G"),
    /** French Guiana. */
    GUF("EPSG:2972", around(265_000, 440_000, 200_000, 230_000), new Utm(-51, false), "RGEALTI-MNT_PYR-ZIP_GUF_UTM22RGFG95_WMS", "EPSG:2972", null),
    /** Mayotte. */
    MYT("EPSG:4471", around(516_000, 8_585_000, 51_200, 51_200), new Utm(45, true), "RGEALTI-MNT_PYR-ZIP_MYT_RGM04UTM38S_WMS", "EPSG:4471", null),
    /** Réunion. */
    REU("EPSG:2975", around(347_000, 7_663_000, 51_200, 51_200), new Utm(57, true), "RGEALTI-MNT_PYR-ZIP_REU_RGR92UTM40S_WMS", "EPSG:2975", "RGR92UTM40S");

    private final String epsg;

    private final BoundingBox bounds;

    private final Projection projection;

    /**
     * Northing between Martinique and Guadeloupe, in Dominica.
     */
    private static final double NORTH_OF_MARTINIQUE = 1_710_000;

    private final String elevationLayer;

    private final String elevationCrs;

    private final String canopyGrid;

    Territory(String epsg, BoundingBox bounds, Projection projection, String elevationLayer, String elevationCrs, String canopyGrid) {
        this.epsg = epsg;
        this.bounds = bounds;
        this.projection = projection;
        this.elevationLayer = elevationLayer;
        this.elevationCrs = elevationCrs;
        this.canopyGrid = canopyGrid;
    }

    private static BoundingBox around(double x, double y, double halfWidth, double halfHeight) {
        return new BoundingBox(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight);
    }

    /**
     * The territory of a request parameter; empty for an unknown code.
     */
    public static Optional<Territory> of(String code) {
        for (Territory territory : values()) {
            if (territory.name().equals(code)) {
                return Optional.of(territory);
            }
        }
        return Optional.empty();
    }

    /**
     * EPSG code of the projection, for the WMS and WFS requests.
     */
    public String epsg() {
        return this.epsg;
    }

    /**
     * Largest area served: X and Y of the projection in metres, in the « longitude » and « latitude » of the box.
     */
    public BoundingBox bounds() {
        return this.bounds;
    }

    public Projection projection() {
        return this.projection;
    }

    /**
     * RGE ALTI layer of the WMS-R that covers {@code boundingBox}, to ask for in {@link #elevationCrs()}.
     */
    public String elevationLayer(BoundingBox boundingBox) {
        // One layer for Martinique, one for the other islands. Never both in a request: the « no data » of the last one
        // covers the land of the first
        return this == ANT && boundingBox.getMaxLatitude() < NORTH_OF_MARTINIQUE ? "RGEALTI-MNT_PYR-ZIP_MTQ_WGS84UTM20_WMS" : this.elevationLayer;
    }

    public String elevationCrs() {
        return this.elevationCrs;
    }

    /**
     * Grid name at the end of the canopy height layer of the LiDAR HD; empty where the LiDAR HD has nothing.
     */
    public Optional<String> canopyGrid() {
        return Optional.ofNullable(this.canopyGrid);
    }

    /**
     * Whether the climate is tropical: its own biome rules ({@code TropicalBiomes}), and warm seas with corals.
     */
    public boolean isTropical() {
        return this != FXX && this != SPM;
    }

    /**
     * Whether a point without RGE ALTI lies in a neighbouring country to fill with forest rather than sea: Suriname west of the
     * mouth of the Maroni, Brazil east and south of the Oyapock. Along the French coast the world model, too coarse, would
     * leave strips of land in the sea.
     */
    public boolean isAbroad(double x, double y) {
        return this == GUF && (x < 167_500 || x > 431_000 || y < 456_000);
    }

    /**
     * Whether the EMODnet bathymetry reaches the territory: metropolitan France and the Antilles only. At Saint-Pierre-et-Miquelon its
     * service answers, but with zeros.
     */
    public boolean hasEmodnet() {
        return this == FXX || this == ANT;
    }

    /**
     * Whether the maps that stop at metropolitan France cover this territory: the BRGM lithology (1:1,000,000), the INRAE
     * soils and the BD Forêt V2. Elsewhere those layers keep their « no data » value.
     */
    public boolean hasMetropolitanMaps() {
        return this == FXX;
    }

    public boolean isInstalled() {
        return DataPaths.isInstalled(this);
    }
}
