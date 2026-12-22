package fr.graynaud.minecraft.francepluginserver.generation.geology;

import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.projection.Utm;
import mil.nga.sf.LineString;
import mil.nga.sf.Point;
import mil.nga.sf.Polygon;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Rock of the overseas territories (docs/dom-tom.md), written by hand: the lithology of the BRGM and its digital maps stop
 * at metropolitan France, the overseas ones are only printed. Rough outlines around each island or part of an island, a
 * later one over the earlier ones. Codes of {@link LithologyService}, and two more, only used here:
 * {@value #ANDESITE} andesites, and {@value #RECENT_LAVA} the bare flows of an active volcano.
 */
public final class OverseasGeology {

    private static final int CLAY = 1;

    private static final int LIMESTONE = 2;

    private static final int SAND = 6;

    private static final int BASALT = 7;

    private static final int GRANITE = 8;

    private static final int GREENSTONE = 9;

    private static final int GNEISS = 10;

    private static final int SCHIST = 12;

    static final int ANDESITE = 13;

    static final int RECENT_LAVA = 14;

    /**
     * @param outline latitude and longitude of each corner in turn, WGS 84 degrees
     */
    record Area(int code, double... outline) {

        Polygon polygon(Utm projection) {
            List<Point> points = new ArrayList<>();
            for (int i = 0; i < this.outline.length; i += 2) {
                double[] xy = projection.fromWgs84(this.outline[i], this.outline[i + 1]);
                points.add(new Point(xy[0], xy[1]));
            }
            points.add(points.getFirst());
            return new Polygon(new LineString(points));
        }
    }

    private static Area box(int code, double south, double north, double west, double east) {
        return new Area(code, south, west, north, west, north, east, south, east);
    }

    private static final Map<Territory, List<Area>> AREAS = new EnumMap<>(Territory.class);

    static {
        AREAS.put(Territory.REU, List.of(
                box(BASALT, -21.6, -20.7, 55.0, 56.0),
                // The cirques of the Piton des Neiges, dug into its last, less basaltic lavas
                new Area(ANDESITE, -21.02, 55.44, -21.03, 55.51, -21.10, 55.54, -21.16, 55.51, -21.17, 55.45, -21.11, 55.40, -21.05, 55.40),
                // Piton de la Fournaise: the Enclos Fouqué, open to the sea by the Grand Brûlé
                new Area(RECENT_LAVA, -21.222, 55.685, -21.205, 55.715, -21.208, 55.760, -21.205, 55.835, -21.290, 55.835, -21.283, 55.770,
                         -21.275, 55.720, -21.270, 55.690, -21.250, 55.675, -21.235, 55.673)));
        AREAS.put(Territory.MYT, List.of(box(BASALT, -13.3, -12.3, 44.7, 45.6)));
        AREAS.put(Territory.ANT, List.of(
                box(ANDESITE, 15.90, 16.25, -61.85, -61.55), // Basse-Terre
                box(BASALT, 16.25, 16.40, -61.85, -61.553), // its north, the oldest
                box(ANDESITE, 15.80, 15.90, -61.72, -61.50), // Les Saintes
                box(LIMESTONE, 16.15, 16.55, -61.55, -60.95), // Grande-Terre, La Désirade, Petite-Terre
                box(LIMESTONE, 15.83, 16.05, -61.40, -61.15), // Marie-Galante
                box(ANDESITE, 17.98, 18.20, -63.20, -62.95), // Saint-Martin
                box(LIMESTONE, 18.03, 18.08, -63.20, -63.108), // its Terres Basses
                box(ANDESITE, 17.80, 17.98, -62.96, -62.75), // Saint-Barthélemy
                box(ANDESITE, 14.35, 14.95, -61.30, -60.75), // Martinique
                new Area(BASALT, 14.38, -61.10, 14.52, -61.10, 14.62, -60.96, 14.80, -60.96, 14.80, -60.75, 14.38, -60.75), // its old south and east
                box(LIMESTONE, 14.38, 14.45, -60.90, -60.80))); // Sainte-Anne
        AREAS.put(Territory.SPM, List.of(
                box(BASALT, 46.72, 46.84, -56.25, -56.08), // Saint-Pierre: rhyolites
                box(SCHIST, 46.72, 46.90, -56.45, -56.25), // Langlade
                box(SAND, 46.90, 46.99, -56.45, -56.25), // the isthmus
                box(BASALT, 46.99, 47.10, -56.45, -56.20), // Miquelon: rhyolites
                box(GNEISS, 47.10, 47.18, -56.45, -56.20))); // its cape
        AREAS.put(Territory.GUF, List.of(
                box(GRANITE, 1.5, 6.5, -55.5, -50.5),
                // The two greenstone belts, where the gold is
                new Area(SCHIST, 5.5, -54.2, 5.3, -53.6, 5.1, -53.0, 4.8, -52.5, 4.4, -52.1, 4.2, -52.1, 4.5, -52.7, 4.8, -53.2, 5.0, -54.4),
                new Area(GREENSTONE, 3.9, -54.2, 3.8, -53.4, 3.6, -52.8, 3.4, -52.3, 3.2, -52.3, 3.4, -53.0, 3.5, -53.6, 3.5, -54.3),
                // The mud of the Amazon along the coast
                new Area(CLAY, 6.3, -54.2, 6.0, -53.2, 5.6, -52.2, 5.2, -51.8, 4.7, -51.2, 4.2, -51.1, 4.1, -51.75, 4.55, -52.1, 4.85, -52.5,
                         5.15, -52.85, 5.35, -53.3, 5.45, -53.95)));
    }

    private OverseasGeology() {
    }

    static List<Area> areas(Territory territory) {
        return AREAS.getOrDefault(territory, List.of());
    }

    /**
     * Soil of a column, from its rock and its rain (mm): red ferrallitic soils under the tropical rains, clays on the
     * limestones, thin soils where it is dry and on fresh lava; podzols in Saint-Pierre-et-Miquelon.
     */
    public static SoilService.Soil soil(Territory territory, int rock, double rain) {
        if (rock == 0) {
            return SoilService.Soil.UNKNOWN;
        }
        if (rock == SAND) {
            return SoilService.Soil.SAND;
        }
        if (!territory.isTropical()) {
            return SoilService.Soil.PODZOL;
        }
        return switch (rock) {
            case RECENT_LAVA -> SoilService.Soil.THIN;
            case LIMESTONE -> SoilService.Soil.CLAY;
            case CLAY -> SoilService.Soil.WET;
            default -> rain < 1300 ? SoilService.Soil.THIN : SoilService.Soil.FERRALLITIC;
        };
    }
}
