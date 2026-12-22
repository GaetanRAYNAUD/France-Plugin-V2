package fr.graynaud.minecraft.francepluginserver.generation.landcover;

import fr.graynaud.minecraft.francepluginserver.generation.landcover.FormationService.Formation;
import mil.nga.sf.LineString;
import mil.nga.sf.Point;
import mil.nga.sf.Polygon;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FormationServiceTest {

    @Test
    void habitatsOfReunion() {
        assertEquals(Formation.RAINFOREST, FormationService.classify(Map.of("nom_physio", "Forêt")));
        assertEquals(Formation.DRY_FOREST, FormationService.classify(Map.of("nom_physio", "Forêt", "nom_simplifie_hab_reunion", "Habitat naturel sec")));
        assertEquals(Formation.BARE, FormationService.classify(Map.of("nom_physio", "Surface minérale non ou peu végétalisée")));
        assertEquals(Formation.NONE, FormationService.classify(Map.of("nom_physio", "Pelouse", "nom_simplifie_hab_reunion", "Habitat agricole")));
        assertEquals(Formation.NONE, FormationService.classify(Map.of()));
    }

    @Test
    void roadsAreStrips() {
        assertTrue(FormationService.isStrip(rectangle(1000, 8)));
        assertFalse(FormationService.isStrip(rectangle(300, 200)));
    }

    private static Polygon rectangle(double length, double width) {
        return new Polygon(new LineString(List.of(new Point(0, 0), new Point(length, 0), new Point(length, width), new Point(0, width), new Point(0, 0))));
    }
}
