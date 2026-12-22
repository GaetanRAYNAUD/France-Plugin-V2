package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.BiomeLayer.Biome;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.VegetationGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.FormationService.Formation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TropicalBiomesTest {

    private static final int FOREST = 0x00FF00;

    private static final int NOTHING = 0;

    private static Biome land(Territory territory, int ground, double temperature, double rain, Formation formation) {
        return TropicalBiomes.biome(territory, ground, 0, temperature, rain, formation, false);
    }

    private static Biome sea(int depth, boolean reefs) {
        return TropicalBiomes.biome(Territory.REU, 0x000200 | depth + 1, 0, 25, 1500, Formation.NONE, reefs);
    }

    @Test
    void forests() {
        assertEquals(Biome.JUNGLE, land(Territory.REU, FOREST, 22, 3000, Formation.RAINFOREST));
        assertEquals(Biome.FOREST, land(Territory.REU, FOREST, 14, 3000, Formation.RAINFOREST));
        assertEquals(Biome.SAVANNA, land(Territory.ANT, FOREST, 26, 1500, Formation.DRY_FOREST));
        assertEquals(Biome.SAVANNA, land(Territory.MYT, FOREST, 26, 1200, Formation.NONE));
        assertEquals(Biome.BAMBOO_JUNGLE, land(Territory.REU, FOREST, 22, 3000, Formation.BAMBOO));
        assertEquals(Biome.MANGROVE_SWAMP, land(Territory.ANT, FOREST, 26, 1500, Formation.MANGROVE));
        assertEquals(Biome.MANGROVE_SWAMP, land(Territory.MYT, VegetationGeoPackageService.MANGROVE_COLOR.getRGB() & 0xFFFFFF, 26, 1500, Formation.NONE));
    }

    @Test
    void openGround() {
        assertEquals(Biome.SAVANNA, land(Territory.REU, NOTHING, 24, 800, Formation.NONE));
        assertEquals(Biome.SPARSE_JUNGLE, land(Territory.REU, NOTHING, 24, 3500, Formation.NONE));
        assertEquals(Biome.SAVANNA, land(Territory.GUF, NOTHING, 26, 3500, Formation.NONE));
        assertEquals(Biome.MEADOW, land(Territory.REU, NOTHING, 12, 2500, Formation.THICKET));
        assertEquals(Biome.SPARSE_JUNGLE, land(Territory.ANT, NOTHING, 21, 1500, Formation.NONE)); // uplands under the clouds
        assertEquals(Biome.MEADOW, land(Territory.ANT, NOTHING, 18, 1500, Formation.THICKET)); // La Soufrière
        assertEquals(Biome.WINDSWEPT_HILLS, land(Territory.REU, NOTHING, 12, 2500, Formation.BARE));
    }

    @Test
    void seas() {
        assertEquals(Biome.WARM_OCEAN, sea(15, true));
        assertEquals(Biome.LUKEWARM_OCEAN, sea(16, true));
        assertEquals(Biome.LUKEWARM_OCEAN, sea(5, false));
        assertEquals(Biome.DEEP_LUKEWARM_OCEAN, sea(200, true));
        assertTrue(TropicalBiomes.hasReefs(Territory.ANT, 650_000, 1_790_000));
        assertFalse(TropicalBiomes.hasReefs(Territory.GUF, 360_000, 550_000));
        assertFalse(TropicalBiomes.hasReefs(Territory.REU, 370_000, 7_660_000));
    }
}
