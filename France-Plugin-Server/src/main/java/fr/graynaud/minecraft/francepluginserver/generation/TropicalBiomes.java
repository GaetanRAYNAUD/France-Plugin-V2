package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.BiomeLayer.Biome;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.VegetationGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.FormationService.Formation;
import fr.graynaud.minecraft.francepluginserver.generation.sea.SeaService;

import java.awt.Color;

/**
 * Biome rules of the tropical territories (docs/dom-tom.md): Réunion, the Antilles, Mayotte and French Guiana. The rain
 * and the detailed vegetation maps choose between the jungle and the savanna, the temperature marks the cloud forests and
 * the heaths of the high volcanoes. Neither frost nor Mediterranean summers there.
 */
final class TropicalBiomes {

    /**
     * Annual mean temperature (°C) below which the forest is a cloud forest: from about 1,400 m in Réunion, the « bois de
     * couleurs des hauts ».
     */
    static final double CLOUD_FOREST = 16;

    /**
     * Annual mean temperature (°C) below which the open ground is a mountain heath: from about 1,800 m in Réunion.
     */
    static final double HEATH_LINE = 13.5;

    /**
     * Same for the thickets and grasses of the wind-beaten tops of the Antilles: from about 900 m (La Soufrière, Pelée).
     */
    static final double WINDY_TOP = 20.5;

    /**
     * Annual mean temperature (°C) below which no open ground is a savanna, unless a map says that it is dry: from about 500 m.
     */
    static final double UPLAND = 22.5;

    /**
     * Annual precipitation (mm) below which a forest that no map describes is a dry one.
     */
    static final double DRY_FOREST_RAIN = 1300;

    /**
     * Annual precipitation (mm) below which the open ground, sugar cane included, is a savanna; a bushy forest edge above.
     */
    static final double SAVANNA_RAIN = 1800;

    /**
     * Deepest reef, in blocks, which are metres at that depth: the corals need light.
     */
    static final int REEF_DEPTH = 15;

    private static final int GREEN = Color.GREEN.getRGB() & 0xFFFFFF;

    private static final int OPEN_FOREST = new Color(0, 80, 0).getRGB() & 0xFFFFFF;

    private static final int CONIFER = new Color(0, 100, 0).getRGB() & 0xFFFFFF;

    private static final int MIXED = new Color(0, 120, 0).getRGB() & 0xFFFFFF;

    private static final int MANGROVE = VegetationGeoPackageService.MANGROVE_COLOR.getRGB() & 0xFFFFFF;

    private static final int SAND = Color.YELLOW.getRGB() & 0xFFFFFF;

    private static final int GRAVEL = Color.GRAY.getRGB() & 0xFFFFFF;

    private static final int ROCK = Color.DARK_GRAY.getRGB() & 0xFFFFFF;

    private TropicalBiomes() {
    }

    /**
     * Whether the sea bears corals at a point: everywhere but in the muddy waters of French Guiana, and in Réunion only on
     * the sheltered west coast, from the Cap La Houssaye to Grand-Bois.
     */
    static boolean hasReefs(Territory territory, double x, double y) {
        return switch (territory) {
            case GUF -> false;
            case REU -> x < 346_500 && y > 7_634_000 && y < 7_675_300;
            default -> territory.isTropical();
        };
    }

    /**
     * @param ground      ground colour (BD TOPO)
     * @param corine      CORINE Land Cover code, 0 when unknown
     * @param temperature annual mean temperature on the ground (°C)
     * @param rain        annual precipitation (mm)
     * @param reefs       whether the sea bears corals here ({@link #hasReefs})
     */
    static Biome biome(Territory territory, int ground, int corine, double temperature, double rain, Formation formation, boolean reefs) {
        int red = ground >> 16 & 0xFF;
        int green = ground >> 8 & 0xFF;
        int blue = ground & 0xFF;

        if (red == 0 && blue > 0 && green == SeaService.SEA_GREEN) {
            int depth = blue - 1;
            return reefs && depth <= REEF_DEPTH ? Biome.WARM_OCEAN : depth >= BiomeLayer.DEEP_SEA ? Biome.DEEP_LUKEWARM_OCEAN : Biome.LUKEWARM_OCEAN;
        }
        if (red == 0 && blue > 0 && green <= WaterGeoPackageService.MARSH_GREEN) {
            return green == WaterGeoPackageService.MARSH_GREEN ? Biome.SWAMP : Biome.RIVER;
        }
        if (ground == SAND) {
            return Biome.BEACH;
        }
        if (ground == GRAVEL || ground == ROCK) {
            return Biome.STONY_SHORE;
        }

        boolean forest = ground == GREEN || ground == MIXED || ground == OPEN_FOREST;
        if (ground == MANGROVE || forest && (formation == Formation.MANGROVE || formation == Formation.SWAMP_FOREST)) {
            return Biome.MANGROVE_SWAMP;
        }
        if (ground == CONIFER) { // The cryptomerias of Réunion
            return Biome.TAIGA;
        }
        if (forest) {
            if (formation == Formation.BAMBOO) {
                return Biome.BAMBOO_JUNGLE;
            }
            if (temperature < CLOUD_FOREST) {
                return Biome.FOREST;
            }
            if (formation == Formation.DRY_FOREST || formation == Formation.DRY_OPEN || formation != Formation.RAINFOREST && rain < DRY_FOREST_RAIN) {
                return Biome.SAVANNA;
            }
            return ground == OPEN_FOREST ? Biome.SPARSE_JUNGLE : Biome.JUNGLE;
        }

        switch (corine) {
            case 411, 412, 421 -> { // Marais intérieurs, tourbières, marais maritimes
                return Biome.SWAMP;
            }
            case 331 -> { // Plages, dunes et sable
                return Biome.BEACH;
            }
            default -> {
            }
        }
        if (formation == Formation.BARE || corine == 332 || corine == 333 && formation == Formation.NONE) { // Lava flows, cliffs
            return Biome.WINDSWEPT_HILLS;
        }
        if (formation == Formation.BAMBOO) {
            return Biome.BAMBOO_JUNGLE;
        }
        boolean windyTop = territory == Territory.ANT && temperature < WINDY_TOP && (formation == Formation.THICKET || formation == Formation.GRASSLAND);
        if (temperature < HEATH_LINE || windyTop) {
            return Biome.MEADOW;
        }
        if (territory == Territory.REU && (formation == Formation.THICKET || formation == Formation.GRASSLAND || formation == Formation.RAINFOREST)) {
            // CarHab tells the dry habitats apart (DRY_OPEN): the others are wet, whatever the interpolated rain
            return Biome.SPARSE_JUNGLE;
        }
        if (formation != Formation.DRY_OPEN && formation != Formation.DRY_FOREST && temperature < UPLAND) {
            // The stations are on the coast: the clouds that hang on the slopes rain more than they say
            return Biome.SPARSE_JUNGLE;
        }
        // The coastal savannas of French Guiana are real ones, whatever the rain: the sand there keeps no water
        return territory == Territory.GUF || formation == Formation.DRY_OPEN || formation == Formation.DRY_FOREST || rain < SAVANNA_RAIN
               ? Biome.SAVANNA : Biome.SPARSE_JUNGLE;
    }
}
