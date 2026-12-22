package fr.graynaud.minecraft.francepluginserver.generation.geology;

import fr.graynaud.minecraft.francepluginserver.Territory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverseasGeologyTest {

    @Test
    void everyOverseasTerritoryHasRocks() {
        for (Territory territory : Territory.values()) {
            if (territory != Territory.FXX) {
                assertFalse(OverseasGeology.areas(territory).isEmpty(), territory.name());
            }
        }
        assertTrue(OverseasGeology.areas(Territory.FXX) == null || OverseasGeology.areas(Territory.FXX).isEmpty());
    }

    @Test
    void redSoilsUnderTheRain() {
        assertEquals(SoilService.Soil.FERRALLITIC, OverseasGeology.soil(Territory.GUF, 10, 3000));
    }
}
